package studio.dxr.animation.rendering

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import studio.dxr.animation.animation.DepthPlaneCategory
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.DxrPerspectiveEngine
import studio.dxr.animation.animation.EvaluatedScene25D
import studio.dxr.animation.animation.ResolvedRenderNode
import studio.dxr.animation.core.WorkspaceMode
import kotlin.math.roundToInt

/**
 * Functional 2.5D depth-aware compositor backed by Android Canvas.
 *
 * Implements [Renderer2_5D] behind a stable interface so future GPU backends
 * (e.g., OpenGL ES / Vulkan / Filament) can plug in while preserving this reliable fallback.
 *
 * Performance characteristics:
 * - Zero per-frame Paint, RectF, Matrix, or Xfermode allocations in hot draw paths.
 * - Reuses externally cached ARGB_8888 bitmaps without decoding during playback.
 * - Deterministic back-to-front sorting from [EvaluatedScene25D].
 */
class DxrCompositor : Renderer2_5D {
    override val mode: WorkspaceMode = WorkspaceMode.MODE_2_5D
    override var isBackendReady: Boolean = false
        private set

    private var viewportWidthPx: Int = 1
    private var viewportHeightPx: Int = 1
    private var submittedPlanes: List<Layer2DNode> = emptyList()
    private var cameraDepthOffset: Float = 0f

    // Reusable drawing resources (avoids allocations per frame)
    private val docToScreenMatrix = Matrix()
    private val nodeMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val reusableRect = RectF()
    private val clipRect = RectF()

    private val stageBgPaint = Paint().apply { style = Paint.Style.FILL }
    private val gridPaint = Paint().apply { style = Paint.Style.STROKE }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(145, 224, 17, 157)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }
    private val planeBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
    }
    private val planeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pivotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val xfermodes = mapOf(
        DxrBlendMode.MULTIPLY to PorterDuffXfermode(PorterDuff.Mode.MULTIPLY),
        DxrBlendMode.SCREEN to PorterDuffXfermode(PorterDuff.Mode.SCREEN),
        DxrBlendMode.ADD to PorterDuffXfermode(PorterDuff.Mode.ADD),
        DxrBlendMode.OVERLAY to PorterDuffXfermode(PorterDuff.Mode.OVERLAY),
    )

    override fun initialize(widthPx: Int, heightPx: Int) {
        viewportWidthPx = widthPx.coerceAtLeast(1)
        viewportHeightPx = heightPx.coerceAtLeast(1)
        isBackendReady = true
    }

    override fun resize(widthPx: Int, heightPx: Int) {
        viewportWidthPx = widthPx.coerceAtLeast(1)
        viewportHeightPx = heightPx.coerceAtLeast(1)
    }

    override fun submitParallaxPlanes(planes: List<Layer2DNode>, cameraDepthOffset: Float) {
        submittedPlanes = planes
        this.cameraDepthOffset = cameraDepthOffset
    }

    override fun renderFrame(frameIndex: Int) {
        // Real rendering is driven directly via renderScene(...) into the host Canvas.
        // Kept for contract parity with offscreen or headless frame schedulers.
    }

    override fun release() {
        submittedPlanes = emptyList()
        bitmapPaint.xfermode = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bitmapPaint.blendMode = BlendMode.SRC_OVER
        }
        isBackendReady = false
    }

    /**
     * Draws a complete evaluated 2.5D scene onto [canvas] with depth sorting, alpha compositing,
     * blend modes, optional depth-plane preview frames, puppet bone lines, and selection gizmos.
     */
    fun renderScene(
        canvas: Canvas,
        evaluated: EvaluatedScene25D,
        loadedBitmaps: Map<String, Bitmap>,
        docWidth: Float,
        docHeight: Float,
        viewportCenterX: Float,
        viewportCenterY: Float,
        effectiveScale: Float,
        backgroundColorHex: Long,
        showGrid: Boolean,
        showDepthPreview: Boolean,
        selectedLayerId: String?,
        pivotEditMode: Boolean,
    ) {
        val safeScale = effectiveScale.coerceAtLeast(0.05f)
        docToScreenMatrix.reset()
        docToScreenMatrix.postTranslate(-docWidth / 2f, -docHeight / 2f)
        docToScreenMatrix.postScale(safeScale, safeScale)
        docToScreenMatrix.postTranslate(viewportCenterX, viewportCenterY)

        canvas.save()
        canvas.concat(docToScreenMatrix)

        // Clip rendering strictly to document frame (expand slightly when depth previewing)
        if (!showDepthPreview) {
            clipRect.set(0f, 0f, docWidth, docHeight)
            canvas.save()
            canvas.clipRect(clipRect)
        }

        // Document stage background
        stageBgPaint.color = backgroundColorHex.toInt()
        canvas.drawRect(0f, 0f, docWidth, docHeight, stageBgPaint)

        // Optional perspective stage grid
        if (showGrid) {
            gridPaint.color = Color.argb(42, 224, 17, 157)
            gridPaint.strokeWidth = (1.3f / safeScale).coerceAtLeast(0.8f)
            val step = (minOf(docWidth, docHeight) / 10f).coerceAtLeast(60f)
            var gx = step
            while (gx < docWidth) {
                canvas.drawLine(gx, 0f, gx, docHeight, gridPaint)
                gx += step
            }
            var gy = step
            while (gy < docHeight) {
                canvas.drawLine(0f, gy, docWidth, gy, gridPaint)
                gy += step
            }
        }

        // Optional stacked depth-plane visual guide frames (shows BG / MG / FG organization live)
        if (showDepthPreview && evaluated.depthEnabled) {
            drawDepthPlaneGuides(canvas, evaluated, docWidth, docHeight, safeScale)
        }

        // Render objects back-to-front in deterministic depth order
        val nodeById = evaluated.renderNodes.associateBy { it.layer.id }
        for (node in evaluated.renderNodes) {
            if (!node.isVisible || node.effectiveOpacity <= 0.005f) continue
            drawRenderNode(canvas, node, loadedBitmaps, safeScale, selectedLayerId)
        }

        // Puppet bone connections in projected 2.5D coordinates
        bonePaint.strokeWidth = (2.2f / safeScale).coerceAtLeast(1.2f)
        for (node in evaluated.renderNodes) {
            if (!node.isVisible) continue
            val pid = node.layer.parentId ?: continue
            val parent = nodeById[pid] ?: continue
            if (!parent.isVisible) continue
            canvas.drawLine(
                parent.projectedPivotX,
                parent.projectedPivotY,
                node.projectedPivotX,
                node.projectedPivotY,
                bonePaint,
            )
        }

        // Selection box, corner handles, and pivot crosshair in projected 2.5D space
        val selectedNode = selectedLayerId?.let { nodeById[it] }
        if (selectedNode != null && selectedNode.isVisible) {
            drawSelectionGizmo(canvas, selectedNode, safeScale, pivotEditMode)
        }

        if (!showDepthPreview) {
            canvas.restore()
        }

        // Stage outline
        borderPaint.color = Color.argb(190, 224, 17, 157)
        borderPaint.strokeWidth = (2.5f / safeScale).coerceAtLeast(1.5f)
        canvas.drawRect(0f, 0f, docWidth, docHeight, borderPaint)

        canvas.restore()
    }

    private fun drawDepthPlaneGuides(
        canvas: Canvas,
        evaluated: EvaluatedScene25D,
        docWidth: Float,
        docHeight: Float,
        safeScale: Float,
    ) {
        val cx = docWidth / 2f
        val cy = docHeight / 2f
        val cam = evaluated.camera

        for (plane in evaluated.planes) {
            if (!plane.isVisible) continue
            val pScale = DxrPerspectiveEngine.perspectiveScale(plane.baseDepthZ, cam)
            val dx = (plane.baseDepthZ / cam.focalDistance) * (-cam.posX) * cam.parallaxStrength * plane.parallaxMultiplier
            val dy = (plane.baseDepthZ / cam.focalDistance) * (-cam.posY) * cam.parallaxStrength * plane.parallaxMultiplier
            val halfW = (docWidth * 0.48f) * pScale * cam.zoom
            val halfH = (docHeight * 0.48f) * pScale * cam.zoom
            val left = cx + dx - halfW
            val top = cy + dy - halfH
            val right = cx + dx + halfW
            val bottom = cy + dy + halfH

            val planeColor = when (plane.category) {
                DepthPlaneCategory.BACKGROUND -> Color.rgb(0, 229, 255)
                DepthPlaneCategory.MIDGROUND -> Color.rgb(139, 92, 246)
                DepthPlaneCategory.FOREGROUND -> Color.rgb(255, 30, 60)
                DepthPlaneCategory.CUSTOM -> Color.rgb(251, 191, 36)
            }

            fillPaint.color = Color.argb(16, Color.red(planeColor), Color.green(planeColor), Color.blue(planeColor))
            strokePaint.color = Color.argb(150, Color.red(planeColor), Color.green(planeColor), Color.blue(planeColor))
            strokePaint.strokeWidth = (2.0f / safeScale).coerceAtLeast(1.2f)
            reusableRect.set(left, top, right, bottom)
            canvas.drawRect(reusableRect, fillPaint)
            canvas.drawRect(reusableRect, strokePaint)

            val labelSize = (20f / safeScale).coerceIn(14f, 34f)
            planeBadgePaint.textSize = labelSize
            val label = "${plane.name.uppercase()}  Z:${plane.baseDepthZ.roundToInt()}  ${(plane.parallaxMultiplier * 100).roundToInt()}%"
            val textW = planeBadgePaint.measureText(label)
            planeBgPaint.color = Color.argb(190, 12, 12, 18)
            reusableRect.set(left + 6f, top + 6f, left + textW + 22f, top + labelSize + 16f)
            canvas.drawRoundRect(reusableRect, 6f, 6f, planeBgPaint)
            planeBadgePaint.color = planeColor
            canvas.drawText(label, left + 14f, top + labelSize + 8f, planeBadgePaint)
        }
    }

    private fun drawRenderNode(
        canvas: Canvas,
        node: ResolvedRenderNode,
        loadedBitmaps: Map<String, Bitmap>,
        safeScale: Float,
        selectedLayerId: String?,
    ) {
        val m = node.projectedMatrix
        matrixValues[0] = m.m0
        matrixValues[1] = m.m1
        matrixValues[2] = m.m2
        matrixValues[3] = m.m3
        matrixValues[4] = m.m4
        matrixValues[5] = m.m5
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        nodeMatrix.setValues(matrixValues)

        canvas.save()
        canvas.concat(nodeMatrix)

        val layer = node.layer
        val alpha = (node.effectiveOpacity * 255f).roundToInt().coerceIn(0, 255)
        reusableRect.set(0f, 0f, layer.width, layer.height)

        val bmp = layer.assetId?.let { loadedBitmaps[it] }
        if (bmp != null && !bmp.isRecycled) {
            applyBlendMode(layer.blendMode)
            bitmapPaint.alpha = alpha
            canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
            clearBlendMode()
        } else {
            val baseColor = when {
                layer.id == selectedLayerId -> Color.rgb(0, 229, 255)
                node.plane?.category == DepthPlaneCategory.BACKGROUND -> Color.rgb(0, 180, 216)
                node.plane?.category == DepthPlaneCategory.FOREGROUND -> Color.rgb(255, 30, 60)
                layer.puppetPart != null -> Color.rgb(224, 17, 157)
                else -> Color.rgb(139, 92, 246)
            }
            fillPaint.color = Color.argb((alpha * 0.2f).roundToInt(), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            strokePaint.color = Color.argb((alpha * 0.8f).roundToInt(), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            strokePaint.strokeWidth = (2.2f / safeScale).coerceAtLeast(1.2f)
            canvas.drawRoundRect(reusableRect, 14f, 14f, fillPaint)
            canvas.drawRoundRect(reusableRect, 14f, 14f, strokePaint)

            labelPaint.color = Color.argb((alpha * 0.92f).roundToInt(), 245, 245, 249)
            labelPaint.textSize = (layer.height * 0.20f).coerceIn(14f, 26f)
            canvas.drawText(
                layer.name.take(12),
                layer.width / 2f,
                layer.height / 2f + labelPaint.textSize / 3f,
                labelPaint,
            )
            // Small depth readout tag for quick visual scanning
            labelPaint.textSize = (layer.height * 0.12f).coerceIn(11f, 18f)
            labelPaint.color = Color.argb((alpha * 0.8f).roundToInt(), 0, 229, 255)
            canvas.drawText(
                "Z:${node.effectiveZ.roundToInt()}",
                layer.width / 2f,
                layer.height * 0.82f,
                labelPaint,
            )
        }

        canvas.restore()
    }

    private fun drawSelectionGizmo(
        canvas: Canvas,
        node: ResolvedRenderNode,
        safeScale: Float,
        pivotEditMode: Boolean,
    ) {
        val wm = node.projectedMatrix
        val w = node.layer.width
        val h = node.layer.height
        val c0 = wm.mapPoint(0f, 0f)
        val c1 = wm.mapPoint(w, 0f)
        val c2 = wm.mapPoint(w, h)
        val c3 = wm.mapPoint(0f, h)

        selPaint.color = if (node.layer.isLocked) Color.rgb(251, 191, 36) else Color.rgb(0, 229, 255)
        selPaint.strokeWidth = (3f / safeScale).coerceAtLeast(1.8f)

        canvas.drawLine(c0.first, c0.second, c1.first, c1.second, selPaint)
        canvas.drawLine(c1.first, c1.second, c2.first, c2.second, selPaint)
        canvas.drawLine(c2.first, c2.second, c3.first, c3.second, selPaint)
        canvas.drawLine(c3.first, c3.second, c0.first, c0.second, selPaint)

        val hr = (8f / safeScale).coerceAtLeast(5f)
        fillPaint.color = Color.rgb(245, 245, 249)
        drawHandle(canvas, c0.first, c0.second, hr)
        drawHandle(canvas, c1.first, c1.second, hr)
        drawHandle(canvas, c2.first, c2.second, hr)
        drawHandle(canvas, c3.first, c3.second, hr)

        val pr = (11f / safeScale).coerceAtLeast(7f)
        val pvx = node.projectedPivotX
        val pvy = node.projectedPivotY
        pivotPaint.color = if (pivotEditMode) Color.rgb(251, 191, 36) else Color.rgb(255, 30, 60)
        pivotPaint.strokeWidth = (3f / safeScale).coerceAtLeast(1.8f)
        canvas.drawCircle(pvx, pvy, pr, pivotPaint)
        canvas.drawLine(pvx - pr * 1.4f, pvy, pvx + pr * 1.4f, pvy, pivotPaint)
        canvas.drawLine(pvx, pvy - pr * 1.4f, pvx, pvy + pr * 1.4f, pivotPaint)
    }

    private fun drawHandle(canvas: Canvas, x: Float, y: Float, r: Float) {
        canvas.drawCircle(x, y, r, fillPaint)
        canvas.drawCircle(x, y, r, selPaint)
    }

    private fun applyBlendMode(mode: DxrBlendMode) {
        if (mode == DxrBlendMode.NORMAL) {
            clearBlendMode()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bitmapPaint.xfermode = null
            bitmapPaint.blendMode = when (mode) {
                DxrBlendMode.NORMAL -> BlendMode.SRC_OVER
                DxrBlendMode.MULTIPLY -> BlendMode.MULTIPLY
                DxrBlendMode.SCREEN -> BlendMode.SCREEN
                DxrBlendMode.ADD -> BlendMode.PLUS
                DxrBlendMode.OVERLAY -> BlendMode.OVERLAY
            }
        } else {
            bitmapPaint.xfermode = xfermodes[mode]
        }
    }

    private fun clearBlendMode() {
        bitmapPaint.xfermode = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bitmapPaint.blendMode = BlendMode.SRC_OVER
        }
    }
}
