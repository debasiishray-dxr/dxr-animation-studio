package studio.dxr.animation.core

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.UUID

enum class WorkspaceMode(
    val displayName: String,
    val shortLabel: String,
    val description: String,
) {
    MODE_2D("2D Animation", "2D", "Layered cutout, puppet rigs, motion-comic FX"),
    MODE_2_5D("2.5D Parallax", "2.5D", "Multi-plane depth composition & dynamic camera"),
    MODE_3D("3D Studio", "3D", "Independent 3D pipeline prepared for Filament & GLB/glTF"),
}

enum class RenderMode(val displayName: String) {
    PREVIEW_FAST("Preview (Draft)"),
    BALANCED("Balanced"),
    STUDIO_HIGH("Studio Quality"),
}

enum class ResolutionPreset(
    val label: String,
    val width: Int,
    val height: Int,
) {
    HD_1080P("1920 × 1080 (16:9)", 1920, 1080),
    VERTICAL_REEL("1080 × 1920 (9:16)", 1080, 1920),
    SQUARE_1080("1080 × 1080 (1:1)", 1080, 1080),
    CINEMA_4K("3840 × 2160 (4K)", 3840, 2160),
    HD_720P("1280 × 720 (720p)", 1280, 720),
}

enum class AssetType(val label: String) {
    IMAGE("Image"),
    AUDIO("Audio"),
    MODEL_3D("3D Model"),
    REFERENCE_PHOTO("Reference"),
    OTHER("Other"),
}

@JsonClass(generateAdapter = true)
data class DxrProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val projectVersion: Int = 1,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val modifiedAtEpochMs: Long = System.currentTimeMillis(),
    val workspaceMode: WorkspaceMode = WorkspaceMode.MODE_2D,
    val renderMode: RenderMode = RenderMode.BALANCED,
    val widthPx: Int = 1920,
    val heightPx: Int = 1080,
    val frameRate: Int = 24,
    val durationMs: Long = 10_000L,
    val thumbnailPath: String? = null,
    val assetIds: List<String> = emptyList(),
) {
    val totalFrames: Int
        get() = ((durationMs / 1000.0) * frameRate).toInt().coerceAtLeast(1)

    val resolutionLabel: String
        get() = "${widthPx}×${heightPx}"
}

@JsonClass(generateAdapter = true)
data class AssetReference(
    val id: String = UUID.randomUUID().toString(),
    val projectId: String? = null,
    val displayName: String,
    val uriString: String,
    val mimeType: String,
    val assetType: AssetType,
    val sizeBytes: Long = 0L,
    val importedAtEpochMs: Long = System.currentTimeMillis(),
)

sealed interface ValidationResult {
    data object Valid : ValidationResult
    data class Invalid(val reason: String) : ValidationResult
}

object ProjectValidator {
    val supportedFrameRates = listOf(12, 15, 24, 25, 30, 60)

    fun validateProjectName(name: String): ValidationResult {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Project name cannot be empty.")
            trimmed.length > 64 -> ValidationResult.Invalid("Project name must be 64 characters or fewer.")
            else -> ValidationResult.Valid
        }
    }

    fun validateProject(project: DxrProject): ValidationResult {
        val nameCheck = validateProjectName(project.name)
        if (nameCheck is ValidationResult.Invalid) return nameCheck
        return when {
            project.id.isBlank() -> ValidationResult.Invalid("Project ID cannot be blank.")
            project.widthPx < 128 || project.heightPx < 128 -> ValidationResult.Invalid("Dimensions must be at least 128 px.")
            project.frameRate !in supportedFrameRates -> ValidationResult.Invalid("Unsupported frame rate: ${project.frameRate}.")
            project.durationMs < 1000L -> ValidationResult.Invalid("Duration must be at least 1 second.")
            else -> ValidationResult.Valid
        }
    }

    fun validateAsset(asset: AssetReference): ValidationResult {
        return when {
            asset.displayName.isBlank() -> ValidationResult.Invalid("Asset name cannot be blank.")
            asset.uriString.isBlank() -> ValidationResult.Invalid("Asset URI cannot be blank.")
            asset.sizeBytes < 0L -> ValidationResult.Invalid("Asset size cannot be negative.")
            else -> ValidationResult.Valid
        }
    }

    fun classifyAssetType(mimeType: String?, fileName: String): AssetType {
        val mime = mimeType?.lowercase().orEmpty()
        val lower = fileName.lowercase()
        return when {
            mime.startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") -> AssetType.IMAGE
            mime.startsWith("audio/") || lower.endsWith(".wav") || lower.endsWith(".flac") || lower.endsWith(".mp3") -> AssetType.AUDIO
            lower.endsWith(".glb") || lower.endsWith(".gltf") || mime == "model/gltf-binary" || mime == "model/gltf+json" -> AssetType.MODEL_3D
            else -> AssetType.OTHER
        }
    }
}

object ProjectSerializer {
    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val projectAdapter by lazy { moshi.adapter(DxrProject::class.java).indent("  ") }
    private val stringListAdapter by lazy {
        val type = com.squareup.moshi.Types.newParameterizedType(List::class.java, String::class.java)
        moshi.adapter<List<String>>(type)
    }

    fun toJson(project: DxrProject): String = projectAdapter.toJson(project)

    fun fromJson(json: String): Result<DxrProject> = runCatching {
        projectAdapter.fromJson(json) ?: error("Invalid DXR project JSON payload")
    }

    fun assetIdsToJson(ids: List<String>): String = stringListAdapter.toJson(ids)

    fun assetIdsFromJson(json: String): List<String> = runCatching {
        stringListAdapter.fromJson(json).orEmpty()
    }.getOrDefault(emptyList())
}
