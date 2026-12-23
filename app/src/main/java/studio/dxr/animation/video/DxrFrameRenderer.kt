package studio.dxr.animation.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import studio.dxr.animation.animation.DxrSceneEvaluator
import studio.dxr.animation.animation.InterpolationMath
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.audio.LipSyncMode
import studio.dxr.animation.audio.WaveformData
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.facial.DxrFacialEvaluator
import studio.dxr.animation.facial.EvaluatedFacialFrame
import studio.dxr.animation.facial.UnifiedExpression
import studio.dxr.animation.rendering.DxrCompositor
import kotlin.math.roundToInt

/**
 * Stable backend abstraction for offline & preview frame rendering.
 * Never depends on capturing the editor screen, viewport zoom, or UI layout.
 */
interface CompositionFrameBackend {
    val backendName: String
    fun renderFrameInto(
        targetBitmap: Bitmap,
        project: DxrVideoProject,
        scene: SceneData,
        workspaceMode: WorkspaceMode,
        waveformsByAssetId: Map<String, WaveformData>,
        loadedBitmaps: Map<String, Bitmap>,
        frameIndex: Int,
        timestampMs: Long,
        strict3D: Boolean,
    ): FrameRenderOutcome
    fun release()
}

sealed interface FrameRenderOutcome {
    data class Success(val warnings: List<String> = emptyList()) : FrameRenderOutcome
    data class Error(val message: String, val is3DBackendFailure: Boolean = false) : FrameRenderOutcome
}

/**
 * Optional offscreen 3D frame supplier (e.g., an EGL/ImageReader-backed Filament render target).
 * Implementations MUST return an error when native 3D rendering is unavailable rather than
 * silently emitting blank frames or editor screenshots.
 */
interface Offscreen3DFrameProvider {
    val isAvailable: Boolean
    fun render3DFrame(
        widthPx: Int,
        heightPx: Int,
        scene: SceneData,
        frameIndex: Int,
        timestampMs: Long,
    ): Result<Bitmap>

    fun render3DFrameAtTimestamp(
        widthPx: Int,
        heightPx: Int,
        scene: SceneData,
        frameIndex: Int,
        timestampMs: Long,
        fps: Int,
        facial: EvaluatedFacialFrame?,
        transparentBackground: Boolean,
    ): Result<Bitmap> = render3DFrame(widthPx, heightPx, scene, frameIndex, timestampMs)

    fun release()
}

/**
 * Unified offline & preview frame renderer.
 * Reuses Phase 1–5 interpolation, facial/lip-sync, 2.5D depth compositing (`DxrCompositor`),
 * Phase 7 Filament offscreen 3D rendering, and Phase 6 transitions, effects, and kinetic typography.
 */
class DxrUnifiedFrameRenderer(
    private val offscreen3DProvider: Offscreen3DFrameProvider? = null,
) : CompositionFrameBackend {

    override val backendName: String
        get() = if (offscreen3DProvider?.isAvailable == true) {
            "DXR Unified Canvas + DxrCompositor + Filament Offscreen 3D"
        } else {
            "DXR Unified Canvas + DxrCompositor (3D Offscreen Unavailable)"
        }

    private val compositor25D = DxrCompositor()
    private val fxAndText = DxrEffectsAndTextRenderer()
    private var sceneBuffer: Bitmap? = null
    private var sceneCanvas: Canvas? = null
    private val workPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val vectorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val vectorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rectF = RectF()

    override fun renderFrameInto(
        targetBitmap: Bitmap,
        project: DxrVideoProject,
        scene: SceneData,
        workspaceMode: WorkspaceMode,
        waveformsByAssetId: Map<String, WaveformData>,
        loadedBitmaps: Map<String, Bitmap>,
        frameIndex: Int,
        timestampMs: Long,
        strict3D: Boolean,
    ): FrameRenderOutcome {
        val w = targetBitmap.width.coerceAtLeast(1)
        val h = targetBitmap.height.coerceAtLeast(1)
        val warnings = mutableListOf<String>()

        val evaluatedComp = DxrCompositionEvaluator.evaluateAtMs(
            composition = project.composition,
            timeMs = timestampMs,
            frameIndex = frameIndex,
            fps = project.fps,
        )

        // Evaluate timeline frame from exact timestampMs first so 3D facial morphs stay synced
        val docW = project.widthPx.toFloat().coerceAtLeast(1f)
        val docH = project.heightPx.toFloat().coerceAtLeast(1f)
        val fitScale = minOf(w / docW, h / docH)
        val animFrame = TimelineMath.msToFrame(timestampMs, project.fps)
        val facial = DxrFacialEvaluator.evaluateAtFrame(
            facial = scene.facialTimeline,
            audioScene = scene.audioScene,
            waveformsByAssetId = waveformsByAssetId,
            frame = animFrame,
            fps = project.fps,
            useImportedMorphs = scene.scene3D.selectedObject?.morphTargetNames?.isNotEmpty() == true,
        )
        val layers = evaluateLayersWithFacial(scene, animFrame, facial)

        val track2D = project.composition.tracks.firstOrNull { it.type == CompositionTrackType.SCENE_2D }
        val track25D = project.composition.tracks.firstOrNull { it.type == CompositionTrackType.SCENE_2_5D }
        val track3D = project.composition.tracks.firstOrNull { it.type == CompositionTrackType.SCENE_3D }

        val wants3D = evaluatedComp.hasVisible3DTrack || (workspaceMode == WorkspaceMode.MODE_3D && scene.scene3D.objects.isNotEmpty())
        val shouldRender25D = evaluatedComp.hasVisible25DTrack || workspaceMode == WorkspaceMode.MODE_2_5D
        val shouldRender2D = evaluatedComp.hasVisible2DTrack ||
            (!shouldRender25D && workspaceMode == WorkspaceMode.MODE_2D) ||
            (!wants3D && !shouldRender25D && layers.isNotEmpty())

        val hasLayerBehind3D = (shouldRender2D || shouldRender25D) && layers.isNotEmpty()

        // Render genuine 3D offscreen frame if requested (never substitute blanks or screenshots!)
        var rendered3D: Bitmap? = null
        if (wants3D && scene.scene3D.objects.isNotEmpty()) {
            val provider = offscreen3DProvider
            if (provider != null && provider.isAvailable) {
                val res = provider.render3DFrameAtTimestamp(
                    widthPx = w,
                    heightPx = h,
                    scene = scene,
                    frameIndex = frameIndex,
                    timestampMs = timestampMs,
                    fps = project.fps,
                    facial = facial,
                    transparentBackground = hasLayerBehind3D,
                )
                res.onSuccess { rendered3D = it }
                    .onFailure { err ->
                        if (strict3D) {
                            return FrameRenderOutcome.Error(
                                message = "3D offscreen rendering failed: ${err.message ?: "unknown Filament error"}",
                                is3DBackendFailure = true,
                            )
                        }
                        warnings.add("3D offscreen frame unavailable: ${err.message}")
                    }
            } else {
                val msg = "3D stage requires an active EGL/Filament offscreen surface on a physical Android GPU device; refusing to substitute a blank frame or editor screenshot."
                if (strict3D) {
                    return FrameRenderOutcome.Error(message = msg, is3DBackendFailure = true)
                }
                warnings.add(msg)
            }
        }

        // Reuse offscreen scratch buffer for clean post-FX & transition composition
        val scratch = ensureSceneBuffer(w, h)
        val sCanvas = sceneCanvas!!
        sCanvas.drawColor(project.composition.backgroundColorHex.toInt(), PorterDuff.Mode.SRC)

        // Optional transition slide / zoom transform applied around frame center
        val tr = evaluatedComp.activeTransition
        sCanvas.save()
        if (tr != null) {
            sCanvas.translate(w / 2f + tr.slideOffsetX * w, h / 2f + tr.slideOffsetY * h)
            sCanvas.scale(tr.zoomScale, tr.zoomScale)
            sCanvas.translate(-w / 2f, -h / 2f)
        }

        // Composite active visual tracks in actual composition orderIndex
        val drawSteps = buildList<Pair<Int, () -> Unit>> {
            if (shouldRender2D && layers.isNotEmpty()) {
                val order = track2D?.orderIndex ?: 1
                val alpha = ((track2D?.opacity ?: 1f) * 255f).roundToInt().coerceIn(0, 255)
                if (alpha > 0 && !shouldRender25D) {
                    add(order to {
                        val save = if (alpha < 255) sCanvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), alpha) else sCanvas.save()
                        draw2DLayers(sCanvas, layers, loadedBitmaps, facial, docW, docH, w / 2f, h / 2f, fitScale)
                        sCanvas.restoreToCount(save)
                    })
                }
            }
            if (shouldRender25D && layers.isNotEmpty()) {
                val order = track25D?.orderIndex ?: 2
                val alpha = ((track25D?.opacity ?: 1f) * 255f).roundToInt().coerceIn(0, 255)
                if (alpha > 0) {
                    add(order to {
                        if (!compositor25D.isBackendReady) compositor25D.initialize(w, h)
                        val evaluated25D = DxrSceneEvaluator.evaluateScene(
                            scene = scene.copy(layers = layers),
                            frame = animFrame,
                            docWidth = docW,
                            docHeight = docH,
                        )
                        val save = if (alpha < 255) sCanvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), alpha) else sCanvas.save()
                        compositor25D.renderScene(
                            canvas = sCanvas,
                            evaluated = evaluated25D,
                            loadedBitmaps = loadedBitmaps,
                            docWidth = docW,
                            docHeight = docH,
                            viewportCenterX = w / 2f,
                            viewportCenterY = h / 2f,
                            effectiveScale = fitScale,
                            backgroundColorHex = project.composition.backgroundColorHex,
                            showGrid = false,
                            showDepthPreview = false,
                            selectedLayerId = null,
                            pivotEditMode = false,
                        )
                        drawSchematicFacialOverlays(sCanvas, layers, loadedBitmaps, facial, docW, docH, w / 2f, h / 2f, fitScale)
                        sCanvas.restoreToCount(save)
                    })
                }
            }
            rendered3D?.let { bmp3d ->
                if (!bmp3d.isRecycled) {
                    val order = track3D?.orderIndex ?: 3
                    val alpha = ((track3D?.opacity ?: 1f) * 255f).roundToInt().coerceIn(0, 255)
                    if (alpha > 0) {
                        add(order to {
                            workPaint.alpha = alpha
                            workPaint.colorFilter = null
                            rectF.set(0f, 0f, w.toFloat(), h.toFloat())
                            sCanvas.drawBitmap(bmp3d, null, rectF, workPaint)
                        })
                    }
                }
            }
        }.sortedBy { it.first }

        for ((_, draw) in drawSteps) {
            draw()
        }

        sCanvas.restore()

        // Composite post-effects onto targetBitmap
        val outCanvas = Canvas(targetBitmap)
        outCanvas.drawColor(Color.BLACK, PorterDuff.Mode.SRC)
        fxAndText.drawPostEffects(
            targetCanvas = outCanvas,
            sourceBitmap = scratch,
            width = w,
            height = h,
            effects = evaluatedComp.effects,
            timestampMs = timestampMs,
        )

        // Render lyrics & kinetic typography consistently above effects (crisp readability)
        fxAndText.drawLyricsAndText(outCanvas, w, h, evaluatedComp.activeLyrics)

        // Apply fade-to-black / fade-to-white / wipe transition overlays last
        fxAndText.applyTransitionOverlay(outCanvas, w, h, tr)

        return FrameRenderOutcome.Success(warnings = warnings)
    }

    private fun evaluateLayersWithFacial(
        scene: SceneData,
        frame: Int,
        ef: EvaluatedFacialFrame,
    ): List<SceneLayer> {
        val base = InterpolationMath.evaluateSceneAtFrame(scene, frame)
        val ft = scene.facialTimeline
        val shouldDriveMouth = ft.visemeKeyframes.isNotEmpty() ||
            ft.phonemeSegments.isNotEmpty() ||
            ft.lipSyncMode == LipSyncMode.AMPLITUDE ||
            scene.audioScene.singingModeEnabled
        val shouldDriveExpr = ft.expressionKeyframes.isNotEmpty() ||
            ft.activeExpression != UnifiedExpression.NEUTRAL ||
            (ft.autoBlink.enabled && ef.blinkLeft > 0.72f)
        if (!shouldDriveMouth && !shouldDriveExpr && ef.headRollDeg == 0f && ef.bodyBounceY == 0f) {
            return base
        }
        val targetMouth = ef.toMouthState2D(ft.mapping)
        val targetExpr = ef.toExpressionState2D()
        return base.map { layer ->
            var next = layer
            if (shouldDriveMouth && layer.mouthState != null) {
                next = next.copy(isVisible = layer.mouthState == targetMouth)
            }
            if (shouldDriveExpr && layer.expressionState != null) {
                next = next.copy(isVisible = layer.expressionState == targetExpr)
            }
            if (layer.puppetPart == PuppetPartType.HEAD && ef.headRollDeg != 0f) {
                next = next.copy(rotationDeg = next.rotationDeg + ef.headRollDeg * 0.45f)
            }
            if (layer.puppetPart == PuppetPartType.TORSO && ef.bodyBounceY != 0f) {
                next = next.copy(posY = next.posY + ef.bodyBounceY * 0.35f)
            }
            next
        }
    }

    private fun draw2DLayers(
        canvas: Canvas,
        layers: List<SceneLayer>,
        loadedBitmaps: Map<String, Bitmap>,
        facial: EvaluatedFacialFrame,
        docW: Float,
        docH: Float,
        cx: Float,
        cy: Float,
        scale: Float,
    ) {
        val ordered = layers.sortedBy { it.zOrder }
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        canvas.translate(-docW / 2f, -docH / 2f)

        for (layer in ordered) {
            if (!layer.isVisible || layer.opacity <= 0.005f) continue
            canvas.save()
            canvas.translate(layer.posX, layer.posY)
            canvas.rotate(layer.rotationDeg)
            canvas.scale(layer.scaleX, layer.scaleY)
            canvas.translate(-layer.width * layer.pivotX, -layer.height * layer.pivotY)

            val alpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
            val bmp = layer.assetId?.let { loadedBitmaps[it] }
            rectF.set(0f, 0f, layer.width, layer.height)
            if (bmp != null && !bmp.isRecycled) {
                workPaint.alpha = alpha
                workPaint.colorFilter = null
                canvas.drawBitmap(bmp, null, rectF, workPaint)
            } else {
                drawPuppetPartFallback(canvas, layer, facial, alpha)
            }
            canvas.restore()
        }
        canvas.restore()
    }

    private fun drawSchematicFacialOverlays(
        canvas: Canvas,
        layers: List<SceneLayer>,
        loadedBitmaps: Map<String, Bitmap>,
        facial: EvaluatedFacialFrame,
        docW: Float,
        docH: Float,
        cx: Float,
        cy: Float,
        scale: Float,
    ) {
        // Draw animated schematic mouth/eyes only when layers lack raster image bitmaps
        val hasSchematicFace = layers.any {
            it.isVisible && it.assetId?.let { id -> loadedBitmaps[id] } == null &&
                (it.puppetPart == PuppetPartType.MOUTH || it.puppetPart == PuppetPartType.LEFT_EYE || it.puppetPart == PuppetPartType.RIGHT_EYE)
        }
        if (!hasSchematicFace) return
        draw2DLayers(
            canvas,
            layers.filter {
                it.assetId?.let { id -> loadedBitmaps[id] } == null &&
                    (it.puppetPart == PuppetPartType.MOUTH || it.puppetPart == PuppetPartType.LEFT_EYE || it.puppetPart == PuppetPartType.RIGHT_EYE)
            },
            loadedBitmaps,
            facial,
            docW,
            docH,
            cx,
            cy,
            scale,
        )
    }

    private fun drawPuppetPartFallback(
        canvas: Canvas,
        layer: SceneLayer,
        facial: EvaluatedFacialFrame,
        alpha: Int,
    ) {
        val w = layer.width
        val h = layer.height
        val cx = w / 2f
        val cy = h / 2f
        when (layer.puppetPart) {
            PuppetPartType.MOUTH -> {
                val openH = (h * (0.14f + facial.jawOpen * 0.68f)).coerceAtLeast(4f)
                val mw = w * (0.45f + facial.mouthWidth * 0.4f)
                vectorFill.color = Color.argb(alpha, 120, 22, 42)
                vectorStroke.color = Color.argb(alpha, 255, 110, 130)
                vectorStroke.strokeWidth = 3f
                rectF.set(cx - mw / 2f, cy - openH / 2f, cx + mw / 2f, cy + openH / 2f)
                canvas.drawOval(rectF, vectorFill)
                canvas.drawOval(rectF, vectorStroke)
            }
            PuppetPartType.LEFT_EYE, PuppetPartType.RIGHT_EYE -> {
                val blink = if (layer.puppetPart == PuppetPartType.LEFT_EYE) facial.blinkLeft else facial.blinkRight
                val eyeOpen = (1f - blink).coerceIn(0.08f, 1f)
                val eh = (h * 0.62f * eyeOpen).coerceAtLeast(3f)
                vectorFill.color = Color.argb(alpha, 245, 245, 250)
                rectF.set(w * 0.12f, cy - eh / 2f, w * 0.88f, cy + eh / 2f)
                canvas.drawOval(rectF, vectorFill)
                if (eyeOpen > 0.25f) {
                    vectorFill.color = Color.argb(alpha, 28, 32, 48)
                    val px = cx + facial.eyeLookX * w * 0.16f
                    val py = cy + facial.eyeLookY * h * 0.12f
                    canvas.drawCircle(px, py, (minOf(w, h) * 0.18f), vectorFill)
                }
            }
            else -> {
                val baseColor = when (layer.puppetPart) {
                    PuppetPartType.HEAD -> Color.rgb(224, 17, 157)
                    PuppetPartType.TORSO -> Color.rgb(139, 92, 246)
                    else -> Color.rgb(0, 229, 255)
                }
                vectorFill.color = Color.argb((alpha * 0.22f).roundToInt(), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                vectorStroke.color = Color.argb((alpha * 0.85f).roundToInt(), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                vectorStroke.strokeWidth = 3f
                rectF.set(0f, 0f, w, h)
                canvas.drawRoundRect(rectF, 18f, 18f, vectorFill)
                canvas.drawRoundRect(rectF, 18f, 18f, vectorStroke)
            }
        }
    }

    private fun ensureSceneBuffer(w: Int, h: Int): Bitmap {
        val existing = sceneBuffer
        if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
            return existing
        }
        existing?.takeIf { !it.isRecycled }?.recycle()
        val next = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        sceneBuffer = next
        sceneCanvas = Canvas(next)
        return next
    }

    override fun release() {
        compositor25D.release()
        fxAndText.release()
        sceneBuffer?.takeIf { !it.isRecycled }?.recycle()
        sceneBuffer = null
        sceneCanvas = null
        offscreen3DProvider?.release()
    }
}
