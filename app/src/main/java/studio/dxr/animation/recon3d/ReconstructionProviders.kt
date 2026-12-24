package studio.dxr.animation.recon3d

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import studio.dxr.animation.human2char.AppearanceMath
import studio.dxr.animation.human2char.SegmentationClass
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class ReconExecutionOutput(
    val record: ReconAssetRecord,
    val wireframeEdges: FloatArray,
)

/**
 * Provider abstraction allowing DXR Animation to support:
 * 1. Built-in local on-device silhouette lofting (zero uploads, non-neural geometry).
 * 2. Explicit opt-in external GPU inference services (TripoSR / InstantMesh / SF3D)
 *    ONLY when the user explicitly grants upload consent and configures an HTTPS endpoint.
 */
interface ReconstructionProvider {
    val providerType: ReconProviderType
    suspend fun reconstruct(
        recordId: String,
        characterName: String,
        views: Map<ReconViewRole, ReconSourceView>,
        settings: ReconSettings,
        outputDir: File,
        linkedDraftId: String?,
        onProgress: (ReconProgress) -> Unit,
    ): Result<ReconExecutionOutput>
}

class LocalSilhouetteReconstructionProvider : ReconstructionProvider {
    override val providerType: ReconProviderType = ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY

    override suspend fun reconstruct(
        recordId: String,
        characterName: String,
        views: Map<ReconViewRole, ReconSourceView>,
        settings: ReconSettings,
        outputDir: File,
        linkedDraftId: String?,
        onProgress: (ReconProgress) -> Unit,
    ): Result<ReconExecutionOutput> = withContext(Dispatchers.Default) {
        runCatching {
            coroutineContext.ensureActive()
            val alignment = MultiViewInputValidator.evaluate(settings.mode, views)
            if (!alignment.ready) {
                throw IllegalArgumentException(alignment.warnings.firstOrNull() ?: "Front photograph required.")
            }

            onProgress(ReconProgress(0.10f, "Reading Masks", "Extracting silhouette contours from available views..."))
            val frontView = views[ReconViewRole.FRONT]!!
            val sideView = views[ReconViewRole.SIDE]
            val rearView = views[ReconViewRole.REAR]

            val sliceCount = settings.polygonBudget.verticalSlices
            val frontWidths = extractWidthsFromMaskPng(frontView.maskPngPath, sliceCount)
            val sideDepths = sideView?.let { extractWidthsFromMaskPng(it.maskPngPath, sliceCount) }
            val rearOutfitHex = rearView?.photoPath?.let { sampleCenterColorFromPhoto(it) }

            coroutineContext.ensureActive()
            onProgress(ReconProgress(0.32f, "Lofting 3D Geometry", "Building manifold mesh with ${settings.stylePreset.label} style..."))
            val baseMesh = SilhouetteMeshReconstructor.buildCharacterMesh(
                frontWidths = frontWidths,
                sideDepths = sideDepths,
                settings = settings,
            )

            val meshVal = MeshValidator.validate(baseMesh)
            if (!meshVal.isValid) {
                throw IllegalStateException("Generated mesh failed validation: ${meshVal.issues.joinToString("; ")}")
            }

            coroutineContext.ensureActive()
            onProgress(ReconProgress(0.55f, "Building UV Atlas", "Generating ${settings.polygonBudget.textureSizePx}px texture atlas..."))
            outputDir.mkdirs()
            val atlasSize = settings.polygonBudget.textureSizePx
            val atlasFile = File(outputDir, "texture_atlas.png")
            val atlasBytes = TextureAtlasWriter.writeAtlasPng(
                outputFile = atlasFile,
                sizePx = atlasSize,
                appearance = settings.appearance,
                style = settings.stylePreset,
                rearOutfitHex = rearOutfitHex,
                hasObservedRear = rearView != null,
            ).getOrThrow()

            val modelSpec = ImageTo3DModelRegistry.LOCAL_SILHOUETTE_LOFTER
            val provenance = ReconProvenance(
                providerType = ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY,
                modelId = modelSpec.id,
                modelVersion = modelSpec.version,
                license = modelSpec.license,
                isNeuralAiReconstruction = false,
                processedLocally = true,
            )

            coroutineContext.ensureActive()
            onProgress(ReconProgress(0.75f, "Encoding GLB v2", "Embedding mesh buffers, PBR materials & texture atlas..."))
            val glbFile = File(outputDir, "character_lod0.glb")
            val glbBytes = ReconstructionGlbBuilder.buildGlbBytes(
                name = characterName,
                mesh = baseMesh,
                atlasPngBytes = atlasBytes,
                provenance = provenance,
            )
            glbFile.writeBytes(glbBytes)
            val glbVal = GlbStructureValidator.validate(glbFile.name, glbBytes)
            if (!glbVal.isValid) {
                glbFile.delete()
                throw IllegalStateException("Exported GLB failed spec validation: ${glbVal.issues.joinToString("; ")}")
            }

            val lods = mutableListOf(
                ReconLodEntry(
                    level = 0,
                    label = "LOD0 (Full)",
                    glbPath = glbFile.absolutePath,
                    vertexCount = baseMesh.vertexCount,
                    triangleCount = baseMesh.triangleCount,
                    sizeBytes = glbBytes.size.toLong(),
                ),
            )

            if (settings.generateLods) {
                coroutineContext.ensureActive()
                onProgress(ReconProgress(0.88f, "Generating LODs", "Decimating mobile LOD1 & LOD2 variants..."))
                listOf(1 to 0.045f, 2 to 0.085f).forEach { (level, cell) ->
                    val dec = MeshOperations.decimateForLod(baseMesh, cell)
                    if (dec.triangleCount > 24 && MeshValidator.validate(dec).isValid) {
                        val lodBytes = ReconstructionGlbBuilder.buildGlbBytes(
                            name = "${characterName}_LOD$level",
                            mesh = dec,
                            atlasPngBytes = atlasBytes,
                            provenance = provenance,
                        )
                        val lodFile = File(outputDir, "character_lod$level.glb")
                        lodFile.writeBytes(lodBytes)
                        lods.add(
                            ReconLodEntry(
                                level = level,
                                label = "LOD$level (${dec.triangleCount} tris)",
                                glbPath = lodFile.absolutePath,
                                vertexCount = dec.vertexCount,
                                triangleCount = dec.triangleCount,
                                sizeBytes = lodBytes.size.toLong(),
                            ),
                        )
                    }
                }
            }

            val unobserved = buildList {
                if (sideView == null) add("Side depth profile (estimated elliptically)")
                if (rearView == null) add("Rear clothing & back-of-head geometry (synthesized)")
                add("Fine fabric wrinkles, fingers, and occluded under-surfaces")
            }
            val warnings = buildList {
                addAll(alignment.warnings)
                add("On-device geometric silhouette lofting — NOT neural diffusion AI reconstruction.")
                if (frontWidths == null) {
                    add("No front segmentation mask attached; default anatomical proportions were used.")
                }
            }

            val maskBonus = if (frontWidths != null) 0.16f else 0f
            val baseConf = ((0.42f + maskBonus) * alignment.confidenceMultiplier).coerceIn(0.20f, 0.85f)
            val wireframe = MeshOperations.extractWireframeEdges(baseMesh)

            onProgress(ReconProgress(1.0f, "Complete", "Validated GLB v2 (${baseMesh.triangleCount} tris)"))
            val record = ReconAssetRecord(
                id = recordId,
                name = characterName.trim().ifEmpty { "Reconstructed Hero" },
                settings = settings,
                sourceViews = views.values.toList(),
                primaryGlbPath = glbFile.absolutePath,
                textureAtlasPath = atlasFile.absolutePath,
                textureWidthPx = atlasSize,
                textureHeightPx = atlasSize,
                mipmapLevels = TextureAtlasMath.computeMipmapLevels(atlasSize, atlasSize),
                lods = lods,
                vertexCount = baseMesh.vertexCount,
                triangleCount = baseMesh.triangleCount,
                bounds = baseMesh.bounds,
                overallConfidence = baseConf,
                geometrySourceLabel = when {
                    sideView != null && rearView != null -> "Multi-view silhouette loft (rear & hidden details estimated)"
                    sideView != null -> "Front+side silhouette loft (rear estimated)"
                    else -> "Single-view silhouette loft (sides & rear estimated)"
                },
                unobservedRegions = unobserved,
                warnings = warnings,
                provenance = provenance,
                meshValidation = meshVal,
                glbValidation = glbVal,
                exportHistory = listOf(
                    ReconExportRecord(
                        exportedAtEpochMs = System.currentTimeMillis(),
                        filePath = glbFile.absolutePath,
                        format = "GLB v2",
                        sizeBytes = glbBytes.size.toLong(),
                        validated = true,
                    ),
                ),
                linkedDraftId = linkedDraftId,
            )
            ReconExecutionOutput(record = record, wireframeEdges = wireframe)
        }
    }

    private fun extractWidthsFromMaskPng(maskPath: String?, sliceCount: Int): FloatArray? {
        if (maskPath.isNullOrBlank()) return null
        val file = File(maskPath)
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
            try {
                val w = bmp.width
                val h = bmp.height
                val px = IntArray(w * h)
                bmp.getPixels(px, 0, w, 0, 0, w, h)
                val classMap = ByteArray(w * h) { i -> (px[i] and 0xFF).toByte() }
                SilhouetteMeshReconstructor.extractSilhouetteWidths(classMap, w, h, sliceCount)
            } finally {
                bmp.recycle()
            }
        }.getOrNull()
    }

    private fun sampleCenterColorFromPhoto(photoPath: String): Long? = runCatching {
        val file = File(photoPath)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        try {
            val cx0 = (bmp.width * 0.35f).toInt().coerceIn(0, bmp.width - 1)
            val cy0 = (bmp.height * 0.35f).toInt().coerceIn(0, bmp.height - 1)
            val cw = (bmp.width * 0.30f).toInt().coerceIn(1, bmp.width - cx0)
            val ch = (bmp.height * 0.30f).toInt().coerceIn(1, bmp.height - cy0)
            val px = IntArray(cw * ch)
            bmp.getPixels(px, 0, cw, cx0, cy0, cw, ch)
            AppearanceMath.estimateDominantColor(px)
        } finally {
            bmp.recycle()
        }
    }.getOrNull()
}

/**
 * Explicit opt-in external GPU inference client for licensed open-weights models
 * (TripoSR MIT, InstantMesh Apache-2.0, Stable Fast 3D Community License).
 *
 * SECURITY & PRIVACY:
 * - Strictly refuses to upload anything unless `externalUserConsentGranted == true`.
 * - Strictly requires `https://` endpoint URLs (blocks cleartext HTTP uploads).
 * - Never logs URIs, photo paths, or personal filenames.
 * - Validates returned binary GLB v2 payload via [GlbStructureValidator] before accepting.
 */
class ExternalGpuReconstructionProvider : ReconstructionProvider {
    override val providerType: ReconProviderType = ReconProviderType.EXTERNAL_GPU_SERVICE

    override suspend fun reconstruct(
        recordId: String,
        characterName: String,
        views: Map<ReconViewRole, ReconSourceView>,
        settings: ReconSettings,
        outputDir: File,
        linkedDraftId: String?,
        onProgress: (ReconProgress) -> Unit,
    ): Result<ReconExecutionOutput> = withContext(Dispatchers.IO) {
        runCatching {
            if (!settings.externalUserConsentGranted) {
                throw SecurityException("External upload consent is required before sending photos to a GPU reconstruction server.")
            }
            val endpoint = settings.externalEndpointHttpsUrl.trim()
            if (!endpoint.startsWith("https://")) {
                throw IllegalArgumentException("External GPU inference endpoint must use HTTPS.")
            }
            val front = views[ReconViewRole.FRONT]
                ?: throw IllegalArgumentException("A front photograph is required.")
            val frontFile = File(front.photoPath)
            if (!frontFile.exists() || frontFile.length() <= 0L) {
                throw IllegalArgumentException("Front photograph file is missing or unreadable.")
            }

            val modelSpec = ImageTo3DModelRegistry.findById(settings.selectedModelId)
            val boundary = "DXRBoundary${UUID.randomUUID().toString().replace("-", "")}"
            onProgress(ReconProgress(0.20f, "Uploading Views", "Sending consented view(s) to ${modelSpec.displayName} endpoint..."))

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 120_000
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("X-DXR-Model-Id", modelSpec.id)
                setRequestProperty("X-DXR-Style", settings.stylePreset.name)
            }

            val glbBytes = try {
                coroutineContext.ensureActive()
                DataOutputStream(conn.outputStream).use { out ->
                    views.forEach { (role, view) ->
                        val f = File(view.photoPath)
                        if (f.exists() && f.length() > 0L) {
                            out.writeBytes("--$boundary\r\n")
                            out.writeBytes("Content-Disposition: form-data; name=\"${role.name.lowercase()}\"; filename=\"${role.name.lowercase()}.png\"\r\n")
                            out.writeBytes("Content-Type: application/octet-stream\r\n\r\n")
                            FileInputStream(f).use { it.copyTo(out) }
                            out.writeBytes("\r\n")
                        }
                    }
                    out.writeBytes("--$boundary--\r\n")
                }

                coroutineContext.ensureActive()
                onProgress(ReconProgress(0.65f, "Waiting for GPU", "Running remote ${modelSpec.displayName} inference..."))
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("External GPU server returned HTTP $code.")
                }
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }

            onProgress(ReconProgress(0.88f, "Validating GLB", "Verifying spec conformance of downloaded mesh..."))
            val validation = GlbStructureValidator.validate("remote_reconstruction.glb", glbBytes)
            if (!validation.isValid) {
                throw IllegalStateException("Server response is not a valid GLB v2 asset: ${validation.issues.joinToString("; ")}")
            }

            outputDir.mkdirs()
            val glbFile = File(outputDir, "character_lod0.glb")
            glbFile.writeBytes(glbBytes)

            val provenance = ReconProvenance(
                providerType = ReconProviderType.EXTERNAL_GPU_SERVICE,
                modelId = modelSpec.id,
                modelVersion = modelSpec.version,
                license = modelSpec.license,
                isNeuralAiReconstruction = true,
                processedLocally = false,
                externalEndpointUsed = URL(endpoint).host,
            )

            onProgress(ReconProgress(1.0f, "Complete", "Downloaded validated GLB v2 (${validation.vertexCount} verts)"))
            ReconExecutionOutput(
                record = ReconAssetRecord(
                    id = recordId,
                    name = characterName.trim().ifEmpty { "AI 3D Character" },
                    settings = settings,
                    sourceViews = views.values.toList(),
                    primaryGlbPath = glbFile.absolutePath,
                    lods = listOf(
                        ReconLodEntry(
                            level = 0,
                            label = "LOD0 (Remote)",
                            glbPath = glbFile.absolutePath,
                            vertexCount = validation.vertexCount,
                            triangleCount = validation.vertexCount / 3,
                            sizeBytes = glbBytes.size.toLong(),
                        ),
                    ),
                    vertexCount = validation.vertexCount,
                    triangleCount = validation.vertexCount / 3,
                    overallConfidence = 0.0f, // Unknown until server supplies verified metric
                    geometrySourceLabel = "Remote ${modelSpec.displayName} neural mesh (confidence not reported)",
                    unobservedRegions = listOf("Hidden regions synthesized by remote model"),
                    warnings = listOf("Generated externally via user-consented HTTPS endpoint (${URL(endpoint).host})."),
                    provenance = provenance,
                    glbValidation = validation,
                    exportHistory = listOf(
                        ReconExportRecord(
                            exportedAtEpochMs = System.currentTimeMillis(),
                            filePath = glbFile.absolutePath,
                            format = "GLB v2",
                            sizeBytes = glbBytes.size.toLong(),
                            validated = true,
                        ),
                    ),
                    linkedDraftId = linkedDraftId,
                ),
                wireframeEdges = FloatArray(0),
            )
        }
    }
}
