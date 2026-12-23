package studio.dxr.animation.d3

import com.squareup.moshi.JsonClass
import studio.dxr.animation.animation.InterpolationMath
import studio.dxr.animation.animation.InterpolationMode
import java.util.UUID
import kotlin.math.sin

enum class Track3DType(val label: String) {
    BONE("Bone"),
    FACIAL("Facial"),
    CAMERA("Camera"),
}

enum class Camera3DAnimChannel(val label: String) {
    YAW("Yaw"),
    PITCH("Pitch"),
    DISTANCE("Distance"),
    TARGET_X("Target X"),
    TARGET_Y("Target Y"),
    TARGET_Z("Target Z"),
    FOV("FOV"),
}

enum class ClipPresetType(val label: String) {
    IDLE("Idle"),
    WALKING("Walking"),
    RUNNING("Running"),
    HEAD_TURN("Head Turn"),
    HAND_WAVE("Hand Wave"),
    DANCING("Dancing"),
    LOOKING_AROUND("Looking Around"),
    SINGING("Singing"),
    BLINKING("Blinking"),
}

@JsonClass(generateAdapter = true)
data class BoneKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val bone: HumanoidBone,
    val frame: Int,
    val transform: BoneTransform,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

@JsonClass(generateAdapter = true)
data class FacialKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val channel: FacialControlChannel,
    val frame: Int,
    val weight: Float,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

@JsonClass(generateAdapter = true)
data class Camera3DKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val channel: Camera3DAnimChannel,
    val frame: Int,
    val value: Float,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

@JsonClass(generateAdapter = true)
data class AnimationTrack3D(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: Track3DType,
    val targetKey: String,
    val muted: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class DxrAnimationClip(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val durationFrames: Int = 60,
    val fps: Int = 24,
    val loop: Boolean = true,
    val isImported: Boolean = false,
    val importedClipIndex: Int? = null,
    val boneKeyframes: List<BoneKeyframe> = emptyList(),
    val facialKeyframes: List<FacialKeyframe> = emptyList(),
    val cameraKeyframes: List<Camera3DKeyframe> = emptyList(),
    val tracks: List<AnimationTrack3D> = emptyList(),
)

data class Evaluated3DFrame(
    val pose: SkeletonPose,
    val facialState: FacialAnimationState3D,
    val camera: Dxr3DCamera,
)

object Dxr3DAnimationEvaluator {

    fun evaluateClipAtFrame(
        clip: DxrAnimationClip?,
        basePose: SkeletonPose,
        baseFacial: FacialAnimationState3D,
        baseCamera: Dxr3DCamera,
        frame: Int,
    ): Evaluated3DFrame {
        if (clip == null) return Evaluated3DFrame(basePose, baseFacial, baseCamera)
        val span = clip.durationFrames.coerceAtLeast(1)
        val evalFrame = if (clip.loop) {
            ((frame % span) + span) % span
        } else {
            frame.coerceIn(0, span - 1)
        }

        val mutedTargets = clip.tracks.filter { it.muted }.map { it.type to it.targetKey }.toSet()

        // 1. Bones (Quat.slerp for rotations, lerp for position/scale)
        val poseMap = basePose.bones.toMutableMap()
        val boneGroups = clip.boneKeyframes.groupBy { it.bone }
        for ((bone, keys) in boneGroups) {
            if ((Track3DType.BONE to bone.name) in mutedTargets) continue
            poseMap[bone.name] = evaluateBoneKeys(keys, evalFrame, basePose.transformFor(bone))
        }
        val evalPose = basePose.copy(bones = poseMap)

        // 2. Facial channels
        val facialMap = baseFacial.weights.toMutableMap()
        val faceGroups = clip.facialKeyframes.groupBy { it.channel }
        for ((channel, keys) in faceGroups) {
            if ((Track3DType.FACIAL to channel.name) in mutedTargets) continue
            facialMap[channel.name] = evaluateFloatChannel(
                keys = keys.map { Triple(it.frame, it.weight, it.interpolation) },
                frame = evalFrame,
                defaultVal = baseFacial.weightOf(channel),
            ).coerceIn(channel.minValue, channel.maxValue)
        }
        val evalFacial = baseFacial.copy(weights = facialMap)

        // 3. Camera channels
        var cam = baseCamera
        val camGroups = clip.cameraKeyframes.groupBy { it.channel }
        for ((ch, keys) in camGroups) {
            if ((Track3DType.CAMERA to ch.name) in mutedTargets) continue
            val isAngle = ch == Camera3DAnimChannel.YAW || ch == Camera3DAnimChannel.PITCH
            val cur = valueOfCameraChannel(cam, ch)
            val evaluated = evaluateFloatChannel(
                keys = keys.map { Triple(it.frame, it.value, it.interpolation) },
                frame = evalFrame,
                defaultVal = cur,
                isAngle = isAngle,
            )
            cam = withCameraChannel(cam, ch, evaluated)
        }

        return Evaluated3DFrame(evalPose, evalFacial, cam)
    }

    private fun evaluateBoneKeys(
        keys: List<BoneKeyframe>,
        frame: Int,
        fallback: BoneTransform,
    ): BoneTransform {
        if (keys.isEmpty()) return fallback
        val sorted = keys.associateBy { it.frame }.values.sortedBy { it.frame }
        if (frame <= sorted.first().frame) return sorted.first().transform
        if (frame >= sorted.last().frame) return sorted.last().transform

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame == a.frame) return a.transform
            if (frame == b.frame) return b.transform
            if (frame in a.frame..b.frame) {
                val span = (b.frame - a.frame).coerceAtLeast(1)
                val rawT = (frame - a.frame).toFloat() / span.toFloat()
                if (a.interpolation == InterpolationMode.STEP) {
                    return if (rawT >= 1f) b.transform else a.transform
                }
                val eased = InterpolationMath.applyCurve(rawT, a.interpolation)
                val pos = a.transform.position().lerp(b.transform.position(), eased)
                val rot = Quat.slerp(
                    Quat.fromEulerDeg(a.transform.rotationDeg()),
                    Quat.fromEulerDeg(b.transform.rotationDeg()),
                    eased,
                ).toEulerDeg()
                val scale = a.transform.scale().lerp(b.transform.scale(), eased)
                return BoneTransform(pos.x, pos.y, pos.z, rot.x, rot.y, rot.z, scale.x, scale.y, scale.z)
            }
        }
        return sorted.last().transform
    }

    private fun evaluateFloatChannel(
        keys: List<Triple<Int, Float, InterpolationMode>>,
        frame: Int,
        defaultVal: Float,
        isAngle: Boolean = false,
    ): Float {
        if (keys.isEmpty()) return defaultVal
        val sorted = keys.associateBy { it.first }.values.sortedBy { it.first }
        if (frame <= sorted.first().first) return sorted.first().second
        if (frame >= sorted.last().first) return sorted.last().second
        for (i in 0 until sorted.lastIndex) {
            val (fA, vA, modeA) = sorted[i]
            val (fB, vB, _) = sorted[i + 1]
            if (frame == fA) return vA
            if (frame == fB) return vB
            if (frame in fA..fB) {
                val rawT = (frame - fA).toFloat() / (fB - fA).coerceAtLeast(1).toFloat()
                return if (isAngle) {
                    InterpolationMath.interpolateAngle(vA, vB, rawT, modeA)
                } else {
                    InterpolationMath.interpolateScalar(vA, vB, rawT, modeA)
                }
            }
        }
        return sorted.last().second
    }

    fun valueOfCameraChannel(cam: Dxr3DCamera, ch: Camera3DAnimChannel): Float = when (ch) {
        Camera3DAnimChannel.YAW -> cam.yawDeg
        Camera3DAnimChannel.PITCH -> cam.pitchDeg
        Camera3DAnimChannel.DISTANCE -> cam.distance
        Camera3DAnimChannel.TARGET_X -> cam.targetX
        Camera3DAnimChannel.TARGET_Y -> cam.targetY
        Camera3DAnimChannel.TARGET_Z -> cam.targetZ
        Camera3DAnimChannel.FOV -> cam.fovDeg
    }

    fun withCameraChannel(cam: Dxr3DCamera, ch: Camera3DAnimChannel, v: Float): Dxr3DCamera = when (ch) {
        Camera3DAnimChannel.YAW -> cam.copy(yawDeg = v)
        Camera3DAnimChannel.PITCH -> cam.copy(pitchDeg = v.coerceIn(-85f, 85f))
        Camera3DAnimChannel.DISTANCE -> cam.copy(distance = v.coerceIn(0.4f, 30f))
        Camera3DAnimChannel.TARGET_X -> cam.copy(targetX = v)
        Camera3DAnimChannel.TARGET_Y -> cam.copy(targetY = v)
        Camera3DAnimChannel.TARGET_Z -> cam.copy(targetZ = v)
        Camera3DAnimChannel.FOV -> cam.copy(fovDeg = v.coerceIn(15f, 110f))
    }

    /**
     * Generates real, fully editable keyframe clips (never hardcoded playback overrides).
     */
    fun createPresetClip(preset: ClipPresetType, fps: Int = 24): DxrAnimationClip {
        val boneKeys = mutableListOf<BoneKeyframe>()
        val facialKeys = mutableListOf<FacialKeyframe>()
        fun bk(bone: HumanoidBone, frame: Int, rx: Float = 0f, ry: Float = 0f, rz: Float = 0f, py: Float = 0f) {
            boneKeys.add(BoneKeyframe(bone = bone, frame = frame, transform = BoneTransform(posY = py, rotXDeg = rx, rotYDeg = ry, rotZDeg = rz)))
        }
        fun fk(ch: FacialControlChannel, frame: Int, weight: Float) {
            facialKeys.add(FacialKeyframe(channel = ch, frame = frame, weight = weight))
        }

        val dur = when (preset) {
            ClipPresetType.IDLE -> {
                bk(HumanoidBone.CHEST, 0, rx = 0f); bk(HumanoidBone.CHEST, 24, rx = 3.5f); bk(HumanoidBone.CHEST, 48, rx = 0f)
                bk(HumanoidBone.HIPS, 0, py = 0f); bk(HumanoidBone.HIPS, 24, py = 0.015f); bk(HumanoidBone.HIPS, 48, py = 0f)
                bk(HumanoidBone.LEFT_UPPER_ARM, 0, rz = 12f); bk(HumanoidBone.LEFT_UPPER_ARM, 24, rz = 15f); bk(HumanoidBone.LEFT_UPPER_ARM, 48, rz = 12f)
                bk(HumanoidBone.RIGHT_UPPER_ARM, 0, rz = -12f); bk(HumanoidBone.RIGHT_UPPER_ARM, 24, rz = -15f); bk(HumanoidBone.RIGHT_UPPER_ARM, 48, rz = -12f)
                fk(FacialControlChannel.BLINK_LEFT, 0, 0f); fk(FacialControlChannel.BLINK_LEFT, 28, 0f); fk(FacialControlChannel.BLINK_LEFT, 31, 1f); fk(FacialControlChannel.BLINK_LEFT, 34, 0f)
                fk(FacialControlChannel.BLINK_RIGHT, 0, 0f); fk(FacialControlChannel.BLINK_RIGHT, 28, 0f); fk(FacialControlChannel.BLINK_RIGHT, 31, 1f); fk(FacialControlChannel.BLINK_RIGHT, 34, 0f)
                49
            }
            ClipPresetType.WALKING -> {
                val frames = listOf(0, 12, 24, 36, 48)
                frames.forEachIndexed { idx, f ->
                    val s = if (idx % 2 == 0) 0f else if (idx == 1) 1f else -1f
                    bk(HumanoidBone.LEFT_UPPER_LEG, f, rx = -30f * s)
                    bk(HumanoidBone.RIGHT_UPPER_LEG, f, rx = 30f * s)
                    bk(HumanoidBone.LEFT_LOWER_LEG, f, rx = if (s < 0f) 28f else 6f)
                    bk(HumanoidBone.RIGHT_LOWER_LEG, f, rx = if (s > 0f) 28f else 6f)
                    bk(HumanoidBone.LEFT_UPPER_ARM, f, rx = 24f * s, rz = 10f)
                    bk(HumanoidBone.RIGHT_UPPER_ARM, f, rx = -24f * s, rz = -10f)
                    bk(HumanoidBone.HIPS, f, py = if (idx % 2 == 0) 0f else 0.03f, ry = 6f * s)
                    bk(HumanoidBone.SPINE, f, ry = -6f * s)
                }
                49
            }
            ClipPresetType.RUNNING -> {
                val frames = listOf(0, 8, 16, 24, 32)
                frames.forEachIndexed { idx, f ->
                    val s = if (idx % 2 == 0) 0f else if (idx == 1) 1f else -1f
                    bk(HumanoidBone.SPINE, f, rx = 18f, ry = -10f * s)
                    bk(HumanoidBone.LEFT_UPPER_LEG, f, rx = -52f * s)
                    bk(HumanoidBone.RIGHT_UPPER_LEG, f, rx = 52f * s)
                    bk(HumanoidBone.LEFT_LOWER_LEG, f, rx = if (s < 0f) 62f else 18f)
                    bk(HumanoidBone.RIGHT_LOWER_LEG, f, rx = if (s > 0f) 62f else 18f)
                    bk(HumanoidBone.LEFT_UPPER_ARM, f, rx = 45f * s, rz = 12f)
                    bk(HumanoidBone.RIGHT_UPPER_ARM, f, rx = -45f * s, rz = -12f)
                    bk(HumanoidBone.LEFT_LOWER_ARM, f, rx = -70f)
                    bk(HumanoidBone.RIGHT_LOWER_ARM, f, rx = -70f)
                    bk(HumanoidBone.HIPS, f, py = if (idx % 2 == 0) -0.02f else 0.07f)
                }
                33
            }
            ClipPresetType.HEAD_TURN -> {
                bk(HumanoidBone.NECK, 0, ry = 0f); bk(HumanoidBone.NECK, 15, ry = 20f); bk(HumanoidBone.NECK, 35, ry = -20f); bk(HumanoidBone.NECK, 50, ry = 0f)
                bk(HumanoidBone.HEAD, 0, ry = 0f); bk(HumanoidBone.HEAD, 15, ry = 42f); bk(HumanoidBone.HEAD, 35, ry = -42f); bk(HumanoidBone.HEAD, 50, ry = 0f)
                51
            }
            ClipPresetType.HAND_WAVE -> {
                bk(HumanoidBone.RIGHT_UPPER_ARM, 0, rx = -15f, rz = -110f)
                bk(HumanoidBone.RIGHT_LOWER_ARM, 0, rx = -45f, rz = -20f)
                bk(HumanoidBone.RIGHT_HAND, 0, rz = -28f)
                bk(HumanoidBone.RIGHT_HAND, 8, rz = 28f)
                bk(HumanoidBone.RIGHT_HAND, 16, rz = -28f)
                bk(HumanoidBone.RIGHT_HAND, 24, rz = 28f)
                bk(HumanoidBone.RIGHT_HAND, 32, rz = -28f)
                bk(HumanoidBone.RIGHT_UPPER_ARM, 32, rx = -15f, rz = -110f)
                fk(FacialControlChannel.SMILE, 0, 0.7f); fk(FacialControlChannel.SMILE, 32, 0.7f)
                33
            }
            ClipPresetType.DANCING -> {
                for (i in 0..4) {
                    val f = i * 12
                    val s = if (i % 2 == 0) 1f else -1f
                    bk(HumanoidBone.HIPS, f, py = if (i % 2 == 0) -0.04f else 0.03f, rz = 12f * s, ry = 14f * s)
                    bk(HumanoidBone.SPINE, f, rz = -10f * s, ry = -12f * s)
                    bk(HumanoidBone.LEFT_UPPER_ARM, f, rx = -60f, rz = 40f + 25f * s)
                    bk(HumanoidBone.RIGHT_UPPER_ARM, f, rx = -60f, rz = -40f + 25f * s)
                    bk(HumanoidBone.LEFT_LOWER_ARM, f, rx = -45f)
                    bk(HumanoidBone.RIGHT_LOWER_ARM, f, rx = -45f)
                    bk(HumanoidBone.HEAD, f, ry = 15f * s, rz = 8f * s)
                }
                fk(FacialControlChannel.SMILE, 0, 0.8f); fk(FacialControlChannel.SMILE, 48, 0.8f)
                49
            }
            ClipPresetType.LOOKING_AROUND -> {
                bk(HumanoidBone.HEAD, 0, rx = 0f, ry = 0f)
                bk(HumanoidBone.HEAD, 16, rx = -10f, ry = 48f)
                bk(HumanoidBone.HEAD, 32, rx = 12f, ry = 15f)
                bk(HumanoidBone.HEAD, 48, rx = -8f, ry = -48f)
                bk(HumanoidBone.HEAD, 64, rx = 0f, ry = 0f)
                fk(FacialControlChannel.EYE_LOOK_X, 0, 0f)
                fk(FacialControlChannel.EYE_LOOK_X, 16, 0.8f)
                fk(FacialControlChannel.EYE_LOOK_X, 48, -0.8f)
                fk(FacialControlChannel.EYE_LOOK_X, 64, 0f)
                65
            }
            ClipPresetType.SINGING -> {
                val steps = 8
                for (i in 0..steps) {
                    val f = i * 8
                    val phase = i * 0.9f
                    bk(HumanoidBone.HEAD, f, rx = 6f * sin(phase), ry = 12f * sin(phase * 0.5f))
                    bk(HumanoidBone.CHEST, f, rx = 4f * sin(phase))
                    val isOpen = i % 2 == 1
                    fk(FacialControlChannel.SING_A, f, if (i % 4 == 1) 0.9f else 0f)
                    fk(FacialControlChannel.SING_O, f, if (i % 4 == 3) 0.85f else 0f)
                    fk(FacialControlChannel.MOUTH_OPEN, f, if (isOpen) 0.72f else 0.12f)
                    fk(FacialControlChannel.BROW_RAISE, f, if (isOpen) 0.55f else 0.15f)
                }
                65
            }
            ClipPresetType.BLINKING -> {
                val blinkStarts = listOf(10, 38)
                fk(FacialControlChannel.BLINK_LEFT, 0, 0f); fk(FacialControlChannel.BLINK_RIGHT, 0, 0f)
                blinkStarts.forEach { s ->
                    fk(FacialControlChannel.BLINK_LEFT, s, 0f); fk(FacialControlChannel.BLINK_RIGHT, s, 0f)
                    fk(FacialControlChannel.BLINK_LEFT, s + 2, 1f); fk(FacialControlChannel.BLINK_RIGHT, s + 2, 1f)
                    fk(FacialControlChannel.BLINK_LEFT, s + 5, 0f); fk(FacialControlChannel.BLINK_RIGHT, s + 5, 0f)
                }
                fk(FacialControlChannel.BLINK_LEFT, 60, 0f); fk(FacialControlChannel.BLINK_RIGHT, 60, 0f)
                61
            }
        }

        val tracks = buildList {
            boneKeys.map { it.bone }.distinct().forEach { b ->
                add(AnimationTrack3D(name = b.label, type = Track3DType.BONE, targetKey = b.name))
            }
            facialKeys.map { it.channel }.distinct().forEach { ch ->
                add(AnimationTrack3D(name = ch.label, type = Track3DType.FACIAL, targetKey = ch.name))
            }
        }

        return DxrAnimationClip(
            name = preset.label,
            durationFrames = dur,
            fps = fps,
            loop = true,
            boneKeyframes = boneKeys,
            facialKeyframes = facialKeys,
            tracks = tracks,
        )
    }
}
