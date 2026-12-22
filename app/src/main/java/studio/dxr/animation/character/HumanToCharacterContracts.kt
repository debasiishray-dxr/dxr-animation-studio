package studio.dxr.animation.character

/**
 * Human-to-Character Engine Foundation (Phase 1 — Architecture & Contracts Only).
 *
 * PRIVACY GUARANTEE:
 * User photographs must remain strictly on-device unless the user grants explicit,
 * informed consent for a future opt-in cloud model. No inference or upload runs in Phase 1.
 */
enum class HumanToCharStage(
    val order: Int,
    val title: String,
    val summary: String,
) {
    IMAGE_INPUT(1, "Image Input", "Single or multi-angle photo selection via Android SAF"),
    PREPROCESSING(2, "Preprocessing", "EXIF orientation, normalization, lighting balance"),
    SEGMENTATION(3, "Human Segmentation", "Isolate subject silhouette, hair & garments"),
    POSE_ESTIMATION(4, "Pose Estimation", "Extract skeletal landmarks & joint orientation"),
    APPEARANCE_EXTRACTION(5, "Appearance Extraction", "Preserve skin tone, face identity, hair & outfit"),
    CHARACTER_GENERATION(6, "Character Generation", "Convert features into 2D cutout or 3D GLB mesh"),
    VALIDATION(7, "Character Validation", "Verify identity consistency & rig joint weights"),
    EXPORT(8, "Export", "Bundle character package into the DXR Asset Library"),
}

data class HumanPhotoInput(
    val uriStrings: List<String>,
    val userConsentForExternalProcessing: Boolean = false,
)

data class SegmentedHumanData(
    val maskPath: String,
    val confidence: Float,
)

data class PoseLandmarkSet(
    val joints: Map<CharacterRigPart, Pair<Float, Float>>,
)

data class AppearanceProfile(
    val preservedSkinHex: Long,
    val preservedHairHex: Long,
    val preservedOutfitPalette: List<Long>,
    val identityEmbeddingPath: String? = null,
)

interface ImageInputSource {
    suspend fun collectPhotos(uris: List<String>): Result<HumanPhotoInput>
}

interface ImagePreprocessor {
    suspend fun preprocess(input: HumanPhotoInput): Result<HumanPhotoInput>
}

interface HumanSegmenter {
    suspend fun segment(input: HumanPhotoInput): Result<SegmentedHumanData>
}

interface PoseEstimator {
    suspend fun estimatePose(input: HumanPhotoInput): Result<PoseLandmarkSet>
}

interface AppearanceExtractor {
    suspend fun extract(input: HumanPhotoInput, mask: SegmentedHumanData): Result<AppearanceProfile>
}

interface CharacterGenerator {
    suspend fun generate2D(profile: AppearanceProfile, pose: PoseLandmarkSet): Result<CustomCharacterSpec>
    suspend fun generate3D(profile: AppearanceProfile, pose: PoseLandmarkSet): Result<String>
}

interface CharacterValidator {
    fun validateConsistency(spec: CustomCharacterSpec, profile: AppearanceProfile): Boolean
}

interface CharacterExporter {
    suspend fun exportCharacterPackage(spec: CustomCharacterSpec, outputDir: String): Result<String>
}

interface HumanToCharacterPipeline {
    val isModelIntegrated: Boolean
    suspend fun runPipeline(input: HumanPhotoInput, target3D: Boolean): Result<String>
}
