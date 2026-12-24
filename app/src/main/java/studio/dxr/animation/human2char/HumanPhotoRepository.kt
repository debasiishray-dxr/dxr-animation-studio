package studio.dxr.animation.human2char

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.HumanPhotoInput
import studio.dxr.animation.character.ImageInputSource
import studio.dxr.animation.core.ImageFormatValidator
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class ImportedHumanPhoto(
    val localFilePath: String,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String,
    val sizeBytes: Long,
)

/**
 * Local-only photo repository for the Human-to-Character pipeline.
 * Copies selected gallery images via zero-permission Android Photo Picker / SAF into
 * app-private storage, validates image magic bytes, avoids logging URIs or filenames,
 * and cleans temporary draft folders on replace or delete.
 */
class HumanPhotoRepository(
    private val context: Context,
) : ImageInputSource {

    private val rootDir: File
        get() = File(context.filesDir, "dxr_human2char").apply { mkdirs() }

    fun getDraftDirectory(draftId: String): File {
        val safeId = draftId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifEmpty { "draft" }
        return File(rootDir, safeId).apply { mkdirs() }
    }

    override suspend fun collectPhotos(uris: List<String>): Result<HumanPhotoInput> = runCatching {
        if (uris.isEmpty()) throw IllegalArgumentException("No photograph selected.")
        // Consent defaults to false — photos remain strictly on-device.
        HumanPhotoInput(uriStrings = uris, userConsentForExternalProcessing = false)
    }

    suspend fun importPhoto(draftId: String, sourceUri: Uri): Result<ImportedHumanPhoto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val draftDir = getDraftDirectory(draftId)
                val stat = StatFs(draftDir.absolutePath)
                if (stat.availableBytes < MIN_FREE_SPACE_BYTES) {
                    throw IOException("Insufficient free storage to import this photo safely.")
                }

                val tempFile = File(draftDir, "source_tmp.bin")
                val header = ByteArray(16)
                var headerRead = 0
                var totalBytes = 0L

                try {
                    context.contentResolver.openInputStream(sourceUri)?.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                if (totalBytes + read > MAX_SOURCE_FILE_BYTES) {
                                    throw IOException("Photo exceeds 32 MB import safety limit.")
                                }
                                if (headerRead < header.size) {
                                    val copyLen = minOf(read, header.size - headerRead)
                                    System.arraycopy(buf, 0, header, headerRead, copyLen)
                                    headerRead += copyLen
                                }
                                output.write(buf, 0, read)
                                totalBytes += read
                            }
                        }
                    } ?: throw SecurityException("Unable to read selected image from gallery.")

                    if (totalBytes <= 0L) throw IOException("Selected photograph file is empty.")

                    val detectedMime = ImageFormatValidator.detectFormatFromHeader(header.copyOf(headerRead))
                        ?: throw IllegalArgumentException("Unsupported image format. Please choose JPEG, PNG, or WebP.")

                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        throw IOException("Photograph appears corrupted or cannot be decoded.")
                    }

                    val ext = ImageFormatValidator.extensionForMime(detectedMime)
                    // Clean any previous source photo in this draft directory
                    draftDir.listFiles { f -> f.name.startsWith("source.") }?.forEach { it.delete() }
                    val target = File(draftDir, "source.$ext")
                    if (!tempFile.renameTo(target)) {
                        tempFile.copyTo(target, overwrite = true)
                        tempFile.delete()
                    }

                    ImportedHumanPhoto(
                        localFilePath = target.absolutePath,
                        widthPx = bounds.outWidth,
                        heightPx = bounds.outHeight,
                        mimeType = detectedMime,
                        sizeBytes = totalBytes,
                    )
                } catch (e: Throwable) {
                    tempFile.delete()
                    throw e
                }
            }
        }

    fun deleteDraftFiles(draftId: String): Boolean {
        val dir = File(rootDir, draftId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64))
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    fun cleanupOrphanTempFiles(keepDraftIds: Set<String>) {
        runCatching {
            val safeKeep = keepDraftIds.map { it.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64) }.toSet()
            rootDir.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    child.listFiles { f -> f.name.endsWith("_tmp.bin") || f.name.startsWith("tmp_") }
                        ?.forEach { it.delete() }
                    // Leave active workspace untouched; only clean stale tmp files inside orphan dirs
                    if (child.name !in safeKeep) {
                        val ageMs = System.currentTimeMillis() - child.lastModified()
                        if (ageMs > STALE_WORKSPACE_AGE_MS) {
                            child.deleteRecursively()
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val MIN_FREE_SPACE_BYTES = 16L * 1024L * 1024L
        private const val MAX_SOURCE_FILE_BYTES = 32L * 1024L * 1024L
        private const val STALE_WORKSPACE_AGE_MS = 24L * 60L * 60L * 1000L
    }
}
