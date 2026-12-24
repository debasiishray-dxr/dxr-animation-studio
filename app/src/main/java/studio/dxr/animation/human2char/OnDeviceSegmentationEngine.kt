package studio.dxr.animation.human2char

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.HumanPhotoInput
import studio.dxr.animation.character.HumanSegmenter
import studio.dxr.animation.character.SegmentedHumanData
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Interface enabling swap-in replacement of future segmentation runtimes
 * without rewriting UI or character generation modules.
 */
interface OnDeviceSegmentationEngine : HumanSegmenter {
    fun checkAvailability(): ModelHealthReport
    suspend fun segmentPhoto(
        photo: PreprocessedPhoto,
        outputDir: File,
        onProgress: ((Float, String) -> Unit)? = null,
    ): Result<SegmentationResult>
    fun release()
}

/**
 * Pure-JVM mask validation, statistics, and soft-edge alpha cutout compositor.
 * Tested deterministically without requiring device GPU/native ML libraries.
 */
object SegmentationMaskProcessor {

    data class MaskValidation(
        val valid: Boolean,
        val error: String? = null,
    )

    fun validateMask(
        width: Int,
        height: Int,
        classMap: ByteArray,
        foregroundConfidence: FloatArray? = null,
    ): MaskValidation {
        if (width <= 0 || height <= 0) {
            return MaskValidation(false, "Invalid mask dimensions (${width}x${height}).")
        }
        val expected = width * height
        if (classMap.size != expected) {
            return MaskValidation(false, "Class mask length (${classMap.size}) does not match ${width}x${height}.")
        }
        if (foregroundConfidence != null && foregroundConfidence.size != expected) {
            return MaskValidation(false, "Confidence map length (${foregroundConfidence.size}) does not match ${width}x${height}.")
        }
        return MaskValidation(true)
    }

    fun computeClassPixelCounts(classMap: ByteArray): Map<SegmentationClass, Int> {
        val counts = IntArray(SegmentationClass.entries.size)
        for (raw in classMap) {
            val id = (raw.toInt() and 0xFF).coerceIn(0, counts.lastIndex)
            counts[id]++
        }
        return SegmentationClass.entries.associateWith { counts[it.classId] }
    }

    fun computeForegroundStats(
        classMap: ByteArray,
        foregroundConfidenceMap: FloatArray,
    ): Pair<Float, Float> {
        if (classMap.isEmpty()) return 0f to 0f
        var fgPixels = 0
        var confSum = 0.0
        for (i in classMap.indices) {
            if ((classMap[i].toInt() and 0xFF) != 0) {
                fgPixels++
                confSum += foregroundConfidenceMap.getOrElse(i) { 0f }.coerceIn(0f, 1f).toDouble()
            }
        }
        val coverage = fgPixels.toFloat() / classMap.size.toFloat()
        val meanConf = if (fgPixels > 0) (confSum / fgPixels.toDouble()).toFloat() else 0f
        return meanConf.coerceIn(0f, 1f) to coverage.coerceIn(0f, 1f)
    }

    /**
     * Produces a transparent ARGB_8888 cutout by bilinearly sampling the model's foreground
     * confidence mask onto the full working image resolution, gently feathering hair/garment edges.
     */
    fun applyForegroundAlphaToPixels(
        srcArgb: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        classMap: ByteArray,
        fgConfMap: FloatArray,
        maskWidth: Int,
        maskHeight: Int,
        softEdgeThresholdLow: Float = 0.28f,
        softEdgeThresholdHigh: Float = 0.68f,
    ): IntArray {
        val out = IntArray(srcArgb.size)
        if (srcWidth <= 0 || srcHeight <= 0 || maskWidth <= 0 || maskHeight <= 0) return out
        val span = (softEdgeThresholdHigh - softEdgeThresholdLow).coerceAtLeast(0.05f)
        for (y in 0 until srcHeight) {
            val my = (((y + 0.5f) / srcHeight.toFloat()) * maskHeight - 0.5f).coerceIn(0f, (maskHeight - 1).toFloat())
            val y0 = my.toInt().coerceIn(0, maskHeight - 1)
            val y1 = (y0 + 1).coerceIn(0, maskHeight - 1)
            val ty = my - y0
            for (x in 0 until srcWidth) {
                val mx = (((x + 0.5f) / srcWidth.toFloat()) * maskWidth - 0.5f).coerceIn(0f, (maskWidth - 1).toFloat())
                val x0 = mx.toInt().coerceIn(0, maskWidth - 1)
                val x1 = (x0 + 1).coerceIn(0, maskWidth - 1)
                val tx = mx - x0

                val c00 = fgConfMap[y0 * maskWidth + x0].coerceIn(0f, 1f)
                val c10 = fgConfMap[y0 * maskWidth + x1].coerceIn(0f, 1f)
                val c01 = fgConfMap[y1 * maskWidth + x0].coerceIn(0f, 1f)
                val c11 = fgConfMap[y1 * maskWidth + x1].coerceIn(0f, 1f)
                val top = c00 + (c10 - c00) * tx
                val bot = c01 + (c11 - c01) * tx
                val conf = top + (bot - top) * ty

                val alphaF = ((conf - softEdgeThresholdLow) / span).coerceIn(0f, 1f)
                // Preserve hair/accessory boundary pixels even slightly below threshold if classId != 0
                val nyIdx = my.roundToInt().coerceIn(0, maskHeight - 1)
                val nxIdx = mx.roundToInt().coerceIn(0, maskWidth - 1)
                val nearestClass = classMap[nyIdx * maskWidth + nxIdx].toInt() and 0xFF
                val boostedAlpha = if (nearestClass == SegmentationClass.HAIR.classId ||
                    nearestClass == SegmentationClass.ACCESSORIES.classId
                ) {
                    maxOf(alphaF, (conf * 1.15f).coerceIn(0f, 1f))
                } else {
                    alphaF
                }
                val alphaByte = (boostedAlpha * 255f).roundToInt().coerceIn(0, 255)
                val rgb = srcArgb[y * srcWidth + x] and 0x00FFFFFF
                out[y * srcWidth + x] = (alphaByte shl 24) or rgb
            }
        }
        return out
    }

    /**
     * Extracts foreground probability = 1 - P(background) when MediaPipe returns multiclass confidence masks,
     * falling back cleanly to binary mask values only if confidence masks are unavailable.
     */
    fun combineMulticlassForegroundConfidence(
        classMap: ByteArray,
        backgroundConfidence: FloatArray?,
    ): FloatArray {
        val out = FloatArray(classMap.size)
        for (i in classMap.indices) {
            out[i] = if (backgroundConfidence != null && i < backgroundConfidence.size) {
                (1f - backgroundConfidence[i].coerceIn(0f, 1f)).coerceIn(0f, 1f)
            } else {
                if ((classMap[i].toInt() and 0xFF) != 0) 1f else 0f
            }
        }
        return out
    }
}

/**
 * Genuine Google MediaPipe Tasks Vision multiclass human segmenter (`selfie_multiclass_256x256.tflite`).
 * Runs 100% locally on-device with zero uploads and honest ModelUnavailable reporting when assets
 * or native MediaPipe libraries cannot run (e.g., on JVM unit tests).
 */
class MediaPipeImageSegmenterEngine(
    private val context: Context,
    private val descriptor: ModelDescriptor = MediaPipeModelRegistry.SELFIE_MULTICLASS_SEGMENTER,
) : OnDeviceSegmentationEngine {

    private var segmenter: ImageSegmenter? = null

    override fun checkAvailability(): ModelHealthReport {
        val assetExists = runCatching {
            context.assets.open(descriptor.assetPath).use { it.read() != -1 }
        }.getOrDefault(false)
        if (!assetExists) {
            return ModelHealthReport(
                descriptor = descriptor,
                status = ModelAvailabilityStatus.MODEL_MISSING,
                detail = "Missing bundled asset: ${descriptor.assetPath}",
            )
        }
        return try {
            Class.forName("com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter")
            ModelHealthReport(
                descriptor = descriptor,
                status = ModelAvailabilityStatus.AVAILABLE,
                detail = "Bundled (${descriptor.precision}, Apache-2.0) — ${MediaPipeModelRegistry.RUNTIME_ARTIFACT}",
            )
        } catch (t: Throwable) {
            ModelHealthReport(
                descriptor = descriptor,
                status = ModelAvailabilityStatus.RUNTIME_UNAVAILABLE,
                detail = t.message ?: t::class.simpleName ?: "MediaPipe runtime unavailable",
            )
        }
    }

    private fun ensureSegmenter(): ImageSegmenter {
        segmenter?.let { return it }
        val health = checkAvailability()
        if (!health.isReady) {
            throw ModelUnavailableException(descriptor.id, health.status, health.detail)
        }
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(descriptor.assetPath)
                .build()
            val options = ImageSegmenter.ImageSegmenterOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setOutputCategoryMask(true)
                .setOutputConfidenceMasks(true)
                .build()
            ImageSegmenter.createFromOptions(context, options).also { segmenter = it }
        } catch (t: Throwable) {
            throw ModelUnavailableException(
                modelId = descriptor.id,
                status = ModelAvailabilityStatus.RUNTIME_UNAVAILABLE,
                message = "Could not initialize MediaPipe ImageSegmenter: ${t.message ?: t::class.simpleName}",
                cause = t,
            )
        }
    }

    override suspend fun segment(input: HumanPhotoInput): Result<SegmentedHumanData> {
        val path = input.uriStrings.firstOrNull()
            ?: return Result.failure(IllegalArgumentException("No input image provided."))
        val file = File(path)
        val pre = PreprocessedPhoto(
            workingFilePath = path,
            widthPx = 0,
            heightPx = 0,
            originalWidthPx = 0,
            originalHeightPx = 0,
            exifOrientation = 1,
            exifTransformLabel = "Normal",
            cropRect = CropRectNormalized.FULL,
            lightingNormalized = false,
        )
        return segmentPhoto(pre, file.parentFile ?: context.cacheDir).map {
            SegmentedHumanData(maskPath = it.maskPngPath, confidence = it.overallForegroundConfidence)
        }
    }

    override suspend fun segmentPhoto(
        photo: PreprocessedPhoto,
        outputDir: File,
        onProgress: ((Float, String) -> Unit)?,
    ): Result<SegmentationResult> = withContext(Dispatchers.Default) {
        runCatching {
            coroutineContext.ensureActive()
            onProgress?.invoke(0.1f, "Loading MediaPipe segmentation model...")
            val activeSegmenter = ensureSegmenter()

            val srcBitmap = BitmapFactory.decodeFile(photo.workingFilePath)
                ?: throw IllegalStateException("Could not decode preprocessed photograph.")
            val argbBitmap = if (srcBitmap.config == Bitmap.Config.ARGB_8888) {
                srcBitmap
            } else {
                srcBitmap.copy(Bitmap.Config.ARGB_8888, false).also { srcBitmap.recycle() }
            }

            var mpImage: MPImage? = null
            try {
                coroutineContext.ensureActive()
                onProgress?.invoke(0.35f, "Running on-device multiclass segmentation...")
                val startMs = System.currentTimeMillis()
                mpImage = BitmapImageBuilder(argbBitmap).build()
                val result = activeSegmenter.segment(mpImage)
                val inferenceMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)

                coroutineContext.ensureActive()
                onProgress?.invoke(0.65f, "Extracting class masks & confidence...")
                val catMask = result.categoryMask().orElse(null)
                    ?: throw IllegalStateException("Segmentation model returned no category mask.")
                val maskW = catMask.width
                val maskH = catMask.height
                val catBuf: ByteBuffer = ByteBufferExtractor.extract(catMask)
                catBuf.rewind()
                val classMap = ByteArray(maskW * maskH)
                catBuf.get(classMap, 0, minOf(catBuf.remaining(), classMap.size))

                val confList = result.confidenceMasks().orElse(emptyList())
                val bgConf = confList.firstOrNull()?.let { bgMask ->
                    val fBuf = ByteBufferExtractor.extract(bgMask).asFloatBuffer()
                    fBuf.rewind()
                    FloatArray(maskW * maskH).also { arr ->
                        fBuf.get(arr, 0, minOf(fBuf.remaining(), arr.size))
                    }
                }
                val fgConfMap = SegmentationMaskProcessor.combineMulticlassForegroundConfidence(classMap, bgConf)
                val validation = SegmentationMaskProcessor.validateMask(maskW, maskH, classMap, fgConfMap)
                if (!validation.valid) {
                    throw IllegalStateException(validation.error ?: "Invalid segmentation mask output.")
                }

                val classCounts = SegmentationMaskProcessor.computeClassPixelCounts(classMap)
                val (meanConf, fgCoverage) = SegmentationMaskProcessor.computeForegroundStats(classMap, fgConfMap)

                val warnings = mutableListOf<String>()
                if (fgCoverage < 0.03f) {
                    warnings.add("Very little human foreground detected. Try a clearer portrait with stronger separation.")
                }
                if (meanConf < 0.55f) {
                    warnings.add("Low segmentation confidence (${(meanConf * 100).toInt()}%). Check lighting and backdrop.")
                }

                coroutineContext.ensureActive()
                onProgress?.invoke(0.85f, "Generating transparent PNG cutout...")
                outputDir.mkdirs()

                // Write compact class mask PNG (grayscale byte stored in R/G/B)
                val maskPixels = IntArray(maskW * maskH) { i ->
                    val cid = classMap[i].toInt() and 0xFF
                    Color.rgb(cid, cid, cid)
                }
                val maskBmp = Bitmap.createBitmap(maskPixels, maskW, maskH, Bitmap.Config.ARGB_8888)
                val maskFile = File(outputDir, "seg_mask.png")
                FileOutputStream(maskFile).use { maskBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                maskBmp.recycle()

                // Composite soft-edge transparent cutout onto full working dimensions
                val srcPx = IntArray(argbBitmap.width * argbBitmap.height)
                argbBitmap.getPixels(srcPx, 0, argbBitmap.width, 0, 0, argbBitmap.width, argbBitmap.height)
                val cutoutPx = SegmentationMaskProcessor.applyForegroundAlphaToPixels(
                    srcArgb = srcPx,
                    srcWidth = argbBitmap.width,
                    srcHeight = argbBitmap.height,
                    classMap = classMap,
                    fgConfMap = fgConfMap,
                    maskWidth = maskW,
                    maskHeight = maskH,
                )
                val cutoutBmp = Bitmap.createBitmap(cutoutPx, argbBitmap.width, argbBitmap.height, Bitmap.Config.ARGB_8888)
                val cutoutFile = File(outputDir, "cutout.png")
                FileOutputStream(cutoutFile).use { cutoutBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                cutoutBmp.recycle()

                onProgress?.invoke(1.0f, "Segmentation complete")
                SegmentationResult(
                    maskWidth = maskW,
                    maskHeight = maskH,
                    classMap = classMap,
                    foregroundConfidenceMap = fgConfMap,
                    overallForegroundConfidence = meanConf,
                    foregroundCoverageRatio = fgCoverage,
                    classPixelCounts = classCounts,
                    cutoutPngPath = cutoutFile.absolutePath,
                    maskPngPath = maskFile.absolutePath,
                    modelId = descriptor.id,
                    inferenceMs = inferenceMs,
                    warnings = warnings,
                )
            } finally {
                runCatching { mpImage?.close() }
                if (!argbBitmap.isRecycled) argbBitmap.recycle()
            }
        }
    }

    override fun release() {
        runCatching { segmenter?.close() }
        segmenter = null
    }
}
