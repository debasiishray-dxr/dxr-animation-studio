package studio.dxr.animation.recon3d

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * Pure-JVM UV atlas region layout, mipmap calculator, and procedural/style-aware pixel painter.
 *
 * Atlas layout (non-overlapping 3x2 grid inside [0, 1] x [0, 1]):
 *  Row 0 (V 0.0..0.5): [ SKIN (0..0.33) | HAIR (0.33..0.66) | FACE_EYES (0.66..1.0) ]
 *  Row 1 (V 0.5..1.0): [ OUTFIT_PRIMARY (0..0.33) | OUTFIT_SECONDARY (0.33..0.66) | FOOTWEAR_ACCENT (0.66..1.0) ]
 */
object TextureAtlasMath {

    data class UvRect(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {
        fun map(localU: Float, localV: Float): Pair<Float, Float> {
            // Inset by 2% padding to prevent bilinear seam bleeding across atlas cells
            val padU = (u1 - u0) * 0.02f
            val padV = (v1 - v0) * 0.02f
            val mu = (u0 + padU + localU.coerceIn(0f, 1f) * ((u1 - u0) - 2f * padU)).coerceIn(0f, 1f)
            val mv = (v0 + padV + localV.coerceIn(0f, 1f) * ((v1 - v0) - 2f * padV)).coerceIn(0f, 1f)
            return mu to mv
        }
    }

    fun uvRectForSlot(slot: ReconMaterialSlot): UvRect = when (slot) {
        ReconMaterialSlot.SKIN -> UvRect(0f, 0f, 1f / 3f, 0.5f)
        ReconMaterialSlot.HAIR -> UvRect(1f / 3f, 0f, 2f / 3f, 0.5f)
        ReconMaterialSlot.FACE_EYES -> UvRect(2f / 3f, 0f, 1f, 0.5f)
        ReconMaterialSlot.OUTFIT_PRIMARY -> UvRect(0f, 0.5f, 1f / 3f, 1f)
        ReconMaterialSlot.OUTFIT_SECONDARY -> UvRect(1f / 3f, 0.5f, 2f / 3f, 1f)
        ReconMaterialSlot.FOOTWEAR_ACCENT -> UvRect(2f / 3f, 0.5f, 1f, 1f)
    }

    fun computeMipmapLevels(width: Int, height: Int): Int {
        val m = maxOf(width, height).coerceAtLeast(1)
        return (floor(log2(m.toDouble())).toInt() + 1).coerceAtLeast(1)
    }

    /**
     * Builds an RGBA ARGB_8888 pixel array for the character texture atlas without keeping
     * full-resolution source photographs baked onto final geometry.
     * Supports optional toon/cel quantization bands for manga/anime styles.
     */
    fun generateAtlasPixels(
        sizePx: Int,
        appearance: ReconAppearanceOverrides,
        style: ReconStylePreset,
        rearOutfitHex: Long?,
        hasObservedRear: Boolean,
    ): IntArray {
        val safeSize = sizePx.coerceIn(128, 1024)
        val px = IntArray(safeSize * safeSize)
        val toonLevels = style.toonQuantizeLevels

        fun applyToonAndPack(rRaw: Float, gRaw: Float, bRaw: Float): Int {
            var r = rRaw.coerceIn(0f, 255f)
            var g = gRaw.coerceIn(0f, 255f)
            var b = bRaw.coerceIn(0f, 255f)
            if (toonLevels > 1) {
                val step = 255f / (toonLevels - 1).toFloat()
                r = (r / step).roundToInt() * step
                g = (g / step).roundToInt() * step
                b = (b / step).roundToInt() * step
            }
            return (0xFF shl 24) or (r.roundToInt().coerceIn(0, 255) shl 16) or
                (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)
        }

        fun hexRgb(hex: Long): Triple<Float, Float, Float> = Triple(
            ((hex shr 16) and 0xFF).toFloat(),
            ((hex shr 8) and 0xFF).toFloat(),
            (hex and 0xFF).toFloat(),
        )

        val skinRgb = hexRgb(appearance.skinToneHex)
        val hairRgb = hexRgb(appearance.hairColorHex)
        val outfit1Rgb = hexRgb(appearance.outfitPrimaryHex)
        val outfit2Rgb = hexRgb(appearance.outfitSecondaryHex)
        val rearRgb = hexRgb(rearOutfitHex ?: appearance.outfitPrimaryHex)
        val accentRgb = hexRgb(appearance.accentHex)
        val eyeRgb = hexRgb(appearance.eyeColorHex)

        val colW = safeSize / 3f
        val halfH = safeSize * 0.5f

        for (y in 0 until safeSize) {
            val topRow = y < halfH
            val lv = if (topRow) y / halfH else (y - halfH) / halfH
            for (x in 0 until safeSize) {
                val col = (x / colW).toInt().coerceIn(0, 2)
                val lu = ((x - col * colW) / colW).coerceIn(0f, 1f)
                val color = when {
                    topRow && col == 0 -> {
                        // SKIN: subtle warm ambient shading gradient
                        val shade = 0.90f + 0.14f * (1f - kotlin.math.abs(lu - 0.5f) * 1.4f) - lv * 0.08f
                        applyToonAndPack(skinRgb.first * shade, skinRgb.second * shade, skinRgb.third * shade)
                    }
                    topRow && col == 1 -> {
                        // HAIR: soft anisotropic strand bands
                        val strand = 0.86f + 0.18f * kotlin.math.sin(lu * 44.0).toFloat() * 0.5f + 0.08f * (1f - lv)
                        applyToonAndPack(hairRgb.first * strand, hairRgb.second * strand, hairRgb.third * strand)
                    }
                    topRow && col == 2 -> {
                        // FACE_EYES: stylized eyes + brow + soft mouth painted on front UV patch
                        val dxL = lu - 0.34f
                        val dxR = lu - 0.66f
                        val dyEye = lv - 0.44f
                        val dL = hypot(dxL.toDouble(), (dyEye * 1.25f).toDouble()).toFloat()
                        val dR = hypot(dxR.toDouble(), (dyEye * 1.25f).toDouble()).toFloat()
                        val browL = lu in 0.25f..0.42f && lv in 0.30f..0.34f
                        val browR = lu in 0.58f..0.75f && lv in 0.30f..0.34f
                        val mouth = lu in 0.40f..0.60f && lv in 0.66f..0.695f
                        when {
                            dL < 0.048f || dR < 0.048f -> applyToonAndPack(18f, 20f, 28f) // pupil
                            dL < 0.082f || dR < 0.082f -> applyToonAndPack(eyeRgb.first, eyeRgb.second, eyeRgb.third) // iris
                            dL < 0.105f || dR < 0.105f -> applyToonAndPack(242f, 244f, 248f) // sclera
                            browL || browR -> applyToonAndPack(hairRgb.first * 0.8f, hairRgb.second * 0.8f, hairRgb.third * 0.8f)
                            mouth -> applyToonAndPack(skinRgb.first * 0.68f, skinRgb.second * 0.52f, skinRgb.third * 0.52f)
                            else -> applyToonAndPack(skinRgb.first, skinRgb.second, skinRgb.third)
                        }
                    }
                    !topRow && col == 0 -> {
                        // OUTFIT_PRIMARY: front half = observed primary, back half = rear (observed or gently dimmed estimate)
                        val isBackHalf = lu > 0.55f
                        val base = if (isBackHalf) rearRgb else outfit1Rgb
                        val shade = (if (isBackHalf && !hasObservedRear) 0.86f else 1.0f) * (0.92f + 0.12f * (1f - lv))
                        val stripe = if (lv in 0.46f..0.52f) 1.0f else 0f
                        val r = base.first * shade * (1f - stripe * 0.35f) + accentRgb.first * stripe * 0.35f
                        val g = base.second * shade * (1f - stripe * 0.35f) + accentRgb.second * stripe * 0.35f
                        val b = base.third * shade * (1f - stripe * 0.35f) + accentRgb.third * stripe * 0.35f
                        applyToonAndPack(r, g, b)
                    }
                    !topRow && col == 1 -> {
                        // OUTFIT_SECONDARY: fabric weave grain
                        val weave = 0.93f + 0.09f * (((x + y) % 4 == 0).let { if (it) 1f else 0f }) - lv * 0.08f
                        applyToonAndPack(outfit2Rgb.first * weave, outfit2Rgb.second * weave, outfit2Rgb.third * weave)
                    }
                    else -> {
                        // FOOTWEAR_ACCENT: trim stripe + sole darkening
                        val sole = if (lv > 0.72f) 0.55f else 1.0f
                        val trim = if (lv in 0.34f..0.42f) 1f else 0f
                        val r = (outfit2Rgb.first * (1f - trim) + accentRgb.first * trim) * sole
                        val g = (outfit2Rgb.second * (1f - trim) + accentRgb.second * trim) * sole
                        val b = (outfit2Rgb.third * (1f - trim) + accentRgb.third * trim) * sole
                        applyToonAndPack(r, g, b)
                    }
                }
                px[y * safeSize + x] = color
            }
        }
        return px
    }
}

object TextureAtlasWriter {
    fun writeAtlasPng(
        outputFile: File,
        sizePx: Int,
        appearance: ReconAppearanceOverrides,
        style: ReconStylePreset,
        rearOutfitHex: Long?,
        hasObservedRear: Boolean,
    ): Result<ByteArray> = runCatching {
        val pixels = TextureAtlasMath.generateAtlasPixels(
            sizePx = sizePx,
            appearance = appearance,
            style = style,
            rearOutfitHex = rearOutfitHex,
            hasObservedRear = hasObservedRear,
        )
        val bmp = Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val bos = ByteArrayOutputStream()
        try {
            bmp.compress(Bitmap.CompressFormat.PNG, 95, bos)
        } finally {
            bmp.recycle()
        }
        val bytes = bos.toByteArray()
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { it.write(bytes) }
        bytes
    }
}
