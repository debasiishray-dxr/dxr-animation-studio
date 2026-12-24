package studio.dxr.animation.human2char

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import studio.dxr.animation.character.AppearanceExtractor
import studio.dxr.animation.character.AppearanceProfile
import studio.dxr.animation.character.BodyType
import studio.dxr.animation.character.FacialStructure
import studio.dxr.animation.character.HumanPhotoInput
import studio.dxr.animation.character.SegmentedHumanData
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.hypot
import kotlin.math.roundToInt

interface AppearanceAnalysisEngine : AppearanceExtractor {
    suspend fun analyzeAppearance(
        photo: PreprocessedPhoto,
        segmentation: SegmentationResult,
        pose: PoseEstimationResult?,
    ): Result<ExtractedAppearance>
}

/**
 * Pure-JVM color quantization, trimmed dominant-color sampling, face bounding box,
 * and measurable body-proportion estimator.
 *
 * PRIVACY & FAIRNESS:
 * Does NOT infer or claim identity, ethnicity, gender, age, or sensitive personal traits.
 */
object AppearanceMath {

    fun estimateDominantColor(
        argbPixels: IntArray,
        minLuma: Int = 18,
        maxLuma: Int = 242,
    ): Long? {
        if (argbPixels.isEmpty()) return null
        val filtered = ArrayList<Int>(argbPixels.size)
        for (c in argbPixels) {
            val a = (c ushr 24) and 0xFF
            if (a < 180) continue
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val luma = (77 * r + 150 * g + 29 * b) shr 8
            if (luma in minLuma..maxLuma) filtered.add(c)
        }
        val working = if (filtered.size >= 8) filtered else argbPixels.filter { ((it ushr 24) and 0xFF) >= 180 }
        if (working.isEmpty()) return null

        // Quantize to 5-bit per channel (32x32x32 buckets) to find dominant cluster safely
        val bucketCounts = HashMap<Int, Int>()
        val bucketSumR = HashMap<Int, Long>()
        val bucketSumG = HashMap<Int, Long>()
        val bucketSumB = HashMap<Int, Long>()
        for (c in working) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
            bucketSumR[key] = (bucketSumR[key] ?: 0L) + r
            bucketSumG[key] = (bucketSumG[key] ?: 0L) + g
            bucketSumB[key] = (bucketSumB[key] ?: 0L) + b
        }
        val bestKey = bucketCounts.maxByOrNull { it.value }?.key ?: return null
        val n = bucketCounts[bestKey] ?: return null
        val rr = ((bucketSumR[bestKey] ?: 0L).toFloat() / n).roundToInt().coerceIn(0, 255)
        val gg = ((bucketSumG[bestKey] ?: 0L).toFloat() / n).roundToInt().coerceIn(0, 255)
        val bb = ((bucketSumB[bestKey] ?: 0L).toFloat() / n).roundToInt().coerceIn(0, 255)
        return (0xFF000000L) or (rr.toLong() shl 16) or (gg.toLong() shl 8) or bb.toLong()
    }

    fun extractPalette(
        argbPixels: IntArray,
        maxColors: Int = 3,
    ): List<Long> {
        if (argbPixels.isEmpty()) return emptyList()
        val bucketCounts = HashMap<Int, Int>()
        val bucketSumR = HashMap<Int, Long>()
        val bucketSumG = HashMap<Int, Long>()
        val bucketSumB = HashMap<Int, Long>()
        for (c in argbPixels) {
            val a = (c ushr 24) and 0xFF
            if (a < 180) continue
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
            bucketSumR[key] = (bucketSumR[key] ?: 0L) + r
            bucketSumG[key] = (bucketSumG[key] ?: 0L) + g
            bucketSumB[key] = (bucketSumB[key] ?: 0L) + b
        }
        val sorted = bucketCounts.entries.sortedByDescending { it.value }
        val chosen = mutableListOf<Triple<Int, Int, Int>>()
        val result = mutableListOf<Long>()
        for ((key, count) in sorted) {
            if (result.size >= maxColors) break
            val r = ((bucketSumR[key] ?: 0L).toFloat() / count).roundToInt().coerceIn(0, 255)
            val g = ((bucketSumG[key] ?: 0L).toFloat() / count).roundToInt().coerceIn(0, 255)
            val b = ((bucketSumB[key] ?: 0L).toFloat() / count).roundToInt().coerceIn(0, 255)
            // Enforce minimum perceptual distance so top colors represent distinct garment regions
            val distinct = chosen.all { (pr, pg, pb) ->
                val dist = hypot((r - pr).toDouble(), hypot((g - pg).toDouble(), (b - pb).toDouble()))
                dist >= 38.0
            }
            if (distinct) {
                chosen.add(Triple(r, g, b))
                result.add(0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())
            }
        }
        return result
    }

    fun computeMaskBoundingBox(
        classMap: ByteArray,
        maskWidth: Int,
        maskHeight: Int,
        targetClassId: Int,
        minPixels: Int = SegmentationResult.MIN_REGION_PIXELS,
    ): FaceBoundingBox? {
        if (maskWidth <= 0 || maskHeight <= 0 || classMap.size != maskWidth * maskHeight) return null
        var minX = maskWidth
        var minY = maskHeight
        var maxX = -1
        var maxY = -1
        var count = 0
        for (y in 0 until maskHeight) {
            val row = y * maskWidth
            for (x in 0 until maskWidth) {
                if ((classMap[row + x].toInt() and 0xFF) == targetClassId) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    count++
                }
            }
        }
        if (count < minPixels || maxX < minX || maxY < minY) return null
        return FaceBoundingBox(
            left = (minX.toFloat() / maskWidth.toFloat()).coerceIn(0f, 1f),
            top = (minY.toFloat() / maskHeight.toFloat()).coerceIn(0f, 1f),
            right = ((maxX + 1).toFloat() / maskWidth.toFloat()).coerceIn(0f, 1f),
            bottom = ((maxY + 1).toFloat() / maskHeight.toFloat()).coerceIn(0f, 1f),
        )
    }

    fun estimateProportions(
        pose: PoseEstimationResult?,
        faceBox: FaceBoundingBox?,
    ): BodyProportionMetrics {
        val byIdx = pose?.landmarks?.associateBy { it.index }.orEmpty()
        val ls = byIdx[11]?.takeIf { it.isReliable }
        val rs = byIdx[12]?.takeIf { it.isReliable }
        val lh = byIdx[23]?.takeIf { it.isReliable }
        val rh = byIdx[24]?.takeIf { it.isReliable }
        val lk = byIdx[25]?.takeIf { it.isReliable }
        val rk = byIdx[26]?.takeIf { it.isReliable }
        val la = byIdx[27]?.takeIf { it.isReliable }
        val ra = byIdx[28]?.takeIf { it.isReliable }

        val shoulderWidth = if (ls != null && rs != null) hypot((ls.x - rs.x).toDouble(), (ls.y - rs.y).toDouble()).toFloat() else null
        val hipWidth = if (lh != null && rh != null) hypot((lh.x - rh.x).toDouble(), (lh.y - rh.y).toDouble()).toFloat() else null
        val shoulderToHip = if (shoulderWidth != null && hipWidth != null && hipWidth > 0.02f) {
            (shoulderWidth / hipWidth).coerceIn(0.6f, 2.2f)
        } else null

        val shoulderMidY = if (ls != null && rs != null) (ls.y + rs.y) * 0.5f else null
        val hipMidY = if (lh != null && rh != null) (lh.y + rh.y) * 0.5f else null
        val ankleMidY = when {
            la != null && ra != null -> (la.y + ra.y) * 0.5f
            la != null -> la.y
            ra != null -> ra.y
            else -> null
        }
        val torsoLen = if (shoulderMidY != null && hipMidY != null) (hipMidY - shoulderMidY).takeIf { it > 0.04f } else null
        val legLen = if (hipMidY != null && ankleMidY != null) (ankleMidY - hipMidY).takeIf { it > 0.05f } else null
        val torsoToLeg = if (torsoLen != null && legLen != null) (torsoLen / legLen).coerceIn(0.35f, 1.8f) else null

        val headHeight = faceBox?.height?.takeIf { it > 0.03f }
        val fullBodyHeight = if (faceBox != null && ankleMidY != null) (ankleMidY - faceBox.top).takeIf { it > 0.2f } else null
        val headToBody = if (headHeight != null && fullBodyHeight != null) (headHeight / fullBodyHeight).coerceIn(0.08f, 0.38f) else null

        val bodyType = when {
            shoulderToHip == null -> BodyType.AVERAGE
            shoulderToHip >= 1.48f -> BodyType.BROAD
            shoulderToHip >= 1.28f -> BodyType.ATHLETIC
            shoulderToHip <= 1.05f -> BodyType.SLIM
            else -> BodyType.AVERAGE
        }
        val faceStructure = when {
            faceBox == null || faceBox.height <= 0.01f -> FacialStructure.OVAL
            else -> {
                val ratio = faceBox.width / faceBox.height
                when {
                    ratio >= 0.90f -> FacialStructure.ROUND
                    ratio <= 0.68f -> FacialStructure.ANGULAR
                    else -> FacialStructure.OVAL
                }
            }
        }
        val upperOnly = lk == null && rk == null && la == null && ra == null
        return BodyProportionMetrics(
            shoulderToHipRatio = shoulderToHip,
            torsoToLegRatio = torsoToLeg,
            headToBodyRatio = headToBody,
            estimatedBodyType = bodyType,
            estimatedFacialStructure = faceStructure,
            isUpperBodyOnly = upperOnly,
        )
    }

    fun sampleRegionPixels(
        srcArgb: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        classMap: ByteArray,
        maskWidth: Int,
        maskHeight: Int,
        targetClassId: Int,
        maxSamples: Int = 4000,
    ): IntArray {
        val samples = ArrayList<Int>(minOf(maxSamples, 1024))
        val stride = maxOf(1, (maskWidth * maskHeight) / maxSamples)
        var i = 0
        while (i < classMap.size) {
            if ((classMap[i].toInt() and 0xFF) == targetClassId) {
                val mx = i % maskWidth
                val my = i / maskWidth
                val sx = ((mx.toFloat() / maskWidth.toFloat()) * srcWidth).toInt().coerceIn(0, srcWidth - 1)
                val sy = ((my.toFloat() / maskHeight.toFloat()) * srcHeight).toInt().coerceIn(0, srcHeight - 1)
                samples.add(srcArgb[sy * srcWidth + sx])
            }
            i += stride
        }
        return samples.toIntArray()
    }
}

class MaskBasedAppearanceAnalyzer : AppearanceAnalysisEngine {

    override suspend fun extract(input: HumanPhotoInput, mask: SegmentedHumanData): Result<AppearanceProfile> {
        return Result.failure(UnsupportedOperationException("Use analyzeAppearance(photo, segmentation, pose)."))
    }

    override suspend fun analyzeAppearance(
        photo: PreprocessedPhoto,
        segmentation: SegmentationResult,
        pose: PoseEstimationResult?,
    ): Result<ExtractedAppearance> = withContext(Dispatchers.Default) {
        runCatching {
            coroutineContext.ensureActive()
            val file = File(photo.workingFilePath)
            if (!file.exists()) throw IllegalArgumentException("Working photo missing for appearance analysis.")
            val bmp = BitmapFactory.decodeFile(photo.workingFilePath)
                ?: throw IllegalStateException("Unable to decode photo for color sampling.")
            val srcPx = IntArray(bmp.width * bmp.height)
            bmp.getPixels(srcPx, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val w = bmp.width
            val h = bmp.height
            bmp.recycle()

            val totalMaskPx = (segmentation.maskWidth * segmentation.maskHeight).coerceAtLeast(1).toFloat()
            val faceSkinPx = AppearanceMath.sampleRegionPixels(
                srcPx, w, h, segmentation.classMap, segmentation.maskWidth, segmentation.maskHeight, SegmentationClass.FACE_SKIN.classId,
            )
            val bodySkinPx = AppearanceMath.sampleRegionPixels(
                srcPx, w, h, segmentation.classMap, segmentation.maskWidth, segmentation.maskHeight, SegmentationClass.BODY_SKIN.classId,
            )
            val hairPx = AppearanceMath.sampleRegionPixels(
                srcPx, w, h, segmentation.classMap, segmentation.maskWidth, segmentation.maskHeight, SegmentationClass.HAIR.classId,
            )
            val clothesPx = AppearanceMath.sampleRegionPixels(
                srcPx, w, h, segmentation.classMap, segmentation.maskWidth, segmentation.maskHeight, SegmentationClass.CLOTHES.classId,
            )

            val notes = mutableListOf<String>()
            val (skinHex, skinConf, skinSource) = when {
                faceSkinPx.size >= 20 -> Triple(
                    AppearanceMath.estimateDominantColor(faceSkinPx, minLuma = 20, maxLuma = 240),
                    (faceSkinPx.size / 180f).coerceIn(0.35f, 0.95f),
                    "Face skin mask",
                )
                bodySkinPx.size >= 20 -> Triple(
                    AppearanceMath.estimateDominantColor(bodySkinPx, minLuma = 20, maxLuma = 240),
                    (bodySkinPx.size / 260f).coerceIn(0.25f, 0.78f),
                    "Body skin mask",
                )
                else -> {
                    notes.add("Skin region too small for automatic estimate; manual selection enabled.")
                    Triple(null, 0f, "Unavailable")
                }
            }

            val hairHex = if (segmentation.hasReliableHair && hairPx.size >= 16) {
                AppearanceMath.estimateDominantColor(hairPx, minLuma = 4, maxLuma = 248)
            } else {
                notes.add("Hair region not clearly segmented; manual color override recommended.")
                null
            }
            val hairConf = if (hairHex != null) (hairPx.size / 180f).coerceIn(0.3f, 0.92f) else 0f

            val clothesPalette = if (segmentation.hasReliableClothes && clothesPx.size >= 24) {
                AppearanceMath.extractPalette(clothesPx, maxColors = 3)
            } else {
                notes.add("Clothing region limited; default palette left editable.")
                emptyList()
            }
            val clothesConf = if (clothesPalette.isNotEmpty()) (clothesPx.size / 420f).coerceIn(0.3f, 0.95f) else 0f

            val faceBox = AppearanceMath.computeMaskBoundingBox(
                segmentation.classMap,
                segmentation.maskWidth,
                segmentation.maskHeight,
                SegmentationClass.FACE_SKIN.classId,
                minPixels = SegmentationResult.MIN_REGION_PIXELS / 2,
            )
            val proportions = AppearanceMath.estimateProportions(pose, faceBox)
            if (proportions.isUpperBodyOnly) {
                notes.add("Upper-body framing detected; leg proportions are not measured.")
            }

            val hairRatio = (segmentation.classPixelCounts[SegmentationClass.HAIR] ?: 0).toFloat() / totalMaskPx
            val clothesRatio = (segmentation.classPixelCounts[SegmentationClass.CLOTHES] ?: 0).toFloat() / totalMaskPx

            ExtractedAppearance(
                skinColorHex = skinHex,
                skinConfidence = skinConf,
                skinSampleSource = skinSource,
                hairColorHex = hairHex,
                hairConfidence = hairConf,
                clothingPaletteHex = clothesPalette,
                clothingConfidence = clothesConf,
                faceBox = faceBox,
                proportions = proportions,
                hairRegionRatio = hairRatio,
                clothingRegionRatio = clothesRatio,
                notes = notes,
            )
        }
    }
}
