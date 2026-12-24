package studio.dxr.animation.human2char

import com.squareup.moshi.JsonClass
import studio.dxr.animation.character.BodyType
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.FacialStructure
import studio.dxr.animation.character.HumanToCharStage
import studio.dxr.animation.character.RigBoneTransform
import studio.dxr.animation.d3.HumanoidBone
import java.util.UUID

enum class ModelAvailabilityStatus(val label: String) {
    AVAILABLE("Ready on-device"),
    MODEL_MISSING("Model file missing"),
    RUNTIME_UNAVAILABLE("Native ML runtime unavailable"),
    ERROR("Initialization error"),
}

data class ModelDescriptor(
    val id: String,
    val displayName: String,
    val assetPath: String,
    val precision: String,
    val byteSize: Long,
    val sourceUrl: String,
    val license: String,
    val sha256: String,
)

data class ModelHealthReport(
    val descriptor: ModelDescriptor,
    val status: ModelAvailabilityStatus,
    val detail: String,
) {
    val isReady: Boolean get() = status == ModelAvailabilityStatus.AVAILABLE
}

object MediaPipeModelRegistry {
    const val RUNTIME_ARTIFACT = "com.google.mediapipe:tasks-vision:0.10.35"

    val POSE_LANDMARKER_LITE = ModelDescriptor(
        id = "pose_landmarker_lite",
        displayName = "MediaPipe Pose Landmarker (Lite)",
        assetPath = "models/pose_landmarker_lite.task",
        precision = "float16",
        byteSize = 5_777_746L,
        sourceUrl = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/latest/pose_landmarker_lite.task",
        license = "Apache-2.0",
        sha256 = "59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a",
    )

    val SELFIE_MULTICLASS_SEGMENTER = ModelDescriptor(
        id = "selfie_multiclass_256x256",
        displayName = "MediaPipe Selfie Multiclass Segmenter",
        assetPath = "models/selfie_multiclass_256x256.tflite",
        precision = "float32",
        byteSize = 16_371_837L,
        sourceUrl = "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite",
        license = "Apache-2.0",
        sha256 = "c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0",
    )
}

class ModelUnavailableException(
    val modelId: String,
    val status: ModelAvailabilityStatus,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

enum class CropPreset(val label: String, val aspectRatio: Float?) {
    FULL("Full", null),
    PORTRAIT_3_4("3:4", 3f / 4f),
    SQUARE_1_1("1:1", 1f),
    UPPER_BODY("Upper", 4f / 5f),
}

@JsonClass(generateAdapter = true)
data class CropRectNormalized(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun normalized(): CropRectNormalized {
        val l = left.coerceIn(0f, 0.9f)
        val t = top.coerceIn(0f, 0.9f)
        val r = right.coerceIn(l + 0.1f, 1f)
        val b = bottom.coerceIn(t + 0.1f, 1f)
        return CropRectNormalized(l, t, r, b)
    }

    companion object {
        val FULL = CropRectNormalized(0f, 0f, 1f, 1f)
    }
}

data class PreprocessedPhoto(
    val workingFilePath: String,
    val widthPx: Int,
    val heightPx: Int,
    val originalWidthPx: Int,
    val originalHeightPx: Int,
    val exifOrientation: Int,
    val exifTransformLabel: String,
    val cropRect: CropRectNormalized,
    val lightingNormalized: Boolean,
) {
    val aspectRatio: Float get() = if (heightPx > 0) widthPx.toFloat() / heightPx.toFloat() else 1f
}

/**
 * Class IDs match Google MediaPipe `selfie_multiclass_256x256.tflite` outputs exactly.
 */
enum class SegmentationClass(val classId: Int, val label: String) {
    BACKGROUND(0, "Background"),
    HAIR(1, "Hair"),
    BODY_SKIN(2, "Body Skin"),
    FACE_SKIN(3, "Face Skin"),
    CLOTHES(4, "Clothes"),
    ACCESSORIES(5, "Accessories");

    val isForeground: Boolean get() = this != BACKGROUND

    companion object {
        fun fromId(id: Int): SegmentationClass = entries.firstOrNull { it.classId == id } ?: BACKGROUND
    }
}

data class SegmentationResult(
    val maskWidth: Int,
    val maskHeight: Int,
    val classMap: ByteArray,
    val foregroundConfidenceMap: FloatArray,
    val overallForegroundConfidence: Float,
    val foregroundCoverageRatio: Float,
    val classPixelCounts: Map<SegmentationClass, Int>,
    val cutoutPngPath: String,
    val maskPngPath: String,
    val modelId: String,
    val inferenceMs: Long,
    val warnings: List<String> = emptyList(),
) {
    val hasReliableHair: Boolean
        get() = (classPixelCounts[SegmentationClass.HAIR] ?: 0) >= MIN_REGION_PIXELS

    val hasReliableFaceSkin: Boolean
        get() = (classPixelCounts[SegmentationClass.FACE_SKIN] ?: 0) >= MIN_REGION_PIXELS

    val hasReliableClothes: Boolean
        get() = (classPixelCounts[SegmentationClass.CLOTHES] ?: 0) >= MIN_REGION_PIXELS

    companion object {
        const val MIN_REGION_PIXELS = 40
    }
}

@JsonClass(generateAdapter = true)
data class PoseLandmarkPoint(
    val index: Int,
    val name: String,
    val mappedRigPart: CharacterRigPart? = null,
    val mappedHumanoidBone: HumanoidBone? = null,
    val x: Float,
    val y: Float,
    val z: Float = 0f,
    val visibility: Float = 0f,
    val presence: Float = 0f,
    val isReliable: Boolean = false,
) {
    val confidence: Float get() = minOf(visibility.coerceIn(0f, 1f), presence.coerceIn(0f, 1f))
}

data class PoseEstimationResult(
    val landmarks: List<PoseLandmarkPoint>,
    val mappedJoints: Map<CharacterRigPart, PoseLandmarkPoint>,
    val overallConfidence: Float,
    val reliableCount: Int,
    val missingReliableParts: List<CharacterRigPart>,
    val includesFaceLandmarks: Boolean,
    val modelId: String,
    val inferenceMs: Long,
    val warnings: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class FaceBoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

@JsonClass(generateAdapter = true)
data class BodyProportionMetrics(
    val shoulderToHipRatio: Float? = null,
    val torsoToLegRatio: Float? = null,
    val headToBodyRatio: Float? = null,
    val estimatedBodyType: BodyType = BodyType.AVERAGE,
    val estimatedFacialStructure: FacialStructure = FacialStructure.OVAL,
    val isUpperBodyOnly: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ExtractedAppearance(
    val skinColorHex: Long? = null,
    val skinConfidence: Float = 0f,
    val skinSampleSource: String = "Unavailable",
    val hairColorHex: Long? = null,
    val hairConfidence: Float = 0f,
    val clothingPaletteHex: List<Long> = emptyList(),
    val clothingConfidence: Float = 0f,
    val faceBox: FaceBoundingBox? = null,
    val proportions: BodyProportionMetrics = BodyProportionMetrics(),
    val hairRegionRatio: Float = 0f,
    val clothingRegionRatio: Float = 0f,
    val notes: List<String> = emptyList(),
)

enum class CharacterRepresentationType(val label: String, val honestSummary: String) {
    CUTOUT_2D("2D Cutout Character", "Transparent foreground silhouette with pose rig"),
    LAYERED_2_5D("2.5D Layered Character", "Separated body regions with depth & joint pivots"),
    MANNEQUIN_PREVIEW_3D(
        "3D Mannequin Preview",
        "Stylized parametric GLB mannequin colored from photo (not a reconstructed human mesh)",
    ),
}

@JsonClass(generateAdapter = true)
data class CharacterDraftRegion(
    val part: CharacterRigPart,
    val label: String,
    val regionPngPath: String,
    val pivotNormalizedX: Float,
    val pivotNormalizedY: Float,
    val boundsLeft: Float,
    val boundsTop: Float,
    val boundsRight: Float,
    val boundsBottom: Float,
    val zOrder: Int,
    val pixelCount: Int,
)

/**
 * Clean extension point for future multi-view AI 3D reconstruction pipelines.
 * Phase 8.1 does NOT fabricate a photorealistic 3D human mesh from a single photo.
 */
@JsonClass(generateAdapter = true)
data class MultiView3DReconstructionRequest(
    val draftId: String,
    val referenceImagePaths: List<String>,
    val targetRigId: String = "dxr_humanoid_20_bone",
    val requiresExternalConsent: Boolean = true,
    val status: String = "RESERVED_FOR_FUTURE_PHASE",
)

@JsonClass(generateAdapter = true)
data class CharacterDraft(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val modifiedAtEpochMs: Long = System.currentTimeMillis(),
    val spec: CustomCharacterSpec,
    val sourcePhotoPath: String? = null,
    val croppedPhotoPath: String? = null,
    val cutoutPngPath: String? = null,
    val maskPngPath: String? = null,
    val segmentationModelId: String = MediaPipeModelRegistry.SELFIE_MULTICLASS_SEGMENTER.id,
    val poseModelId: String = MediaPipeModelRegistry.POSE_LANDMARKER_LITE.id,
    val segmentationConfidence: Float = 0f,
    val poseConfidence: Float = 0f,
    val poseLandmarks: List<PoseLandmarkPoint> = emptyList(),
    val appearance: ExtractedAppearance = ExtractedAppearance(),
    val regions: List<CharacterDraftRegion> = emptyList(),
    val jointTransforms: Map<String, RigBoneTransform> = emptyMap(),
    val representationType: CharacterRepresentationType = CharacterRepresentationType.LAYERED_2_5D,
    val glbPreviewPath: String? = null,
    val isReconstructed3DMesh: Boolean = false,
    val exportedPackagePath: String? = null,
    val future3DRequest: MultiView3DReconstructionRequest? = null,
    val warnings: List<String> = emptyList(),
)

enum class HumanToCharStep(val index: Int, val label: String) {
    IMPORT(0, "Import"),
    ANALYZE(1, "Analyze"),
    CUSTOMIZE(2, "Customize"),
    PREVIEW(3, "Preview"),
    SAVE(4, "Save"),
}

enum class PreviewCompareMode(val label: String) {
    CHARACTER("Character"),
    SIDE_BY_SIDE("Compare"),
    ORIGINAL("Original"),
}

data class PipelineProgress(
    val stage: HumanToCharStage,
    val fraction: Float,
    val statusText: String,
)

data class HumanToCharUiState(
    val activeStep: HumanToCharStep = HumanToCharStep.IMPORT,
    val selectedDraftId: String = UUID.randomUUID().toString(),
    val importedPhotoPath: String? = null,
    val importedPhotoWidth: Int = 0,
    val importedPhotoHeight: Int = 0,
    val cropPreset: CropPreset = CropPreset.FULL,
    val cropRect: CropRectNormalized = CropRectNormalized.FULL,
    val normalizeLighting: Boolean = true,
    val segmenterHealth: ModelHealthReport? = null,
    val poseHealth: ModelHealthReport? = null,
    val isAnalyzing: Boolean = false,
    val progress: PipelineProgress? = null,
    val stageConfidences: Map<HumanToCharStage, Float> = emptyMap(),
    val analysisError: String? = null,
    val isModelUnavailableError: Boolean = false,
    val segmentationResult: SegmentationResult? = null,
    val poseResult: PoseEstimationResult? = null,
    val extractedAppearance: ExtractedAppearance? = null,
    val draft: CharacterDraft? = null,
    val draftSpec: CustomCharacterSpec = CustomCharacterSpec(name = "Photo Character"),
    val showSkeletonOverlay: Boolean = true,
    val showReferenceUnderlay: Boolean = false,
    val compareMode: PreviewCompareMode = PreviewCompareMode.CHARACTER,
    val selectedJointPart: CharacterRigPart = CharacterRigPart.HEAD,
    val jointTransforms: Map<String, RigBoneTransform> = emptyMap(),
    val savedDrafts: List<CharacterDraft> = emptyList(),
    val isSaving: Boolean = false,
    val isExporting: Boolean = false,
    val isGeneratingGlbPreview: Boolean = false,
    val lastExportMessage: String? = null,
)
