package studio.dxr.animation.human2char

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.HumanPhotoInput
import studio.dxr.animation.character.ImagePreprocessor
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Pure-JVM helpers for EXIF orientation mapping, resolution-aware sampling, crop clamping,
 * and subtle lighting normalization so preprocessing math is 100% deterministically testable.
 */
object ImagePreprocessingMath {

    data class ExifTransform(
        val rotationDeg: Float,
        val flipHorizontal: Boolean,
        val swapsDimensions: Boolean,
        val label: String,
    )

    data class PixelCropRect(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
    )

    fun exifTransformFor(orientation: Int): ExifTransform = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransform(90f, false, true, "Rotate 90°")
        ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransform(180f, false, false, "Rotate 180°")
        ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransform(270f, false, true, "Rotate 270°")
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(0f, true, false, "Flip H")
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransform(180f, true, false, "Flip V")
        ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransform(90f, true, true, "Transpose")
        ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransform(270f, true, true, "Transverse")
        else -> ExifTransform(0f, false, false, "Normal")
    }

    fun calculateSampleSize(rawWidth: Int, rawHeight: Int, maxDimension: Int): Int {
        if (rawWidth <= 0 || rawHeight <= 0 || maxDimension <= 0) return 1
        var sample = 1
        while (maxOf(rawWidth / sample, rawHeight / sample) > maxDimension) {
            sample *= 2
        }
        return sample
    }

    fun computeCropPixelRect(
        widthPx: Int,
        heightPx: Int,
        normalized: CropRectNormalized,
    ): PixelCropRect {
        val safeW = widthPx.coerceAtLeast(1)
        val safeH = heightPx.coerceAtLeast(1)
        val n = normalized.normalized()
        val l = (n.left * safeW).roundToInt().coerceIn(0, safeW - 1)
        val t = (n.top * safeH).roundToInt().coerceIn(0, safeH - 1)
        val r = (n.right * safeW).roundToInt().coerceIn(l + 1, safeW)
        val b = (n.bottom * safeH).roundToInt().coerceIn(t + 1, safeH)
        return PixelCropRect(left = l, top = t, width = r - l, height = b - t)
    }

    fun computeAspectPresetCrop(
        imageWidth: Int,
        imageHeight: Int,
        preset: CropPreset,
    ): CropRectNormalized {
        if (imageWidth <= 0 || imageHeight <= 0) return CropRectNormalized.FULL
        return when (preset) {
            CropPreset.FULL -> CropRectNormalized.FULL
            CropPreset.UPPER_BODY -> {
                val targetRatio = preset.aspectRatio ?: 0.8f
                val imgRatio = imageWidth.toFloat() / imageHeight.toFloat()
                if (imgRatio > targetRatio) {
                    val cropW = (targetRatio / imgRatio).coerceIn(0.25f, 1f)
                    val l = (1f - cropW) * 0.5f
                    CropRectNormalized(l, 0f, l + cropW, 0.72f).normalized()
                } else {
                    CropRectNormalized(0f, 0f, 1f, 0.72f).normalized()
                }
            }
            CropPreset.PORTRAIT_3_4, CropPreset.SQUARE_1_1 -> {
                val targetRatio = preset.aspectRatio ?: 1f
                val imgRatio = imageWidth.toFloat() / imageHeight.toFloat()
                if (imgRatio > targetRatio) {
                    val cropW = (targetRatio / imgRatio).coerceIn(0.2f, 1f)
                    val l = (1f - cropW) * 0.5f
                    CropRectNormalized(l, 0f, l + cropW, 1f).normalized()
                } else {
                    val cropH = (imgRatio / targetRatio).coerceIn(0.2f, 1f)
                    val t = (1f - cropH) * 0.25f // bias toward head/upper subject
                    CropRectNormalized(0f, t, 1f, t + cropH).normalized()
                }
            }
        }
    }

    /**
     * Gentle luminance contrast stretch (clamped to avoid harsh skin-tone shifts).
     * Operates in-place on ARGB_8888 IntArray for memory efficiency.
     */
    fun normalizeLightingGentle(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return false
        val step = maxOf(1, pixels.size / 4096)
        val hist = IntArray(256)
        var count = 0
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (77 * r + 150 * g + 29 * b) shr 8
            hist[lum.coerceIn(0, 255)]++
            count++
            i += step
        }
        if (count == 0) return false
        val loTarget = (count * 0.02f).toInt()
        val hiTarget = (count * 0.98f).toInt()
        var acc = 0
        var lo = 0
        var hi = 255
        for (bin in 0..255) {
            acc += hist[bin]
            if (acc >= loTarget) {
                lo = bin
                break
            }
        }
        acc = 0
        for (bin in 0..255) {
            acc += hist[bin]
            if (acc >= hiTarget) {
                hi = bin
                break
            }
        }
        val span = hi - lo
        // Only apply gentle exposure lift when the image is genuinely low-contrast
        if (span >= 170 || span <= 16) return false
        val scale = (210f / span.toFloat()).coerceIn(1.0f, 1.38f)
        val shift = lo * 0.55f
        for (idx in pixels.indices) {
            val c = pixels[idx]
            val a = c and 0xFF000000.toInt()
            val r = (((((c shr 16) and 0xFF) - shift) * scale).roundToInt()).coerceIn(0, 255)
            val g = (((((c shr 8) and 0xFF) - shift) * scale).roundToInt()).coerceIn(0, 255)
            val b = ((((c and 0xFF) - shift) * scale).roundToInt()).coerceIn(0, 255)
            pixels[idx] = a or (r shl 16) or (g shl 8) or b
        }
        return true
    }

    fun buildFitScaleSize(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        val largest = maxOf(width, height)
        if (largest <= maxDim || largest <= 0) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val ratio = maxDim.toFloat() / largest.toFloat()
        return (width * ratio).roundToInt().coerceAtLeast(1) to (height * ratio).roundToInt().coerceAtLeast(1)
    }
}

/**
 * Memory-efficient, EXIF-aware preprocessor for Human-to-Character photos.
 * Decodes bounded ARGB_8888 bitmaps, corrects orientation, applies normalized crop,
 * optionally runs gentle lighting balance, and saves a clean working PNG for ML inference.
 */
class ImagePreprocessingEngine(
    private val maxWorkingDimensionPx: Int = DEFAULT_MAX_WORKING_DIM,
) : ImagePreprocessor {

    override suspend fun preprocess(input: HumanPhotoInput): Result<HumanPhotoInput> {
        val firstPath = input.uriStrings.firstOrNull()
            ?: return Result.failure(IllegalArgumentException("No photo provided for preprocessing."))
        val outFile = File(File(firstPath).parentFile ?: return Result.failure(IllegalArgumentException("Invalid path")), "working.png")
        return preprocessPhoto(
            sourceFilePath = firstPath,
            outputFile = outFile,
            cropRect = CropRectNormalized.FULL,
            normalizeLighting = true,
        ).map { pre ->
            input.copy(uriStrings = listOf(pre.workingFilePath))
        }
    }

    suspend fun preprocessPhoto(
        sourceFilePath: String,
        outputFile: File,
        cropRect: CropRectNormalized,
        normalizeLighting: Boolean,
        onProgress: ((Float, String) -> Unit)? = null,
    ): Result<PreprocessedPhoto> = withContext(Dispatchers.Default) {
        runCatching {
            coroutineContext.ensureActive()
            val source = File(sourceFilePath)
            if (!source.exists() || source.length() <= 0L) {
                throw IllegalArgumentException("Source photograph is missing or empty.")
            }

            onProgress?.invoke(0.15f, "Reading image dimensions & EXIF...")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFilePath, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) {
                throw IllegalArgumentException("Photograph could not be decoded.")
            }

            val exifOrientation = runCatching {
                ExifInterface(sourceFilePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val exifTransform = ImagePreprocessingMath.exifTransformFor(exifOrientation)

            coroutineContext.ensureActive()
            onProgress?.invoke(0.35f, "Decoding memory-safe working frame...")
            val sampleSize = ImagePreprocessingMath.calculateSampleSize(rawW, rawH, maxWorkingDimensionPx * 2)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val sampled = BitmapFactory.decodeFile(sourceFilePath, decodeOpts)
                ?: throw IllegalStateException("Out of memory or corrupted photo during decoding.")

            var oriented = applyExifTransform(sampled, exifTransform)
            if (oriented !== sampled) sampled.recycle()

            coroutineContext.ensureActive()
            onProgress?.invoke(0.55f, "Applying crop & resolution normalization...")
            val pxCrop = ImagePreprocessingMath.computeCropPixelRect(oriented.width, oriented.height, cropRect)
            val cropped = Bitmap.createBitmap(oriented, pxCrop.left, pxCrop.top, pxCrop.width, pxCrop.height)
            if (cropped !== oriented) oriented.recycle()
            oriented = cropped

            val (fitW, fitH) = ImagePreprocessingMath.buildFitScaleSize(oriented.width, oriented.height, maxWorkingDimensionPx)
            val working = if (fitW != oriented.width || fitH != oriented.height) {
                Bitmap.createScaledBitmap(oriented, fitW, fitH, true).also {
                    if (it !== oriented) oriented.recycle()
                }
            } else {
                oriented
            }

            val mutableWorking = if (working.isMutable && working.config == Bitmap.Config.ARGB_8888) {
                working
            } else {
                working.copy(Bitmap.Config.ARGB_8888, true).also { working.recycle() }
            }

            var appliedLighting = false
            if (normalizeLighting) {
                coroutineContext.ensureActive()
                onProgress?.invoke(0.75f, "Balancing exposure gently...")
                val px = IntArray(mutableWorking.width * mutableWorking.height)
                mutableWorking.getPixels(px, 0, mutableWorking.width, 0, 0, mutableWorking.width, mutableWorking.height)
                appliedLighting = ImagePreprocessingMath.normalizeLightingGentle(px)
                if (appliedLighting) {
                    mutableWorking.setPixels(px, 0, mutableWorking.width, 0, 0, mutableWorking.width, mutableWorking.height)
                }
            }

            coroutineContext.ensureActive()
            onProgress?.invoke(0.92f, "Writing working image...")
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { out ->
                mutableWorking.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val finalW = mutableWorking.width
            val finalH = mutableWorking.height
            mutableWorking.recycle()

            val origDisplayW = if (exifTransform.swapsDimensions) rawH else rawW
            val origDisplayH = if (exifTransform.swapsDimensions) rawW else rawH

            onProgress?.invoke(1.0f, "Preprocessing complete")
            PreprocessedPhoto(
                workingFilePath = outputFile.absolutePath,
                widthPx = finalW,
                heightPx = finalH,
                originalWidthPx = origDisplayW,
                originalHeightPx = origDisplayH,
                exifOrientation = exifOrientation,
                exifTransformLabel = exifTransform.label,
                cropRect = cropRect.normalized(),
                lightingNormalized = appliedLighting,
            )
        }
    }

    private fun applyExifTransform(bitmap: Bitmap, t: ImagePreprocessingMath.ExifTransform): Bitmap {
        if (t.rotationDeg == 0f && !t.flipHorizontal) return bitmap
        val matrix = Matrix()
        if (t.flipHorizontal) matrix.postScale(-1f, 1f)
        if (t.rotationDeg != 0f) matrix.postRotate(t.rotationDeg)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    companion object {
        const val DEFAULT_MAX_WORKING_DIM = 1024
        @Suppress("unused")
        internal fun luma(argb: Int): Int = (77 * Color.red(argb) + 150 * Color.green(argb) + 29 * Color.blue(argb)) shr 8
    }
}
