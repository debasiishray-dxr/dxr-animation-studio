package studio.dxr.animation.core

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import studio.dxr.animation.animation.SceneData
import java.util.UUID

enum class WorkspaceMode(
    val displayName: String,
    val shortLabel: String,
    val description: String,
) {
    MODE_2D("2D Animation", "2D", "Layered cutout, puppet rigs, keyframe playback"),
    MODE_2_5D("2.5D Parallax", "2.5D", "Depth metadata ready for future multi-plane compositing"),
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
    val projectVersion: Int = 6,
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
    // Nullable/defaulted so Phase 1 JSON payloads load cleanly without failure
    val scene: SceneData? = null,
) {
    val totalFrames: Int
        get() = ((durationMs / 1000.0) * frameRate).toInt().coerceAtLeast(1)

    val resolutionLabel: String
        get() = "${widthPx}×${heightPx}"

    val effectiveScene: SceneData
        get() = scene ?: SceneData()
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
    // Phase 2 managed storage metadata (defaults preserve Phase 1 compatibility)
    val localFilePath: String? = null,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val hasAlpha: Boolean = false,
    val contentHash: String? = null,
)

sealed interface ValidationResult {
    data object Valid : ValidationResult
    data class Invalid(val reason: String) : ValidationResult
}

object ProjectValidator {
    val supportedFrameRates = listOf(12, 24, 25, 30, 60)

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
            mime.startsWith("audio/") || lower.endsWith(".wav") || lower.endsWith(".flac") || lower.endsWith(".mp3") || lower.endsWith(".aac") || lower.endsWith(".m4a") || lower.endsWith(".ogg") || lower.endsWith(".opus") -> AssetType.AUDIO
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
    private val sceneAdapter by lazy { moshi.adapter(SceneData::class.java) }
    private val stringListAdapter by lazy {
        val type = com.squareup.moshi.Types.newParameterizedType(List::class.java, String::class.java)
        moshi.adapter<List<String>>(type)
    }

    fun toJson(project: DxrProject): String = projectAdapter.toJson(project)

    fun fromJson(json: String): Result<DxrProject> = runCatching {
        val parsed = projectAdapter.fromJson(json) ?: error("Invalid DXR project JSON payload")
        // Upgrade Phase 1 & Phase 2 projects safely into memory without discarding metadata
        val baseScene = parsed.scene ?: SceneData()
        val normalizedScene = if (baseScene.depthPlanes.isEmpty()) {
            baseScene.copy(depthPlanes = studio.dxr.animation.animation.DxrDepthPlane.defaultPlanes())
        } else {
            baseScene
        }
        parsed.copy(scene = normalizedScene)
    }

    fun sceneToJson(scene: SceneData): String = sceneAdapter.toJson(scene)

    fun sceneFromJson(json: String): SceneData {
        if (json.isBlank()) return SceneData()
        return runCatching {
            val parsed = sceneAdapter.fromJson(json) ?: SceneData()
            if (parsed.depthPlanes.isEmpty()) {
                parsed.copy(depthPlanes = studio.dxr.animation.animation.DxrDepthPlane.defaultPlanes())
            } else {
                parsed
            }
        }.getOrDefault(SceneData())
    }

    fun assetIdsToJson(ids: List<String>): String = stringListAdapter.toJson(ids)

    fun assetIdsFromJson(json: String): List<String> = runCatching {
        stringListAdapter.fromJson(json).orEmpty()
    }.getOrDefault(emptyList())
}
