package studio.dxr.animation.d3

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.core.FileStorageManager
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class ImportedModel3DResult(
    val asset: AssetReference,
    val sceneObject: Dxr3DSceneObject,
    val parsed: ParsedGlbModel,
    val isDuplicate: Boolean = false,
)

/**
 * Manages real GLB/glTF 2.0 import via Android Storage Access Framework (SAF) into
 * app-private managed project storage off the main thread.
 */
object Model3DImportEngine {

    private const val MAX_MODEL_BYTES = 80L * 1024L * 1024L // 80 MB safety cap for mobile memory

    suspend fun importModelFromSaf(
        context: Context,
        projectId: String,
        sourceUri: Uri,
        existingAssets: List<AssetReference>,
    ): Result<ImportedModel3DResult> = withContext(Dispatchers.IO) {
        runCatching {
            val info = FileStorageManager.inspectDocument(context, sourceUri)
            if (info.sizeBytes > MAX_MODEL_BYTES) {
                error("Model is too large (${info.sizeBytes / (1024 * 1024)} MB). Maximum supported size is 80 MB.")
            }

            val bytes = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_MODEL_BYTES) {
                        error("Model exceeds 80 MB mobile safety limit.")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            } ?: error("Unable to open selected 3D model stream.")

            val parsed = GlbGltfParser.parse(info.displayName, bytes).getOrThrow()
            val hash = sha256(bytes)
            val ext = if (parsed.format == Model3DFormat.GLB) "glb" else "gltf"

            val existing = existingAssets.firstOrNull {
                it.assetType == AssetType.MODEL_3D &&
                    it.contentHash == hash &&
                    it.localFilePath?.let { p -> File(p).exists() } == true
            }

            val asset = if (existing != null) {
                existing
            } else {
                val modelsDir = File(FileStorageManager.getProjectFolder(context, projectId), "models").apply { mkdirs() }
                val destFile = File(modelsDir, "${hash.take(16)}.$ext")
                destFile.writeBytes(bytes)
                AssetReference(
                    projectId = projectId,
                    displayName = info.displayName,
                    uriString = destFile.toURI().toString(),
                    mimeType = if (parsed.format == Model3DFormat.GLB) "model/gltf-binary" else "model/gltf+json",
                    assetType = AssetType.MODEL_3D,
                    sizeBytes = bytes.size.toLong(),
                    localFilePath = destFile.absolutePath,
                    contentHash = hash,
                )
            }

            val obj = buildSceneObjectFromParsed(
                name = info.displayName.substringBeforeLast('.').ifBlank { "3D Character" },
                assetId = asset.id,
                localFilePath = asset.localFilePath,
                parsed = parsed,
                isBuiltInMannequin = false,
            )

            ImportedModel3DResult(
                asset = asset,
                sceneObject = obj,
                parsed = parsed,
                isDuplicate = existing != null,
            )
        }
    }

    /**
     * Generates and caches the real binary GLB v2 DXR articulated mannequin so users can
     * immediately verify real Filament PBR rendering, lighting, shadows, bones, and clips.
     */
    suspend fun ensureStarterMannequin(
        context: Context,
        projectId: String,
    ): Result<ImportedModel3DResult> = withContext(Dispatchers.IO) {
        runCatching {
            val modelsDir = File(FileStorageManager.getProjectFolder(context, projectId), "models").apply { mkdirs() }
            val destFile = File(modelsDir, "dxr_starter_mannequin.glb")
            val bytes = if (destFile.exists() && destFile.length() > 128L) {
                destFile.readBytes()
            } else {
                DxrMannequinGlbBuilder.buildGlbBytes().also { destFile.writeBytes(it) }
            }
            val parsed = GlbGltfParser.parse(destFile.name, bytes).getOrThrow()
            val hash = sha256(bytes)
            val asset = AssetReference(
                id = "dxr_mannequin_${projectId.take(8)}",
                projectId = projectId,
                displayName = "DXR Starter Mannequin.glb",
                uriString = destFile.toURI().toString(),
                mimeType = "model/gltf-binary",
                assetType = AssetType.MODEL_3D,
                sizeBytes = bytes.size.toLong(),
                localFilePath = destFile.absolutePath,
                contentHash = hash,
            )
            val obj = buildSceneObjectFromParsed(
                name = "DXR Mannequin",
                assetId = asset.id,
                localFilePath = asset.localFilePath,
                parsed = parsed,
                isBuiltInMannequin = true,
            )
            ImportedModel3DResult(asset = asset, sceneObject = obj, parsed = parsed, isDuplicate = false)
        }
    }

    suspend fun copyTextureOverrideFromSaf(
        context: Context,
        projectId: String,
        sourceUri: Uri,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val info = FileStorageManager.inspectDocument(context, sourceUri)
            val bytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
                ?: error("Unable to open texture image.")
            if (bytes.size > 20 * 1024 * 1024) error("Texture image exceeds 20 MB limit.")
            val texDir = File(FileStorageManager.getProjectFolder(context, projectId), "textures").apply { mkdirs() }
            val ext = info.displayName.substringAfterLast('.', "png").lowercase().take(4)
            val dest = File(texDir, "${sha256(bytes).take(16)}.$ext")
            dest.writeBytes(bytes)
            dest.absolutePath
        }
    }

    private fun buildSceneObjectFromParsed(
        name: String,
        assetId: String,
        localFilePath: String?,
        parsed: ParsedGlbModel,
        isBuiltInMannequin: Boolean,
    ): Dxr3DSceneObject = Dxr3DSceneObject(
        id = UUID.randomUUID().toString(),
        name = name,
        assetId = assetId,
        localFilePath = localFilePath,
        format = parsed.format,
        isBuiltInMannequin = isBuiltInMannequin,
        nodes = parsed.nodes,
        materialOverrides = parsed.materialOverrides,
        boneNames = parsed.boneNames,
        morphTargetNames = parsed.morphTargetNames,
        importedClipNames = parsed.animationClipNames,
        vertexCount = parsed.vertexCount,
        meshCount = parsed.meshCount,
        hasSkinning = parsed.hasSkinning,
        hasInverseBindMatrices = parsed.hasInverseBindMatrices,
        warnings = parsed.warnings,
        facialState = FacialAnimationState3D(
            useImportedMorphTargets = parsed.morphTargetNames.isNotEmpty(),
        ),
    )

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
