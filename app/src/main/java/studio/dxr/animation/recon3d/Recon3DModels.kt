package studio.dxr.animation.recon3d

import com.squareup.moshi.JsonClass
import studio.dxr.animation.character.HairStyle
import studio.dxr.animation.d3.Vec3
import java.util.UUID

enum class ReconstructionMode(val label: String, val summary: String) {
    SINGLE_VIEW("Single-View", "1 front photo — estimates unseen sides & back (lower confidence)"),
    MULTI_VIEW("Multi-View", "Front + Side + Rear photos — aligns silhouettes for consistent depth & back colors"),
}

enum class ReconViewRole(val label: String) {
    FRONT("Front"),
    SIDE("Side"),
    REAR("Rear"),
}

enum class ReconProviderType(val label: String, val isLocal: Boolean, val isNeuralAi: Boolean) {
    LOCAL_SILHOUETTE_GEOMETRY(
        label = "On-Device Silhouette Lofting",
        isLocal = true,
        isNeuralAi = false,
    ),
    EXTERNAL_GPU_SERVICE(
        label = "External GPU Service (Opt-In)",
        isLocal = false,
        isNeuralAi = true,
    ),
}

enum class PolygonBudget(
    val label: String,
    val radialSegments: Int,
    val verticalSlices: Int,
    val maxTriangles: Int,
    val textureSizePx: Int,
) {
    LOW("Mobile Lite (~2K tris)", radialSegments = 10, verticalSlices = 14, maxTriangles = 3_500, textureSizePx = 256),
    MEDIUM("Balanced (~5K tris)", radialSegments = 16, verticalSlices = 22, maxTriangles = 8_500, textureSizePx = 512),
    HIGH("Studio (~10K tris)", radialSegments = 22, verticalSlices = 30, maxTriangles = 16_000, textureSizePx = 1024),
}

enum class ReconLightingPreset(val label: String) {
    THREE_POINT_STUDIO("Studio 3-Pt"),
    DRAMATIC_RIM("Dramatic Rim"),
    ANIME_FLAT("Anime Flat"),
}

enum class ReconCameraAngle(val label: String, val yawDeg: Float, val pitchDeg: Float) {
    FRONT("Front", 0f, 6f),
    THREE_QUARTER("3/4", 35f, 10f),
    SIDE("Side", 90f, 6f),
    REAR("Rear", 180f, 6f),
}

/**
 * All 9 requested Phase 8.2 style presets. Every preset directly modifies actual
 * geometry proportions, hair card styling, PBR roughness/metallic, and shader/atlas treatment.
 */
enum class ReconStylePreset(
    val label: String,
    val headScale: Float,
    val shoulderScale: Float,
    val torsoTaper: Float,
    val limbThickness: Float,
    val skinRoughness: Float,
    val outfitRoughness: Float,
    val outfitMetallic: Float,
    val accentMetallic: Float,
    val toonQuantizeLevels: Int, // 0 = continuous PBR, >0 = stylized manga/anime bands
    val rimEmissiveStrength: Float,
    val hairCardSpikeFactor: Float,
    val defaultAccentHex: Long,
    val doubleSided: Boolean,
) {
    REALISTIC("Realistic", 1.00f, 1.00f, 0.92f, 1.00f, 0.56f, 0.78f, 0.04f, 0.25f, 0, 0.0f, 0.05f, 0xFF3E4A5CL, false),
    SEMI_REALISTIC("Semi-Realistic", 1.04f, 1.02f, 0.90f, 0.98f, 0.50f, 0.65f, 0.08f, 0.35f, 0, 0.03f, 0.14f, 0xFF8B5CF6L, false),
    MODERN_GEN_Z("Modern Gen-Z", 1.06f, 1.05f, 0.96f, 1.08f, 0.48f, 0.62f, 0.12f, 0.42f, 0, 0.08f, 0.20f, 0xFF00E5FFL, false),
    INDIAN_CONTEMPORARY("Indian Contemporary", 1.02f, 1.00f, 0.94f, 0.96f, 0.52f, 0.58f, 0.18f, 0.55f, 0, 0.06f, 0.12f, 0xFFFF1E3CL, true),
    AMERICAN_MODERN("American Modern", 1.02f, 1.04f, 0.93f, 1.03f, 0.53f, 0.70f, 0.06f, 0.32f, 0, 0.02f, 0.10f, 0xFF2DD4BFL, false),
    KOREAN_URBAN("Korean Urban", 1.07f, 0.98f, 0.88f, 0.94f, 0.44f, 0.55f, 0.14f, 0.48f, 0, 0.06f, 0.24f, 0xFFE0119DL, false),
    MANGA_INSPIRED("Manga-Inspired", 1.12f, 0.96f, 0.86f, 0.92f, 0.82f, 0.86f, 0.0f, 0.05f, 3, 0.10f, 0.42f, 0xFF1E1E28L, true),
    ANIME_INSPIRED("Anime-Inspired", 1.15f, 0.94f, 0.84f, 0.90f, 0.76f, 0.80f, 0.02f, 0.15f, 4, 0.14f, 0.48f, 0xFFE0119DL, true),
    DXR_STYLIZED_3D("DXR Stylized 3D", 1.10f, 1.06f, 0.87f, 1.02f, 0.42f, 0.40f, 0.22f, 0.62f, 5, 0.18f, 0.30f, 0xFF00E5FFL, false),
}

enum class ReconMaterialSlot(val slotIndex: Int, val label: String) {
    SKIN(0, "Skin"),
    HAIR(1, "Hair"),
    OUTFIT_PRIMARY(2, "Outfit Primary"),
    OUTFIT_SECONDARY(3, "Outfit Secondary"),
    FACE_EYES(4, "Face & Eyes"),
    FOOTWEAR_ACCENT(5, "Footwear & Accent"),
}

/**
 * Audited catalog of real image-to-3D reconstruction models & their honest runtime/license constraints.
 */
@JsonClass(generateAdapter = true)
data class ImageTo3DModelSpec(
    val id: String,
    val displayName: String,
    val version: String,
    val officialSource: String,
    val license: String,
    val commercialUsePolicy: String,
    val supportsSingleView: Boolean,
    val supportsMultiView: Boolean,
    val inputFormat: String,
    val outputFormat: String,
    val minHardwareOrVram: String,
    val androidRuntimeSupport: String,
    val supportedAbis: String,
    val storageStrategy: String,
    val requiresExternalGpu: Boolean,
    val recommendedForDefault: Boolean,
)

object ImageTo3DModelRegistry {
    val LOCAL_SILHOUETTE_LOFTER = ImageTo3DModelSpec(
        id = "dxr_local_silhouette_lofter_v1",
        displayName = "DXR Silhouette Lofting Engine (Non-Neural)",
        version = "1.0.0",
        officialSource = "Built-in DXR Studios geometry engine using MediaPipe 0.10.35 masks/pose",
        license = "Apache-2.0 (MediaPipe models) + DXR internal",
        commercialUsePolicy = "Permitted for commercial projects",
        supportsSingleView = true,
        supportsMultiView = true,
        inputFormat = "256x256 multiclass mask + 33 pose landmarks + ARGB colors",
        outputFormat = "GLB v2 (positions, normals, UVs, PBR materials, embedded PNG atlas)",
        minHardwareOrVram = "CPU only, ~64 MB peak heap on Android",
        androidRuntimeSupport = "Native on-device Kotlin/JVM (100% local, no downloads)",
        supportedAbis = "arm64-v8a, armeabi-v7a, x86_64",
        storageStrategy = "App-private filesDir/dxr_recon3d/<id>/",
        requiresExternalGpu = false,
        recommendedForDefault = true,
    )

    val TRIPOSR = ImageTo3DModelSpec(
        id = "triposr_v1",
        displayName = "TripoSR (Stability AI & Tripo AI)",
        version = "1.0 (HF weights)",
        officialSource = "https://github.com/VAST-AI-Research/TripoSR",
        license = "MIT License",
        commercialUsePolicy = "Fully permissive commercial use with MIT notice",
        supportsSingleView = true,
        supportsMultiView = false,
        inputFormat = "512x512 RGB foreground-segmented image (float32 NCHW)",
        outputFormat = "GLB / OBJ mesh (vertex colors or baked UV atlas)",
        minHardwareOrVram = "~6 GB GPU VRAM (CUDA/MPS); desktop/server only",
        androidRuntimeSupport = "Not bundled on Android (no official TFLite/NNAPI binary; opt-in external GPU)",
        supportedAbis = "Server x86_64 CUDA/CPU (via HTTPS endpoint)",
        storageStrategy = "Remote server weights; downloaded GLB stored in filesDir/dxr_recon3d/",
        requiresExternalGpu = true,
        recommendedForDefault = false,
    )

    val INSTANTMESH = ImageTo3DModelSpec(
        id = "instantmesh_v1",
        displayName = "InstantMesh (TencentARC)",
        version = "1.0 (Zero123++ + FlexiCubes)",
        officialSource = "https://github.com/TencentARC/InstantMesh",
        license = "Apache-2.0",
        commercialUsePolicy = "Permitted for commercial use under Apache-2.0",
        supportsSingleView = true,
        supportsMultiView = true,
        inputFormat = "1–3 normalized RGB view images (320x320/512x512)",
        outputFormat = "GLB / OBJ mesh with UV texture map",
        minHardwareOrVram = "~8–12 GB GPU VRAM",
        androidRuntimeSupport = "Not feasible on-device (custom CUDA FlexiCubes ops; opt-in external GPU)",
        supportedAbis = "Server x86_64 CUDA (via HTTPS endpoint)",
        storageStrategy = "Remote server weights; downloaded GLB stored in filesDir/dxr_recon3d/",
        requiresExternalGpu = true,
        recommendedForDefault = false,
    )

    val STABLE_FAST_3D = ImageTo3DModelSpec(
        id = "sf3d_v1",
        displayName = "Stable Fast 3D (SF3D)",
        version = "1.0 (Stability AI)",
        officialSource = "https://github.com/Stability-AI/stable-fast-3d",
        license = "Stability AI Community License",
        commercialUsePolicy = "Free commercial use under $1M annual revenue; enterprise license above",
        supportsSingleView = true,
        supportsMultiView = false,
        inputFormat = "512x512 RGBA image with background removed",
        outputFormat = "GLB with UV-unwrapped PBR albedo/roughness/metallic maps",
        minHardwareOrVram = "~6 GB GPU VRAM (CUDA; experimental MPS)",
        androidRuntimeSupport = "Not bundled on Android (opt-in external GPU)",
        supportedAbis = "Server x86_64 CUDA (via HTTPS endpoint)",
        storageStrategy = "Remote server weights; downloaded GLB stored in filesDir/dxr_recon3d/",
        requiresExternalGpu = true,
        recommendedForDefault = false,
    )

    val HUNYUAN3D_2 = ImageTo3DModelSpec(
        id = "hunyuan3d_2_1",
        displayName = "Hunyuan3D 2.1 (Tencent)",
        version = "2.1 (DiT + PBR Paint)",
        officialSource = "https://github.com/Tencent-Hunyuan/Hunyuan3D-2.1",
        license = "Tencent Hunyuan Community License",
        commercialUsePolicy = "Free under 1M MAU; excludes EU, UK, and South Korea",
        supportsSingleView = true,
        supportsMultiView = true,
        inputFormat = "512x512+ RGBA single/multi-view photos",
        outputFormat = "GLB with PBR albedo, roughness, metallic maps",
        minHardwareOrVram = "6–10 GB shape; 16–29 GB full PBR paint",
        androidRuntimeSupport = "Not feasible on-device (not default due to size & regional license exclusions)",
        supportedAbis = "Server x86_64 CUDA",
        storageStrategy = "Remote server weights only",
        requiresExternalGpu = true,
        recommendedForDefault = false,
    )

    val ALL_MODELS: List<ImageTo3DModelSpec> = listOf(
        LOCAL_SILHOUETTE_LOFTER,
        TRIPOSR,
        INSTANTMESH,
        STABLE_FAST_3D,
        HUNYUAN3D_2,
    )

    val EXTERNAL_SELECTABLE_MODELS: List<ImageTo3DModelSpec> = listOf(
        TRIPOSR,
        INSTANTMESH,
        STABLE_FAST_3D,
    )

    fun findById(id: String): ImageTo3DModelSpec = ALL_MODELS.firstOrNull { it.id == id } ?: LOCAL_SILHOUETTE_LOFTER
}

@JsonClass(generateAdapter = true)
data class ReconSourceView(
    val role: ReconViewRole,
    val photoPath: String,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val maskPngPath: String? = null,
    val hasSegmentation: Boolean = false,
    val hasPose: Boolean = false,
    val subjectHeightFraction: Float = 0.85f,
    val alignmentOffsetX: Float = 0f,
    val alignmentOffsetY: Float = 0f,
)

@JsonClass(generateAdapter = true)
data class ReconAppearanceOverrides(
    val skinToneHex: Long = 0xFFD9B08CL,
    val hairColorHex: Long = 0xFF1E1E28L,
    val outfitPrimaryHex: Long = 0xFFFF1E3CL,
    val outfitSecondaryHex: Long = 0xFF262A3CL,
    val accentHex: Long = 0xFF00E5FFL,
    val eyeColorHex: Long = 0xFF2A3B5CL,
    val hairStyle: HairStyle = HairStyle.SHORT_TEXTURED,
    val bodyProportionScale: Float = 1.0f,
    val headProportionScale: Float = 1.0f,
)

@JsonClass(generateAdapter = true)
data class ReconSettings(
    val mode: ReconstructionMode = ReconstructionMode.SINGLE_VIEW,
    val providerType: ReconProviderType = ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY,
    val selectedModelId: String = ImageTo3DModelRegistry.LOCAL_SILHOUETTE_LOFTER.id,
    val stylePreset: ReconStylePreset = ReconStylePreset.DXR_STYLIZED_3D,
    val polygonBudget: PolygonBudget = PolygonBudget.MEDIUM,
    val generateLods: Boolean = true,
    val externalEndpointHttpsUrl: String = "",
    val externalUserConsentGranted: Boolean = false,
    val appearance: ReconAppearanceOverrides = ReconAppearanceOverrides(),
)

@JsonClass(generateAdapter = true)
data class MeshMaterialAssignment(
    val slot: ReconMaterialSlot,
    val name: String,
    val baseColorHex: Long,
    val metallic: Float,
    val roughness: Float,
    val emissiveStrength: Float = 0f,
    val doubleSided: Boolean = false,
    val usesTextureAtlas: Boolean = true,
    val isEstimatedColor: Boolean = false,
    val startIndex: Int,
    val indexCount: Int,
)

@JsonClass(generateAdapter = true)
data class MeshBounds(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float,
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0f)
    val depth: Float get() = (maxZ - minZ).coerceAtLeast(0f)
    val centerY: Float get() = (minY + maxY) * 0.5f
}

/**
 * Pure geometry container holding reconstructed vertex positions, indices, normals, UVs,
 * and material range assignments (never saved directly in Room SQLite).
 */
data class ReconMeshGeometry(
    val positions: FloatArray, // length = vertexCount * 3
    val normals: FloatArray,   // length = vertexCount * 3
    val uvs: FloatArray,       // length = vertexCount * 2
    val indices: IntArray,     // length = triangleCount * 3
    val materials: List<MeshMaterialAssignment>,
    val bounds: MeshBounds,
    val coordinateSystem: String = "RIGHT_HANDED_Y_UP",
    val unitScale: String = "METERS",
    val originConvention: String = "BOTTOM_CENTER",
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3
}

@JsonClass(generateAdapter = true)
data class MeshValidationReport(
    val isValid: Boolean,
    val vertexCount: Int,
    val triangleCount: Int,
    val invalidIndexCount: Int,
    val nonFiniteValueCount: Int,
    val invalidUvCount: Int,
    val degenerateTriangleCount: Int,
    val zeroLengthNormalCount: Int,
    val boundsWithinReasonableLimit: Boolean,
    val issues: List<String>,
)

@JsonClass(generateAdapter = true)
data class GlbValidationReport(
    val isValid: Boolean,
    val byteLength: Long,
    val glbVersion: Int,
    val hasPositionAccessor: Boolean,
    val hasNormalAccessor: Boolean,
    val hasUvAccessor: Boolean,
    val hasIndicesAccessor: Boolean,
    val hasMaterials: Boolean,
    val hasEmbeddedTexture: Boolean,
    val vertexCount: Int,
    val meshCount: Int,
    val issues: List<String>,
)

@JsonClass(generateAdapter = true)
data class ReconLodEntry(
    val level: Int,
    val label: String,
    val glbPath: String,
    val vertexCount: Int,
    val triangleCount: Int,
    val sizeBytes: Long,
)

@JsonClass(generateAdapter = true)
data class ReconExportRecord(
    val exportedAtEpochMs: Long,
    val filePath: String,
    val format: String,
    val sizeBytes: Long,
    val validated: Boolean,
)

@JsonClass(generateAdapter = true)
data class ReconProvenance(
    val providerType: ReconProviderType,
    val modelId: String,
    val modelVersion: String,
    val license: String,
    val isNeuralAiReconstruction: Boolean,
    val processedLocally: Boolean,
    val externalEndpointUsed: String? = null,
    val generatedAtEpochMs: Long = System.currentTimeMillis(),
)

@JsonClass(generateAdapter = true)
data class ReconAssetRecord(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val modifiedAtEpochMs: Long = System.currentTimeMillis(),
    val settings: ReconSettings = ReconSettings(),
    val sourceViews: List<ReconSourceView> = emptyList(),
    val primaryGlbPath: String = "",
    val textureAtlasPath: String? = null,
    val textureWidthPx: Int = 0,
    val textureHeightPx: Int = 0,
    val mipmapLevels: Int = 1,
    val lods: List<ReconLodEntry> = emptyList(),
    val vertexCount: Int = 0,
    val triangleCount: Int = 0,
    val bounds: MeshBounds? = null,
    val coordinateSystem: String = "RIGHT_HANDED_Y_UP",
    val overallConfidence: Float = 0f,
    val geometrySourceLabel: String = "Estimated",
    val unobservedRegions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val provenance: ReconProvenance,
    val meshValidation: MeshValidationReport? = null,
    val glbValidation: GlbValidationReport? = null,
    val exportHistory: List<ReconExportRecord> = emptyList(),
    val linkedDraftId: String? = null,
)

enum class ReconStep(val index: Int, val label: String) {
    SOURCES(0, "Views"),
    STYLE(1, "Style"),
    RUN(2, "Build"),
    PREVIEW(3, "Preview"),
    SAVE(4, "Save"),
}

data class ReconProgress(
    val fraction: Float,
    val stageTitle: String,
    val detail: String,
)

data class ReconUiState(
    val activeStep: ReconStep = ReconStep.SOURCES,
    val activeRecordId: String = UUID.randomUUID().toString(),
    val characterName: String = "Reconstructed Hero",
    val sourceViews: Map<ReconViewRole, ReconSourceView> = emptyMap(),
    val settings: ReconSettings = ReconSettings(),
    val isReconstructing: Boolean = false,
    val progress: ReconProgress? = null,
    val errorMessage: String? = null,
    val activeRecord: ReconAssetRecord? = null,
    val previewEdges: FloatArray? = null, // packed x0,y0,z0,x1,y1,z1 for wireframe overlay
    val selectedCameraAngle: ReconCameraAngle = ReconCameraAngle.THREE_QUARTER,
    val lightingPreset: ReconLightingPreset = ReconLightingPreset.THREE_POINT_STUDIO,
    val showWireframeOverlay: Boolean = false,
    val transparentPreviewBg: Boolean = false,
    val selectedLodLevel: Int = 0,
    val savedRecords: List<ReconAssetRecord> = emptyList(),
    val isSaving: Boolean = false,
    val isExporting: Boolean = false,
    val lastStatusMessage: String? = null,
    val linkedDraftId: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReconUiState) return false
        return activeStep == other.activeStep &&
            activeRecordId == other.activeRecordId &&
            characterName == other.characterName &&
            sourceViews == other.sourceViews &&
            settings == other.settings &&
            isReconstructing == other.isReconstructing &&
            progress == other.progress &&
            errorMessage == other.errorMessage &&
            activeRecord == other.activeRecord &&
            previewEdges.contentEquals(other.previewEdges) &&
            selectedCameraAngle == other.selectedCameraAngle &&
            lightingPreset == other.lightingPreset &&
            showWireframeOverlay == other.showWireframeOverlay &&
            transparentPreviewBg == other.transparentPreviewBg &&
            selectedLodLevel == other.selectedLodLevel &&
            savedRecords == other.savedRecords &&
            isSaving == other.isSaving &&
            isExporting == other.isExporting &&
            lastStatusMessage == other.lastStatusMessage &&
            linkedDraftId == other.linkedDraftId
    }

    override fun hashCode(): Int {
        var r = activeStep.hashCode()
        r = 31 * r + activeRecordId.hashCode()
        r = 31 * r + (activeRecord?.hashCode() ?: 0)
        r = 31 * r + (previewEdges?.contentHashCode() ?: 0)
        r = 31 * r + selectedCameraAngle.hashCode()
        r = 31 * r + showWireframeOverlay.hashCode()
        r = 31 * r + savedRecords.size
        return r
    }
}

/**
 * Pure-JVM multi-view input alignment checker used before reconstruction runs.
 */
object MultiViewInputValidator {
    data class ViewAlignmentReport(
        val ready: Boolean,
        val matchedViewCount: Int,
        val scaleMismatchRatio: Float,
        val confidenceMultiplier: Float,
        val warnings: List<String>,
    )

    fun evaluate(
        mode: ReconstructionMode,
        views: Map<ReconViewRole, ReconSourceView>,
    ): ViewAlignmentReport {
        val front = views[ReconViewRole.FRONT]
        if (front == null || front.photoPath.isBlank()) {
            return ViewAlignmentReport(
                ready = false,
                matchedViewCount = 0,
                scaleMismatchRatio = 0f,
                confidenceMultiplier = 0f,
                warnings = listOf("A front photograph is required for reconstruction."),
            )
        }
        val warnings = mutableListOf<String>()
        val side = views[ReconViewRole.SIDE]
        val rear = views[ReconViewRole.REAR]
        val present = listOfNotNull(front, side, rear)

        if (mode == ReconstructionMode.MULTI_VIEW) {
            if (side == null) {
                warnings.add("Side view missing — depth profile will be estimated elliptically instead of measured.")
            }
            if (rear == null) {
                warnings.add("Rear view missing — back outfit/hair colors will be synthesized from front/side cues.")
            }
        } else {
            warnings.add("Single-view mode: side depth and rear geometry/textures are estimated, not observed.")
        }

        val heights = present.map { it.subjectHeightFraction.coerceIn(0.1f, 1f) }
        val maxH = heights.maxOrNull() ?: 1f
        val minH = heights.minOrNull() ?: 1f
        val mismatch = if (minH > 0f) maxH / minH else 1f
        if (mismatch > 1.35f) {
            warnings.add("Subject scale differs across views (${String.format("%.2f", mismatch)}x). Auto-normalizing height.")
        }

        val confMult = when {
            side != null && rear != null -> 1.0f
            side != null || rear != null -> 0.80f
            else -> 0.58f
        }
        return ViewAlignmentReport(
            ready = true,
            matchedViewCount = present.size,
            scaleMismatchRatio = mismatch,
            confidenceMultiplier = confMult,
            warnings = warnings,
        )
    }
}
