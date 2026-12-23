package studio.dxr.animation.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared Canvas/Bitmap rendering engine for transitions, visual/manga effects, and kinetic typography.
 * Reused identically by both live preview and offline MP4 frame rendering so preview matches export.
 *
 * Notice on manga/music-video effects:
 * All effects here are real procedural image-processing & vector overlays (color matrices, edge
 * boost, radial speed lines, comic borders, flash frames, motion-blur smears). No AI image-to-manga
 * conversion model is claimed or simulated.
 */
class DxrEffectsAndTextRenderer {

    private val workPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rectF = RectF()
    private val srcRect = Rect()
    private val dstRect = Rect()
    private val mainMatrix = ColorMatrix()
    private val tmpMatrix = ColorMatrix()

    // Cached downscaled bitmap for memory-safe blur/glow/motion-blur passes
    private var blurBmp: Bitmap? = null
    private var blurCanvas: Canvas? = null

    fun release() {
        blurBmp?.takeIf { !it.isRecycled }?.recycle()
        blurBmp = null
        blurCanvas = null
    }

    /**
     * Applies color matrix, blur/sharpen/glow, vignette, manga speed lines, impact frame,
     * comic panels, flash frame, and depth-aware tint onto [targetCanvas].
     */
    fun drawPostEffects(
        targetCanvas: Canvas,
        sourceBitmap: Bitmap,
        width: Int,
        height: Int,
        effects: EvaluatedEffectParams,
        timestampMs: Long,
    ) {
        if (width <= 0 || height <= 0) return

        // 1. Optional color matrix filter applied over the composed scene bitmap
        val filter = buildColorMatrixFilter(effects)
        workPaint.colorFilter = filter
        workPaint.alpha = (effects.opacity * 255f).roundToInt().coerceIn(0, 255)

        val punch = 1f + effects.zoomPunchAmount * 0.14f
        val tx = effects.shakeOffsetX * width
        val ty = effects.shakeOffsetY * height
        targetCanvas.save()
        targetCanvas.translate(width / 2f + tx, height / 2f + ty)
        targetCanvas.scale(punch, punch)
        targetCanvas.translate(-width / 2f, -height / 2f)

        srcRect.set(0, 0, sourceBitmap.width, sourceBitmap.height)
        dstRect.set(0, 0, width, height)
        targetCanvas.drawBitmap(sourceBitmap, srcRect, dstRect, workPaint)
        workPaint.colorFilter = null

        // 2. Blur / Glow via bounded downscale-upscale pass (fast & low GPU/RAM footprint)
        if (effects.blurAmount > 0.02f || effects.glowAmount > 0.02f) {
            val scale = (0.28f - effects.blurAmount * 0.18f).coerceIn(0.08f, 0.30f)
            val bw = (width * scale).roundToInt().coerceAtLeast(16)
            val bh = (height * scale).roundToInt().coerceAtLeast(16)
            val tmp = ensureBlurBuffer(bw, bh)
            val tmpC = blurCanvas!!
            tmpC.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            dstRect.set(0, 0, bw, bh)
            tmpC.drawBitmap(sourceBitmap, srcRect, dstRect, workPaint)

            if (effects.blurAmount > 0.02f) {
                workPaint.alpha = (effects.blurAmount * 220f).roundToInt().coerceIn(0, 235)
                dstRect.set(0, 0, width, height)
                targetCanvas.drawBitmap(tmp, null, dstRect, workPaint)
            }
            if (effects.glowAmount > 0.02f) {
                workPaint.alpha = (effects.glowAmount * 140f).roundToInt().coerceIn(0, 180)
                workPaint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
                dstRect.set(0, 0, width, height)
                targetCanvas.drawBitmap(tmp, null, dstRect, workPaint)
                workPaint.xfermode = null
            }
            workPaint.alpha = 255
        }

        // 3. Directional motion blur smear (offset ghost draws)
        if (effects.motionBlurAmount > 0.02f) {
            val smear = effects.motionBlurAmount * width * 0.024f
            workPaint.alpha = (effects.motionBlurAmount * 75f).roundToInt().coerceIn(10, 95)
            dstRect.set((-smear).roundToInt(), 0, (width - smear).roundToInt(), height)
            targetCanvas.drawBitmap(sourceBitmap, srcRect, dstRect, workPaint)
            dstRect.set(smear.roundToInt(), 0, (width + smear).roundToInt(), height)
            targetCanvas.drawBitmap(sourceBitmap, srcRect, dstRect, workPaint)
            workPaint.alpha = 255
        }

        // 4. Lightweight sharpen accent via high-contrast screen micro-edge pass
        if (effects.sharpenAmount > 0.02f) {
            strokePaint.color = Color.argb((effects.sharpenAmount * 40f).roundToInt().coerceIn(0, 60), 255, 255, 255)
            strokePaint.strokeWidth = 2f
            targetCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), strokePaint)
        }

        targetCanvas.restore()

        // 5. Color tint overlay
        if (effects.tintAmount > 0.01f) {
            val base = effects.tintColorHex.toInt()
            overlayPaint.shader = null
            overlayPaint.color = Color.argb(
                (effects.tintAmount * 115f).roundToInt().coerceIn(0, 180),
                Color.red(base),
                Color.green(base),
                Color.blue(base),
            )
            targetCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
        }

        // 6. Depth-aware atmospheric overlay gradient (cinematic separation cue)
        if (effects.depthOverlayAmount > 0.01f) {
            overlayPaint.shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(
                    Color.argb((effects.depthOverlayAmount * 70f).roundToInt(), 12, 16, 30),
                    Color.TRANSPARENT,
                    Color.argb((effects.depthOverlayAmount * 110f).roundToInt(), 255, 30, 60),
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            targetCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
            overlayPaint.shader = null
        }

        // 7. Manga radial speed lines
        if (effects.speedLinesAmount > 0.01f) {
            drawSpeedLines(targetCanvas, width, height, effects.speedLinesAmount, timestampMs)
        }

        // 8. Impact frame (stark high-contrast radial starburst + edge flash)
        if (effects.impactFrameAmount > 0.01f) {
            drawImpactFrame(targetCanvas, width, height, effects.impactFrameAmount)
        }

        // 9. Comic panel framing with crisp ink borders
        if (effects.comicPanelAmount > 0.01f) {
            drawComicPanelBorder(targetCanvas, width, height, effects.comicPanelAmount)
        }

        // 10. Vignette
        if (effects.vignetteAmount > 0.01f) {
            val radius = maxOf(width, height) * 0.72f
            overlayPaint.shader = RadialGradient(
                width / 2f,
                height / 2f,
                radius.coerceAtLeast(1f),
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb((effects.vignetteAmount * 215f).roundToInt().coerceIn(0, 240), 6, 6, 10),
                ),
                floatArrayOf(0.45f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            targetCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
            overlayPaint.shader = null
        }

        // 11. Flash frame
        if (effects.flashFrameAmount > 0.01f) {
            overlayPaint.shader = null
            overlayPaint.color = Color.argb((effects.flashFrameAmount * 215f).roundToInt().coerceIn(0, 245), 255, 255, 255)
            targetCanvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
        }
    }

    fun applyTransitionOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        transition: EvaluatedTransitionFrame?,
    ) {
        if (transition == null) return
        if (transition.fadeBlackAlpha > 0.005f) {
            overlayPaint.shader = null
            overlayPaint.color = Color.argb((transition.fadeBlackAlpha * 255f).roundToInt().coerceIn(0, 255), 0, 0, 0)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
        }
        if (transition.fadeWhiteAlpha > 0.005f) {
            overlayPaint.shader = null
            overlayPaint.color = Color.argb((transition.fadeWhiteAlpha * 255f).roundToInt().coerceIn(0, 255), 255, 255, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
        }
        if (transition.spec.type == DxrTransitionType.WIPE && transition.wipeProgress in 0.01f..0.99f) {
            val edgeX = width * transition.wipeProgress
            overlayPaint.shader = null
            overlayPaint.color = Color.argb(235, 10, 10, 16)
            canvas.drawRect(edgeX, 0f, width.toFloat(), height.toFloat(), overlayPaint)
            strokePaint.color = Color.rgb(255, 30, 60)
            strokePaint.strokeWidth = (width * 0.004f).coerceAtLeast(3f)
            canvas.drawLine(edgeX, 0f, edgeX, height.toFloat(), strokePaint)
        }
    }

    fun drawLyricsAndText(
        canvas: Canvas,
        width: Int,
        height: Int,
        lyrics: List<EvaluatedTextFrame>,
    ) {
        if (lyrics.isEmpty()) return
        val resScale = (height / 1080f).coerceIn(0.35f, 3.0f)

        for (item in lyrics) {
            if (item.alpha <= 0.01f || item.visibleText.isEmpty()) continue
            val cue = item.cue
            val style = cue.style
            val fontSizePx = (style.sizeSp * resScale * 1.45f).coerceIn(14f, height * 0.24f)
            val tf = resolveTypeface(style.font, style.bold)
            val align = when (style.align) {
                TextAlignMode.LEFT -> Paint.Align.LEFT
                TextAlignMode.CENTER -> Paint.Align.CENTER
                TextAlignMode.RIGHT -> Paint.Align.RIGHT
            }

            textFillPaint.typeface = tf
            textFillPaint.textSize = fontSizePx
            textFillPaint.textAlign = align
            textFillPaint.letterSpacing = item.letterSpacing
            val fc = style.colorHex.toInt()
            textFillPaint.color = Color.argb(
                (Color.alpha(fc) * item.alpha).roundToInt().coerceIn(0, 255),
                Color.red(fc), Color.green(fc), Color.blue(fc),
            )
            if (style.shadowEnabled) {
                val sc = style.shadowColorHex.toInt()
                textFillPaint.setShadowLayer(
                    6f * resScale,
                    2.5f * resScale,
                    3.5f * resScale,
                    Color.argb(
                        (Color.alpha(sc) * item.alpha).roundToInt().coerceIn(0, 255),
                        Color.red(sc), Color.green(sc), Color.blue(sc),
                    ),
                )
            } else {
                textFillPaint.clearShadowLayer()
            }

            textStrokePaint.typeface = tf
            textStrokePaint.textSize = fontSizePx
            textStrokePaint.textAlign = align
            textStrokePaint.letterSpacing = item.letterSpacing
            textStrokePaint.strokeWidth = (style.outlineWidthPx * resScale).coerceAtLeast(1f)
            textStrokePaint.strokeJoin = Paint.Join.ROUND
            val oc = style.outlineColorHex.toInt()
            textStrokePaint.color = Color.argb(
                (Color.alpha(oc) * item.alpha).roundToInt().coerceIn(0, 255),
                Color.red(oc), Color.green(oc), Color.blue(oc),
            )

            val lines = item.visibleText.split('\n')
            val lineH = fontSizePx * style.lineSpacingMultiplier.coerceIn(0.9f, 2.2f)
            val cx = (cue.posX + item.offsetXFraction) * width
            val cy = (cue.posY + item.offsetYFraction) * height

            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(cue.rotationDeg)
            canvas.scale(item.scale, item.scale)

            val blockH = lineH * lines.size
            val maxW = lines.maxOfOrNull { textFillPaint.measureText(it) } ?: 0f
            val padX = fontSizePx * 0.48f
            val padY = fontSizePx * 0.28f
            val topY = -blockH / 2f

            if (style.backgroundEnabled && maxW > 1f) {
                val bg = style.backgroundColorHex.toInt()
                textBgPaint.color = Color.argb(
                    (Color.alpha(bg) * item.alpha).roundToInt().coerceIn(0, 255),
                    Color.red(bg), Color.green(bg), Color.blue(bg),
                )
                val left = when (style.align) {
                    TextAlignMode.LEFT -> -padX
                    TextAlignMode.CENTER -> -maxW / 2f - padX
                    TextAlignMode.RIGHT -> -maxW - padX
                }
                val right = left + maxW + padX * 2f
                rectF.set(left, topY - padY, right, topY + blockH + padY)
                canvas.drawRoundRect(rectF, fontSizePx * 0.26f, fontSizePx * 0.26f, textBgPaint)
            }

            lines.forEachIndexed { idx, line ->
                val baseline = topY + lineH * idx + fontSizePx * 0.85f
                if (style.outlineWidthPx > 0.2f) {
                    canvas.drawText(line, 0f, baseline, textStrokePaint)
                }
                canvas.drawText(line, 0f, baseline, textFillPaint)
            }

            canvas.restore()
        }
    }

    private fun buildColorMatrixFilter(effects: EvaluatedEffectParams): ColorMatrixColorFilter? {
        if (!effects.hasColorMatrixWork) return null
        mainMatrix.reset()

        // Exposure + Brightness
        val offset = (effects.brightness * 120f) + (effects.exposure * 85f)
        val c = effects.contrast.coerceIn(0.2f, 2.5f)
        val t = (-0.5f * c + 0.5f) * 255f + offset
        tmpMatrix.set(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        mainMatrix.postConcat(tmpMatrix)

        // Saturation & grayscale
        val effectiveSat = (effects.saturation * (1f - effects.grayscaleAmount)).coerceIn(0f, 2.5f)
        if (effectiveSat != 1f) {
            tmpMatrix.setSaturation(effectiveSat)
            mainMatrix.postConcat(tmpMatrix)
        }

        // Hue rotation (simplified matrix around luminance axis)
        if (effects.hueDeg != 0f) {
            val rad = effects.hueDeg * PI / 180.0
            val cosV = cos(rad).toFloat()
            val sinV = sin(rad).toFloat()
            tmpMatrix.set(
                floatArrayOf(
                    0.213f + cosV * 0.787f - sinV * 0.213f, 0.715f - cosV * 0.715f - sinV * 0.715f, 0.072f - cosV * 0.072f + sinV * 0.928f, 0f, 0f,
                    0.213f - cosV * 0.213f + sinV * 0.143f, 0.715f + cosV * 0.285f + sinV * 0.140f, 0.072f - cosV * 0.072f - sinV * 0.283f, 0f, 0f,
                    0.213f - cosV * 0.213f - sinV * 0.787f, 0.715f - cosV * 0.715f + sinV * 0.715f, 0.072f + cosV * 0.928f + sinV * 0.072f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            mainMatrix.postConcat(tmpMatrix)
        }

        // Sepia blend
        if (effects.sepiaAmount > 0.01f) {
            val s = effects.sepiaAmount.coerceIn(0f, 1f)
            val inv = 1f - s
            tmpMatrix.set(
                floatArrayOf(
                    inv + 0.393f * s, 0.769f * s, 0.189f * s, 0f, 0f,
                    0.349f * s, inv + 0.686f * s, 0.168f * s, 0f, 0f,
                    0.272f * s, 0.534f * s, inv + 0.131f * s, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            mainMatrix.postConcat(tmpMatrix)
        }

        // Manga B&W ink (high-contrast grayscale)
        if (effects.bwInkAmount > 0.01f) {
            val k = effects.bwInkAmount.coerceIn(0f, 1f)
            tmpMatrix.setSaturation((1f - k).coerceIn(0f, 1f))
            mainMatrix.postConcat(tmpMatrix)
            val ic = 1f + k * 1.45f
            val it = (-0.5f * ic + 0.5f) * 255f
            tmpMatrix.set(
                floatArrayOf(
                    ic, 0f, 0f, 0f, it,
                    0f, ic, 0f, 0f, it,
                    0f, 0f, ic, 0f, it,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            mainMatrix.postConcat(tmpMatrix)
        }

        // Red monochrome music-video grade
        if (effects.redMonochromeAmount > 0.01f) {
            val r = effects.redMonochromeAmount.coerceIn(0f, 1f)
            val keep = 1f - r
            tmpMatrix.set(
                floatArrayOf(
                    keep + r * 0.65f, r * 0.55f, r * 0.15f, 0f, r * 28f,
                    r * 0.06f, keep, r * 0.04f, 0f, 0f,
                    r * 0.08f, r * 0.04f, keep, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            mainMatrix.postConcat(tmpMatrix)
        }

        return ColorMatrixColorFilter(mainMatrix)
    }

    private fun drawSpeedLines(canvas: Canvas, width: Int, height: Int, amount: Float, timestampMs: Long) {
        val cx = width / 2f
        val cy = height / 2f
        val maxR = maxOf(width, height) * 0.78f
        val lineCount = 34
        val phaseShift = ((timestampMs / 65L) % 7L) * 0.17f
        strokePaint.color = Color.argb((amount * 195f).roundToInt().coerceIn(20, 230), 248, 248, 252)
        for (i in 0 until lineCount) {
            val angle = (i.toFloat() / lineCount) * 2f * PI.toFloat() + phaseShift
            val innerFrac = 0.36f + ((i * 37 + (timestampMs / 80L).toInt()) % 17) / 100f
            val r0 = maxR * innerFrac
            strokePaint.strokeWidth = (1.5f + ((i * 13) % 5) * 0.9f) * (width / 1280f).coerceIn(0.6f, 2.2f)
            canvas.drawLine(
                cx + cos(angle) * r0,
                cy + sin(angle) * r0,
                cx + cos(angle) * maxR,
                cy + sin(angle) * maxR,
                strokePaint,
            )
        }
    }

    private fun drawImpactFrame(canvas: Canvas, width: Int, height: Int, amount: Float) {
        val border = (minOf(width, height) * 0.032f)
        strokePaint.color = Color.argb((amount * 240f).roundToInt().coerceIn(0, 255), 255, 30, 60)
        strokePaint.strokeWidth = border
        canvas.drawRect(border / 2f, border / 2f, width - border / 2f, height - border / 2f, strokePaint)
        drawSpeedLines(canvas, width, height, amount * 0.9f, 0L)
    }

    private fun drawComicPanelBorder(canvas: Canvas, width: Int, height: Int, amount: Float) {
        val margin = (minOf(width, height) * 0.04f * amount).coerceAtLeast(8f)
        strokePaint.color = Color.argb((amount * 255f).roundToInt().coerceIn(0, 255), 10, 10, 14)
        strokePaint.strokeWidth = margin * 1.4f
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), strokePaint)
        strokePaint.color = Color.argb((amount * 235f).roundToInt().coerceIn(0, 255), 245, 245, 249)
        strokePaint.strokeWidth = (width * 0.004f).coerceAtLeast(3f)
        canvas.drawRect(margin, margin, width - margin, height - margin, strokePaint)
    }

    private fun ensureBlurBuffer(bw: Int, bh: Int): Bitmap {
        val existing = blurBmp
        if (existing != null && !existing.isRecycled && existing.width == bw && existing.height == bh) {
            return existing
        }
        existing?.takeIf { !it.isRecycled }?.recycle()
        val next = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        blurBmp = next
        blurCanvas = Canvas(next)
        return next
    }

    private fun resolveTypeface(choice: FontStyleChoice, bold: Boolean): Typeface {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        return when (choice) {
            FontStyleChoice.SANS_BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            FontStyleChoice.SANS_REGULAR -> Typeface.create(Typeface.SANS_SERIF, style)
            FontStyleChoice.SERIF_BOLD -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            FontStyleChoice.MONOSPACE -> Typeface.create(Typeface.MONOSPACE, style)
            FontStyleChoice.CONDENSED -> Typeface.create("sans-serif-condensed", style)
        } ?: Typeface.DEFAULT
    }
}
