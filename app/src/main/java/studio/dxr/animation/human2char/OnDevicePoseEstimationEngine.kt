package studio.dxr.animation.human2char

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.HumanPhotoInput
import studio.dxr.animation.character.PoseEstimator
import studio.dxr.animation.character.PoseLandmarkSet
import studio.dxr.animation.character.RigBoneTransform
import studio.dxr.animation.d3.HumanoidBone
import kotlin.coroutines.coroutineContext
import kotlin.math.atan2

interface OnDevicePoseEstimationEngine : PoseEstimator {
    fun checkAvailability(): ModelHealthReport
    suspend fun estimatePhotoPose(
        photo: PreprocessedPhoto,
        onProgress: ((Float, String) -> Unit)? = null,
    ): Result<PoseEstimationResult>
    fun release()
}

/**
 * Pure-JVM landmark normalization, confidence filtering, missing-joint detection,
 * skeleton edge definitions, and initial joint-angle estimation.
 */
object PoseLandmarkProcessor {

    const val DEFAULT_CONFIDENCE_THRESHOLD = 0.45f

    data class MediaPipePoseMeta(
        val index: Int,
        val name: String,
        val rigPart: CharacterRigPart? = null,
        val bone: HumanoidBone? = null,
    )

    // Standard MediaPipe Pose 33-landmark topology (BlazePose / Pose Landmarker Lite).
    val MEDIAPIPE_33_LANDMARKS: List<MediaPipePoseMeta> = listOf(
        MediaPipePoseMeta(0, "nose", CharacterRigPart.HEAD, HumanoidBone.HEAD),
        MediaPipePoseMeta(1, "left_eye_inner"),
        MediaPipePoseMeta(2, "left_eye", CharacterRigPart.EYES),
        MediaPipePoseMeta(3, "left_eye_outer"),
        MediaPipePoseMeta(4, "right_eye_inner"),
        MediaPipePoseMeta(5, "right_eye"),
        MediaPipePoseMeta(6, "right_eye_outer"),
        MediaPipePoseMeta(7, "left_ear"),
        MediaPipePoseMeta(8, "right_ear"),
        MediaPipePoseMeta(9, "mouth_left", CharacterRigPart.MOUTH),
        MediaPipePoseMeta(10, "mouth_right"),
        MediaPipePoseMeta(11, "left_shoulder", CharacterRigPart.LEFT_ARM, HumanoidBone.LEFT_UPPER_ARM),
        MediaPipePoseMeta(12, "right_shoulder", CharacterRigPart.RIGHT_ARM, HumanoidBone.RIGHT_UPPER_ARM),
        MediaPipePoseMeta(13, "left_elbow", null, HumanoidBone.LEFT_LOWER_ARM),
        MediaPipePoseMeta(14, "right_elbow", null, HumanoidBone.RIGHT_LOWER_ARM),
        MediaPipePoseMeta(15, "left_wrist", CharacterRigPart.LEFT_HAND, HumanoidBone.LEFT_HAND),
        MediaPipePoseMeta(16, "right_wrist", CharacterRigPart.RIGHT_HAND, HumanoidBone.RIGHT_HAND),
        MediaPipePoseMeta(17, "left_pinky"),
        MediaPipePoseMeta(18, "right_pinky"),
        MediaPipePoseMeta(19, "left_index"),
        MediaPipePoseMeta(20, "right_index"),
        MediaPipePoseMeta(21, "left_thumb"),
        MediaPipePoseMeta(22, "right_thumb"),
        MediaPipePoseMeta(23, "left_hip", CharacterRigPart.BODY, HumanoidBone.LEFT_UPPER_LEG),
        MediaPipePoseMeta(24, "right_hip", null, HumanoidBone.RIGHT_UPPER_LEG),
        MediaPipePoseMeta(25, "left_knee", CharacterRigPart.LEFT_LEG, HumanoidBone.LEFT_LOWER_LEG),
        MediaPipePoseMeta(26, "right_knee", CharacterRigPart.RIGHT_LEG, HumanoidBone.RIGHT_LOWER_LEG),
        MediaPipePoseMeta(27, "left_ankle", null, HumanoidBone.LEFT_FOOT),
        MediaPipePoseMeta(28, "right_ankle", null, HumanoidBone.RIGHT_FOOT),
        MediaPipePoseMeta(29, "left_heel"),
        MediaPipePoseMeta(30, "right_heel"),
        MediaPipePoseMeta(31, "left_foot_index"),
        MediaPipePoseMeta(32, "right_foot_index"),
    )

    val CORE_SKELETON_EDGES: List<Pair<Int, Int>> = listOf(
        11 to 12, // shoulders
        11 to 13, 13 to 15, // left arm
        12 to 14, 14 to 16, // right arm
        11 to 23, 12 to 24, // torso sides
        23 to 24, // hips
        23 to 25, 25 to 27, // left leg
        24 to 26, 26 to 28, // right leg
        0 to 2, 0 to 5, 2 to 7, 5 to 8, 9 to 10, // head/face
    )

    val REQUIRED_CORE_PARTS: List<CharacterRigPart> = listOf(
        CharacterRigPart.HEAD,
        CharacterRigPart.BODY,
        CharacterRigPart.LEFT_ARM,
        CharacterRigPart.RIGHT_ARM,
        CharacterRigPart.LEFT_LEG,
        CharacterRigPart.RIGHT_LEG,
    )

    fun buildLandmarkPoint(
        index: Int,
        rawX: Float,
        rawY: Float,
        rawZ: Float,
        visibility: Float,
        presence: Float,
        confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    ): PoseLandmarkPoint {
        val meta = MEDIAPIPE_33_LANDMARKS.getOrNull(index)
        val normX = if (rawX.isFinite()) rawX.coerceIn(0f, 1f) else 0f
        val normY = if (rawY.isFinite()) rawY.coerceIn(0f, 1f) else 0f
        val normZ = if (rawZ.isFinite()) rawZ else 0f
        val vis = if (visibility.isFinite()) visibility.coerceIn(0f, 1f) else 0f
        val pres = if (presence.isFinite()) presence.coerceIn(0f, 1f) else 0f
        val inBounds = rawX.isFinite() && rawY.isFinite() && rawX in -0.05f..1.05f && rawY in -0.05f..1.05f
        val reliable = inBounds && minOf(vis, pres) >= confidenceThreshold
        return PoseLandmarkPoint(
            index = index,
            name = meta?.name ?: "landmark_$index",
            mappedRigPart = meta?.rigPart,
            mappedHumanoidBone = meta?.bone,
            x = normX,
            y = normY,
            z = normZ,
            visibility = vis,
            presence = pres,
            isReliable = reliable,
        )
    }

    fun summarizeLandmarks(
        landmarks: List<PoseLandmarkPoint>,
        modelId: String,
        inferenceMs: Long,
        confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    ): PoseEstimationResult {
        val byIndex = landmarks.associateBy { it.index }
        val mapped = linkedMapOf<CharacterRigPart, PoseLandmarkPoint>()

        // Reliable single-point mappings
        for (lm in landmarks) {
            val part = lm.mappedRigPart ?: continue
            if (lm.isReliable && part !in mapped) {
                mapped[part] = lm
            }
        }
        // Derive Neck & Body center when shoulder/hip pairs exist reliably
        val ls = byIndex[11]?.takeIf { it.isReliable }
        val rs = byIndex[12]?.takeIf { it.isReliable }
        val lh = byIndex[23]?.takeIf { it.isReliable }
        val rh = byIndex[24]?.takeIf { it.isReliable }
        if (ls != null && rs != null) {
            mapped[CharacterRigPart.NECK] = PoseLandmarkPoint(
                index = -1,
                name = "neck_midpoint",
                mappedRigPart = CharacterRigPart.NECK,
                mappedHumanoidBone = HumanoidBone.NECK,
                x = (ls.x + rs.x) * 0.5f,
                y = (ls.y + rs.y) * 0.5f,
                z = (ls.z + rs.z) * 0.5f,
                visibility = minOf(ls.visibility, rs.visibility),
                presence = minOf(ls.presence, rs.presence),
                isReliable = true,
            )
        }
        if (ls != null && rs != null && lh != null && rh != null) {
            mapped[CharacterRigPart.BODY] = PoseLandmarkPoint(
                index = -2,
                name = "torso_center",
                mappedRigPart = CharacterRigPart.BODY,
                mappedHumanoidBone = HumanoidBone.SPINE,
                x = (ls.x + rs.x + lh.x + rh.x) * 0.25f,
                y = (ls.y + rs.y + lh.y + rh.y) * 0.25f,
                z = (ls.z + rs.z + lh.z + rh.z) * 0.25f,
                visibility = listOf(ls.visibility, rs.visibility, lh.visibility, rh.visibility).min(),
                presence = listOf(ls.presence, rs.presence, lh.presence, rh.presence).min(),
                isReliable = true,
            )
        }

        val reliable = landmarks.filter { it.isReliable }
        val coreLandmarks = landmarks.filter { it.index in listOf(0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28) }
        val overallConf = if (coreLandmarks.isNotEmpty()) {
            coreLandmarks.map { it.confidence }.average().toFloat().coerceIn(0f, 1f)
        } else 0f
        val missing = REQUIRED_CORE_PARTS.filterNot { it in mapped }
        val hasFace = landmarks.any { it.index in 0..10 && it.isReliable }

        val warnings = mutableListOf<String>()
        if (landmarks.isEmpty()) {
            warnings.add("No pose detected. Use a clearer photo showing the person's head and upper body.")
        } else if (missing.isNotEmpty()) {
            warnings.add("Missing/low-confidence regions (threshold ${(confidenceThreshold * 100).toInt()}%): ${missing.joinToString { it.label }}")
        }

        return PoseEstimationResult(
            landmarks = landmarks,
            mappedJoints = mapped,
            overallConfidence = overallConf,
            reliableCount = reliable.size,
            missingReliableParts = missing,
            includesFaceLandmarks = hasFace,
            modelId = modelId,
            inferenceMs = inferenceMs,
            warnings = warnings,
        )
    }

    /**
     * Converts reliable detected limb vectors into gentle initial rest-pose rotations (degrees).
     * Missing joints always remain 0° (neutral) instead of guessing angles.
     */
    fun inferInitialJointTransforms(landmarks: List<PoseLandmarkPoint>): Map<String, RigBoneTransform> {
        val byIdx = landmarks.associateBy { it.index }
        val result = linkedMapOf<String, RigBoneTransform>()

        fun angleDeg(a: PoseLandmarkPoint?, b: PoseLandmarkPoint?): Float? {
            if (a == null || b == null || !a.isReliable || !b.isReliable) return null
            val dx = b.x - a.x
            val dy = b.y - a.y
            // Angle relative to downward vertical (+Y)
            return Math.toDegrees(atan2(dx.toDouble(), dy.toDouble())).toFloat().coerceIn(-85f, 85f)
        }

        angleDeg(byIdx[11], byIdx[13])?.let {
            result[CharacterRigPart.LEFT_ARM.name] = RigBoneTransform(CharacterRigPart.LEFT_ARM, rotationDeg = it * 0.25f)
        }
        angleDeg(byIdx[12], byIdx[14])?.let {
            result[CharacterRigPart.RIGHT_ARM.name] = RigBoneTransform(CharacterRigPart.RIGHT_ARM, rotationDeg = it * 0.25f)
        }
        angleDeg(byIdx[23], byIdx[25])?.let {
            result[CharacterRigPart.LEFT_LEG.name] = RigBoneTransform(CharacterRigPart.LEFT_LEG, rotationDeg = it * 0.2f)
        }
        angleDeg(byIdx[24], byIdx[26])?.let {
            result[CharacterRigPart.RIGHT_LEG.name] = RigBoneTransform(CharacterRigPart.RIGHT_LEG, rotationDeg = it * 0.2f)
        }
        return result
    }
}

/**
 * Genuine Google MediaPipe Tasks Vision Pose Landmarker (`pose_landmarker_lite.task`).
 * Detects 33 3D normalized landmarks locally with per-landmark visibility & presence scores.
 */
class MediaPipePoseLandmarkerEngine(
    private val context: Context,
    private val descriptor: ModelDescriptor = MediaPipeModelRegistry.POSE_LANDMARKER_LITE,
    private val confidenceThreshold: Float = PoseLandmarkProcessor.DEFAULT_CONFIDENCE_THRESHOLD,
) : OnDevicePoseEstimationEngine {

    private var landmarker: PoseLandmarker? = null

    override fun checkAvailability(): ModelHealthReport {
        val assetExists = runCatching {
            context.assets.open(descriptor.assetPath).use { it.read() != -1 }
        }.getOrDefault(false)
        if (!assetExists) {
            return ModelHealthReport(
                descriptor = descriptor,
                status = ModelAvailabilityStatus.MODEL_MISSING,
                detail = "Missing bundled asset: ${descriptor.assetPath}",
            )
        }
        return try {
            Class.forName("com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker")
            ModelHealthReport(
                descriptor = descriptor,
                status = ModelAvailabilityStatus.AVAILABLE,
                detail = "Bundled (${descriptor.precision}, Apache-2.0) — 33 landmarks",
            )
        } catch (t: Throwable) {
            ModelHealthReport(
                descriptor = descriptor,
                status = ModelAvailabilityStatus.RUNTIME_UNAVAILABLE,
                detail = t.message ?: t::class.simpleName ?: "MediaPipe pose runtime unavailable",
            )
        }
    }

    private fun ensureLandmarker(): PoseLandmarker {
        landmarker?.let { return it }
        val health = checkAvailability()
        if (!health.isReady) {
            throw ModelUnavailableException(descriptor.id, health.status, health.detail)
        }
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(descriptor.assetPath)
                .build()
            val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumPoses(1)
                .setMinPoseDetectionConfidence(confidenceThreshold)
                .setMinPosePresenceConfidence(confidenceThreshold)
                .build()
            PoseLandmarker.createFromOptions(context, options).also { landmarker = it }
        } catch (t: Throwable) {
            throw ModelUnavailableException(
                modelId = descriptor.id,
                status = ModelAvailabilityStatus.RUNTIME_UNAVAILABLE,
                message = "Could not initialize MediaPipe PoseLandmarker: ${t.message ?: t::class.simpleName}",
                cause = t,
            )
        }
    }

    override suspend fun estimatePose(input: HumanPhotoInput): Result<PoseLandmarkSet> {
        val path = input.uriStrings.firstOrNull()
            ?: return Result.failure(IllegalArgumentException("No input image provided."))
        val pre = PreprocessedPhoto(
            workingFilePath = path,
            widthPx = 0,
            heightPx = 0,
            originalWidthPx = 0,
            originalHeightPx = 0,
            exifOrientation = 1,
            exifTransformLabel = "Normal",
            cropRect = CropRectNormalized.FULL,
            lightingNormalized = false,
        )
        return estimatePhotoPose(pre).map { res ->
            PoseLandmarkSet(joints = res.mappedJoints.mapValues { (_, lm) -> lm.x to lm.y })
        }
    }

    override suspend fun estimatePhotoPose(
        photo: PreprocessedPhoto,
        onProgress: ((Float, String) -> Unit)?,
    ): Result<PoseEstimationResult> = withContext(Dispatchers.Default) {
        runCatching {
            coroutineContext.ensureActive()
            onProgress?.invoke(0.15f, "Loading MediaPipe Pose Landmarker...")
            val active = ensureLandmarker()

            val decoded = BitmapFactory.decodeFile(photo.workingFilePath)
                ?: throw IllegalStateException("Could not decode preprocessed photograph.")
            val argb = if (decoded.config == Bitmap.Config.ARGB_8888) {
                decoded
            } else {
                decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
            }

            var mpImage: MPImage? = null
            try {
                coroutineContext.ensureActive()
                onProgress?.invoke(0.45f, "Detecting 33 body & face landmarks...")
                val startMs = System.currentTimeMillis()
                mpImage = BitmapImageBuilder(argb).build()
                val raw = active.detect(mpImage)
                val inferenceMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)

                val firstPose = raw.landmarks().firstOrNull().orEmpty()
                val points = firstPose.mapIndexed { idx, lm ->
                    PoseLandmarkProcessor.buildLandmarkPoint(
                        index = idx,
                        rawX = lm.x(),
                        rawY = lm.y(),
                        rawZ = lm.z(),
                        visibility = lm.visibility().orElse(0f),
                        presence = lm.presence().orElse(0f),
                        confidenceThreshold = confidenceThreshold,
                    )
                }
                onProgress?.invoke(1.0f, "Pose estimation complete")
                PoseLandmarkProcessor.summarizeLandmarks(
                    landmarks = points,
                    modelId = descriptor.id,
                    inferenceMs = inferenceMs,
                    confidenceThreshold = confidenceThreshold,
                )
            } finally {
                runCatching { mpImage?.close() }
                if (!argb.isRecycled) argb.recycle()
            }
        }
    }

    override fun release() {
        runCatching { landmarker?.close() }
        landmarker = null
    }
}
