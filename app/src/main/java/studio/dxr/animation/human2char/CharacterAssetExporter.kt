package studio.dxr.animation.human2char

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.CharacterExporter
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.data.AssetRepository
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class CharacterExportResult(
    val zipFilePath: String,
    val sizeBytes: Long,
    val includedFiles: List<String>,
)

/**
 * Pure-JVM validation & safe filename helpers for exported character asset bundles.
 */
object CharacterExportValidator {

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(48)
        return cleaned.ifEmpty { "dxr_character" }
    }

    fun validateZipPackage(zipFile: File): Boolean {
        if (!zipFile.exists() || zipFile.length() <= 0L) return false
        return runCatching {
            val entries = mutableSetOf<String>()
            ZipInputStream(FileInputStream(zipFile)).use { zin ->
                var e = zin.nextEntry
                while (e != null) {
                    entries.add(e.name)
                    zin.closeEntry()
                    e = zin.nextEntry
                }
            }
            "character_manifest.json" in entries
        }.getOrDefault(false)
    }
}

/**
 * Exports a portable self-contained ZIP package (character manifest JSON, cutout PNG,
 * separated region PNGs, and optional labeled GLB mannequin preview) and registers assets
 * in the DXR Asset Library.
 */
class CharacterAssetExporter(
    private val context: Context? = null,
) : CharacterExporter {

    override suspend fun exportCharacterPackage(spec: CustomCharacterSpec, outputDir: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val outDir = File(outputDir).apply { mkdirs() }
                val draft = CharacterDraft(name = spec.name, spec = spec)
                val outZip = File(outDir, "${CharacterExportValidator.sanitizeFileName(spec.name)}.dxrchar.zip")
                writeDraftZip(draft, outZip).getOrThrow().zipFilePath
            }
        }

    suspend fun exportDraftBundle(
        draft: CharacterDraft,
        destinationDir: File? = null,
    ): Result<CharacterExportResult> = withContext(Dispatchers.IO) {
        val targetDir = destinationDir
            ?: File(context?.filesDir ?: error("Context or destinationDir required"), "dxr_character_exports")
        targetDir.mkdirs()
        val zipFile = File(targetDir, "${CharacterExportValidator.sanitizeFileName(draft.name)}_${draft.id.take(6)}.dxrchar.zip")
        writeDraftZip(draft, zipFile)
    }

    private fun writeDraftZip(draft: CharacterDraft, zipFile: File): Result<CharacterExportResult> = runCatching {
        val included = mutableListOf<String>()
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            // 1. Always write JSON manifest
            val manifest = CharacterDraftSerializer.toJson(draft).toByteArray(Charsets.UTF_8)
            zos.putNextEntry(ZipEntry("character_manifest.json"))
            zos.write(manifest)
            zos.closeEntry()
            included.add("character_manifest.json")

            // 2. Cutout PNG
            draft.cutoutPngPath?.let { path ->
                val f = File(path)
                if (f.exists() && f.length() > 0L) {
                    addFileToZip(zos, f, "cutout.png")
                    included.add("cutout.png")
                }
            }

            // 3. Separated region PNGs
            draft.regions.forEach { reg ->
                val f = File(reg.regionPngPath)
                if (f.exists() && f.length() > 0L) {
                    val entryName = "regions/${reg.part.name.lowercase()}.png"
                    addFileToZip(zos, f, entryName)
                    included.add(entryName)
                }
            }

            // 4. Optional labeled 3D mannequin preview GLB
            draft.glbPreviewPath?.let { path ->
                val f = File(path)
                if (f.exists() && f.length() > 0L) {
                    addFileToZip(zos, f, "mannequin_preview.glb")
                    included.add("mannequin_preview.glb")
                }
            }
        }

        if (!CharacterExportValidator.validateZipPackage(zipFile)) {
            zipFile.delete()
            error("Exported character package failed integrity check.")
        }

        CharacterExportResult(
            zipFilePath = zipFile.absolutePath,
            sizeBytes = zipFile.length(),
            includedFiles = included,
        )
    }

    suspend fun registerAssetsInLibrary(
        draft: CharacterDraft,
        assetRepository: AssetRepository,
    ): Int {
        var count = 0
        draft.cutoutPngPath?.let { path ->
            val file = File(path)
            if (file.exists() && file.length() > 0L) {
                assetRepository.save(
                    AssetReference(
                        displayName = "${draft.name} (Cutout).png",
                        uriString = "file://$path",
                        mimeType = "image/png",
                        assetType = AssetType.IMAGE,
                        sizeBytes = file.length(),
                        localFilePath = path,
                        hasAlpha = true,
                    ),
                )
                count++
            }
        }
        draft.glbPreviewPath?.let { path ->
            val file = File(path)
            if (file.exists() && file.length() > 0L) {
                assetRepository.save(
                    AssetReference(
                        displayName = "${draft.name} (Mannequin Preview).glb",
                        uriString = "file://$path",
                        mimeType = "model/gltf-binary",
                        assetType = AssetType.MODEL_3D,
                        sizeBytes = file.length(),
                        localFilePath = path,
                    ),
                )
                count++
            }
        }
        return count
    }

    private fun addFileToZip(zos: ZipOutputStream, file: File, entryName: String) {
        zos.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { input ->
            input.copyTo(zos)
        }
        zos.closeEntry()
    }
}
