package studio.dxr.animation.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.StatFs
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Pure format/header validator for PNG, JPEG, and WebP images.
 * Testable directly on JVM without Android framework dependencies.
 */
object ImageFormatValidator {
    val supportedExtensions = setOf("png", "jpg", "jpeg", "webp")
    val supportedMimeTypes = setOf("image/png", "image/jpeg", "image/jpg", "image/webp")

    fun detectFormatFromHeader(header: ByteArray): String? {
        if (header.size >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return "image/png"
        }
        if (header.size >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        if (header.size >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    fun isSupportedImage(mimeType: String?, fileName: String): Boolean {
        val normMime = mimeType?.lowercase().orEmpty()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return normMime in supportedMimeTypes || ext in supportedExtensions
    }

    fun extensionForMime(mimeType: String): String = when (mimeType.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }

    fun calculateSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        while (maxOf(width / sample, height / sample) > maxDimension) {
            sample *= 2
        }
        return sample
    }
}

/**
 * Memory-bounded LRU cache for decoded preview bitmaps.
 * Prevents re-decoding image assets on every frame during 2D playback.
 */
object BitmapCache {
    private val maxCacheBytes: Int by lazy {
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        (maxMemoryKb / 6).coerceAtLeast(8 * 1024) // ~16% of heap, at least 8 MB
    }

    private val cache: LruCache<String, Bitmap> by lazy {
        object : LruCache<String, Bitmap>(maxCacheBytes) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    fun get(key: String): Bitmap? = cache.get(key)?.takeIf { !it.isRecycled }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) {
            cache.put(key, bitmap)
        }
    }

    fun remove(key: String) {
        cache.remove(key)
    }

    fun clear() {
        cache.evictAll()
    }
}

data class ImportedImageResult(
    val asset: AssetReference,
    val isDuplicate: Boolean,
)

/**
 * Real SAF image importer supporting PNG, JPEG/JPG, and WebP.
 * Validates format, copies bytes safely to project-managed storage, computes SHA-256 hash
 * to detect duplicates, decodes bounded ARGB_8888 previews preserving alpha transparency,
 * and handles corrupted/oversized/storage-exhausted errors gracefully.
 */
object ImageImportEngine {
    private const val MAX_PREVIEW_DIM = 1600
    private const val MIN_FREE_BYTES = 16L * 1024L * 1024L // 16 MB safety margin

    suspend fun importCharacterImage(
        context: Context,
        projectId: String,
        sourceUri: Uri,
        existingAssets: List<AssetReference>,
    ): Result<ImportedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val info = FileStorageManager.inspectDocument(context, sourceUri)
            val assetsDir = File(FileStorageManager.getProjectFolder(context, projectId), "assets").apply { mkdirs() }

            // Check free space before copying
            val stat = StatFs(assetsDir.absolutePath)
            val requiredBytes = info.sizeBytes.coerceAtLeast(1024L) + MIN_FREE_BYTES
            if (stat.availableBytes < requiredBytes) {
                throw IOException("Insufficient device storage to import this image.")
            }

            // Stream copy to temp file while computing SHA-256 & sniffing magic header
            val tempFile = File(assetsDir, "tmp_${System.currentTimeMillis()}.bin")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            val headerBytes = ByteArray(16)
            var headerRead = 0

            try {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (headerRead < headerBytes.size) {
                                val toCopy = minOf(read, headerBytes.size - headerRead)
                                System.arraycopy(buffer, 0, headerBytes, headerRead, toCopy)
                                headerRead += toCopy
                            }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            totalBytes += read
                        }
                    }
                } ?: throw SecurityException("Permission denied or unable to read selected image.")

                if (totalBytes <= 0L) {
                    throw IOException("Selected file is empty.")
                }

                val detectedMime = ImageFormatValidator.detectFormatFromHeader(headerBytes.copyOf(headerRead))
                    ?: throw IllegalArgumentException("Unsupported image format. Please choose PNG, JPEG, or WebP.")

                val contentHash = digest.digest().joinToString("") { "%02x".format(it) }

                // Check for duplicate asset already imported for this project
                val duplicate = existingAssets.firstOrNull {
                    it.projectId == projectId &&
                        it.contentHash == contentHash &&
                        !it.localFilePath.isNullOrBlank() &&
                        File(it.localFilePath).exists()
                }
                if (duplicate != null) {
                    tempFile.delete()
                    return@runCatching ImportedImageResult(asset = duplicate, isDuplicate = true)
                }

                // Read image bounds safely without allocating full bitmap
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IOException("Image file appears corrupted or unreadable.")
                }

                val ext = ImageFormatValidator.extensionForMime(detectedMime)
                val targetFile = File(assetsDir, "asset_${contentHash.take(16)}.$ext")
                if (targetFile.exists()) {
                    tempFile.delete()
                } else if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                // Decode bounded preview to verify transparency & prime LRU cache
                val preview = decodeBoundedBitmap(targetFile.absolutePath, MAX_PREVIEW_DIM)
                    ?: throw IOException("Could not decode image preview.")
                val hasAlpha = preview.hasAlpha() || detectedMime == "image/png" || detectedMime == "image/webp"
                BitmapCache.put(targetFile.absolutePath, preview)

                val asset = AssetReference(
                    projectId = projectId,
                    displayName = info.displayName,
                    uriString = sourceUri.toString(),
                    mimeType = detectedMime,
                    assetType = AssetType.IMAGE,
                    sizeBytes = totalBytes,
                    localFilePath = targetFile.absolutePath,
                    widthPx = bounds.outWidth,
                    heightPx = bounds.outHeight,
                    hasAlpha = hasAlpha,
                    contentHash = contentHash,
                )
                ImportedImageResult(asset = asset, isDuplicate = false)
            } catch (e: Exception) {
                tempFile.delete()
                throw e
            }
        }
    }

    suspend fun loadPreviewBitmap(localFilePath: String, maxDimension: Int = MAX_PREVIEW_DIM): Bitmap? =
        withContext(Dispatchers.IO) {
            BitmapCache.get(localFilePath)?.let { return@withContext it }
            val file = File(localFilePath)
            if (!file.exists()) return@withContext null
            val decoded = decodeBoundedBitmap(localFilePath, maxDimension)
            if (decoded != null) {
                BitmapCache.put(localFilePath, decoded)
            }
            decoded
        }

    fun deleteAssetFileIfUnreferenced(
        targetAsset: AssetReference,
        allAssets: List<AssetReference>,
    ): Boolean {
        val path = targetAsset.localFilePath ?: return false
        val stillReferenced = allAssets.any { it.id != targetAsset.id && it.localFilePath == path }
        if (stillReferenced) return false
        BitmapCache.remove(path)
        return runCatching { File(path).delete() }.getOrDefault(false)
    }

    private fun decodeBoundedBitmap(filePath: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageFormatValidator.calculateSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888 // Preserve PNG/WebP transparency
        }
        val decoded = BitmapFactory.decodeFile(filePath, options) ?: return null
        val orientation = runCatching {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return applyExif(decoded, orientation)
    }

    private fun applyExif(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }
}
