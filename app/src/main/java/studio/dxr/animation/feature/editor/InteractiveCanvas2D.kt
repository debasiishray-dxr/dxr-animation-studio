package studio.dxr.animation.feature.editor

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.EditorTool
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.Transform2DMath
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.rendering.FilamentEvaluationNotes
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive 2D layered animation canvas supporting:
 * - Density-independent document coordinates separated from viewport/screen space
 * - Hierarchical 3x3 matrix puppet rendering around pivots
 * - Cached ARGB_8888 PNG/JPEG/WebP bitmap rendering preserving alpha transparency
 * - Single-tap selection hit testing, single-finger drag move/rotate/scale/pivot
 * - Two-finger pinch-to-zoom and pan without conflicting with timeline/panel scrolling
 */
@Composable
fun InteractiveCanvas2D(
    project: DxrProject,
    evaluatedLayers: List<SceneLayer>,
    loadedBitmaps: Map<String, Bitmap>,
    selectedLayerId: String?,
    selectedTool: EditorTool,
    pivotEditMode: Boolean,
    showGrid: Boolean,
    showDarkBackdrop: Boolean,
    zoom: Float,
    panX: Float,
    panY: Float,
    backgroundColorHex: Long,
    currentFrame: Int,
    onSelectLayer: (String?) -> Unit,
    onBeginGesture: () -> Unit,
    onEndGesture: (String) -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onPanAndZoom: (dx: Float, dy: Float, zoomFactor: Float) -> Unit,
    evaluatedFacial: studio.dxr.animation.facial.EvaluatedFacialFrame? = null,
    modifier: Modifier = Modifier,
) {
    val docW = project.widthPx.toFloat().coerceAtLeast(1f)
    val docH = project.heightPx.toFloat().coerceAtLeast(1f)

    var viewportW by remember { mutableFloatStateOf(1f) }
    var viewportH by remember { mutableFloatStateOf(1f) }

    val baseFitScale = min(
        (viewportW * 0.90f) / docW,
        (viewportH * 0.88f) / docH,
    ).coerceAtLeast(0.05f)
    val effectiveScale = baseFitScale * zoom

    val currentLayers by rememberUpdatedState(evaluatedLayers)
    val currentSelectedId by rememberUpdatedState(selectedLayerId)
    val currentTool by rememberUpdatedState(selectedTool)
    val currentPivotMode by rememberUpdatedState(pivotEditMode)
    val currentEffScale by rememberUpdatedState(effectiveScale)
    val currentPanX by rememberUpdatedState(panX)
    val currentPanY by rememberUpdatedState(panY)

    val byId = remember(evaluatedLayers) { evaluatedLayers.associateBy { it.id } }
    val sortedLayers = remember(evaluatedLayers) { Transform2DMath.sortedByZOrder(evaluatedLayers) }
    val selectedLayer = remember(selectedLayerId, byId) { selectedLayerId?.let { byId[it] } }

    val bgBrush = if (showDarkBackdrop) {
        Brush.radialGradient(listOf(Color(0xFF151520), Color(0xFF07070A)))
    } else {
        Brush.radialGradient(listOf(Color(0xFF2B2B3A), Color(0xFF191924)))
    }

    val bitmapPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            textAlign = Paint.Align.CENTER
        }
    }
    val boxFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val boxStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
    }

    val modeAccent = when (project.workspaceMode) {
        WorkspaceMode.MODE_2D -> DxrRed
        WorkspaceMode.MODE_2_5D -> DxrMagenta
        WorkspaceMode.MODE_3D -> DxrCyan
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
            .clipToBounds()
            .onSizeChanged {
                viewportW = it.width.toFloat().coerceAtLeast(1f)
                viewportH = it.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(docW, docH) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val vcx = viewportW / 2f
                    val vcy = viewportH / 2f
                    val map = currentLayers.associateBy { it.id }

                    // Hit test topmost visible layer in document coordinates
                    val (docDownX, docDownY) = Transform2DMath.screenToDocument(
                        screenX = downPos.x,
                        screenY = downPos.y,
                        viewportCenterX = vcx,
                        viewportCenterY = vcy,
                        docWidth = docW,
                        docHeight = docH,
                        panX = currentPanX,
                        panY = currentPanY,
                        zoom = currentEffScale,
                    )

                    val hitLayer = Transform2DMath.sortedByZOrder(currentLayers)
                        .asReversed()
                        .firstOrNull { layer ->
                            Transform2DMath.effectiveVisibility(layer, map) &&
                                Transform2DMath.hitTestLayer(layer, docDownX, docDownY, map)
                        }

                    var moved = false
                    var gestureStarted = false
                    var lastSinglePos = downPos
                    val activeIdAtStart = hitLayer?.id ?: currentSelectedId

                    if (hitLayer != null && hitLayer.id != currentSelectedId) {
                        onSelectLayer(hitLayer.id)
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            // Two-finger pan & pinch zoom
                            val pan = event.calculatePan()
                            val zoomFactor = event.calculateZoom()
                            if (pan != Offset.Zero || abs(zoomFactor - 1f) > 0.002f) {
                                onPanAndZoom(pan.x, pan.y, zoomFactor)
                                moved = true
                                pressed.forEach { it.consume() }
                            }
                        } else if (pressed.size == 1) {
                            val change = pressed.first()
                            val delta = change.position - lastSinglePos
                            if (hypot(delta.x, delta.y) > 1.5f) {
                                moved = true
                                val target = activeIdAtStart?.let { map[it] }
                                if (target != null && !target.isLocked && project.workspaceMode != WorkspaceMode.MODE_3D) {
                                    if (!gestureStarted) {
                                        onBeginGesture()
                                        gestureStarted = true
                                    }
                                    val parentMatrix = target.parentId?.let { pid ->
                                        map[pid]?.let { p -> Transform2DMath.worldMatrix(p, map) }
                                    }
                                    val safeScale = currentEffScale.coerceAtLeast(0.05f)
                                    val docDx = delta.x / safeScale
                                    val docDy = delta.y / safeScale

                                    when {
                                        currentPivotMode -> {
                                            val inv = Transform2DMath.worldMatrix(target, map).invert()
                                            if (inv != null) {
                                                val (localDx, localDy) = inv.mapVector(docDx, docDy)
                                                val npX = (target.pivotX + localDx / target.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                val npY = (target.pivotY + localDy / target.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                onTransformLayer(target.id) { copy(pivotX = npX, pivotY = npY) }
                                            }
                                        }
                                        currentTool == EditorTool.ROTATE -> {
                                            val (wpX, wpY) = Transform2DMath.worldPivot(target, map)
                                            val (pxDoc, pyDoc) = Transform2DMath.screenToDocument(lastSinglePos.x, lastSinglePos.y, vcx, vcy, docW, docH, currentPanX, currentPanY, safeScale)
                                            val (cxDoc, cyDoc) = Transform2DMath.screenToDocument(change.position.x, change.position.y, vcx, vcy, docW, docH, currentPanX, currentPanY, safeScale)
                                            val a1 = Math.toDegrees(atan2((pyDoc - wpY).toDouble(), (pxDoc - wpX).toDouble())).toFloat()
                                            val a2 = Math.toDegrees(atan2((cyDoc - wpY).toDouble(), (cxDoc - wpX).toDouble())).toFloat()
                                            onTransformLayer(target.id) { copy(rotationDeg = rotationDeg + (a2 - a1)) }
                                        }
                                        currentTool == EditorTool.SCALE -> {
                                            val factor = (1f + (delta.x - delta.y) * 0.004f).coerceIn(0.85f, 1.15f)
                                            onTransformLayer(target.id) {
                                                copy(
                                                    scaleX = (scaleX * factor).coerceIn(0.15f, 5f),
                                                    scaleY = (scaleY * factor).coerceIn(0.15f, 5f),
                                                )
                                            }
                                        }
                                        else -> {
                                            // Transform drag delta from document space into parent local space
                                            val localDelta = parentMatrix?.invert()?.mapVector(docDx, docDy) ?: (docDx to docDy)
                                            onTransformLayer(target.id) {
                                                copy(posX = posX + localDelta.first, posY = posY + localDelta.second)
                                            }
                                        }
                                    }
                                    change.consume()
                                } else {
                                    // Pan viewport if dragging empty space or locked layer
                                    onPanAndZoom(delta.x, delta.y, 1f)
                                    change.consume()
                                }
                                lastSinglePos = change.position
                            }
                        }
                    }

                    if (gestureStarted) {
                        val actionLabel = when {
                            currentPivotMode -> "Move pivot"
                            currentTool == EditorTool.ROTATE -> "Rotate layer"
                            currentTool == EditorTool.SCALE -> "Scale layer"
                            else -> "Move layer"
                        }
                        onEndGesture(actionLabel)
                    } else if (!moved && hitLayer == null) {
                        onSelectLayer(null)
                    }
                }
            }
            .testTag("editor_canvas_2d"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val vcx = size.width / 2f + panX
            val vcy = size.height / 2f + panY

            // Document-to-screen matrix
            val docToScreen = Matrix().apply {
                postTranslate(-docW / 2f, -docH / 2f)
                postScale(effectiveScale, effectiveScale)
                postTranslate(vcx, vcy)
            }

            drawIntoCanvas { composeCanvas ->
                val native = composeCanvas.nativeCanvas
                native.save()
                native.concat(docToScreen)

                // Document stage background
                boxFillPaint.color = backgroundColorHex.toInt()
                native.drawRect(0f, 0f, docW, docH, boxFillPaint)

                // Studio Grid
                if (showGrid) {
                    val gridPaint = Paint().apply {
                        color = when (project.workspaceMode) {
                            WorkspaceMode.MODE_2D -> android.graphics.Color.argb(26, 255, 255, 255)
                            WorkspaceMode.MODE_2_5D -> android.graphics.Color.argb(40, 224, 17, 157)
                            WorkspaceMode.MODE_3D -> android.graphics.Color.argb(44, 0, 229, 255)
                        }
                        strokeWidth = (1.2f / effectiveScale).coerceAtLeast(0.8f)
                    }
                    val step = (min(docW, docH) / 10f).coerceAtLeast(60f)
                    var x = step
                    while (x < docW) {
                        native.drawLine(x, 0f, x, docH, gridPaint)
                        x += step
                    }
                    var y = step
                    while (y < docH) {
                        native.drawLine(0f, y, docW, y, gridPaint)
                        y += step
                    }
                }

                // Document border
                boxStrokePaint.color = modeAccent.copy(alpha = 0.72f).toArgb()
                boxStrokePaint.strokeWidth = (2.5f / effectiveScale).coerceAtLeast(1.5f)
                native.drawRect(0f, 0f, docW, docH, boxStrokePaint)

                // If 3D mode selected, keep independent renderer status clear
                if (project.workspaceMode == WorkspaceMode.MODE_3D) {
                    val horizonY = docH * 0.56f
                    val pPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = DxrCyan.copy(alpha = 0.35f).toArgb()
                        strokeWidth = 2f / effectiveScale
                    }
                    native.drawLine(0f, horizonY, docW, horizonY, pPaint)
                    for (i in -5..5) {
                        native.drawLine(docW / 2f + i * 60f, horizonY, docW / 2f + i * 260f, docH, pPaint)
                    }
                } else {
                    // Render all visible 2D / 2.5D layers in ascending zOrder
                    for (layer in sortedLayers) {
                        if (!Transform2DMath.effectiveVisibility(layer, byId)) continue
                        val effOpacity = Transform2DMath.effectiveOpacity(layer, byId)
                        if (effOpacity <= 0.005f) continue

                        val world = Transform2DMath.worldMatrix(layer, byId)
                        val m = Matrix().apply {
                            setValues(world.toRowMajor3x3())
                        }
                        native.save()
                        native.concat(m)

                        val bmp = layer.assetId?.let { loadedBitmaps[it] }
                        val rect = RectF(0f, 0f, layer.width, layer.height)
                        if (bmp != null && !bmp.isRecycled) {
                            bitmapPaint.alpha = (effOpacity * 255f).roundToInt().coerceIn(0, 255)
                            native.drawBitmap(bmp, null, rect, bitmapPaint)
                        } else {
                            // Unassigned puppet part schematic silhouette (clear & honest — never fake artwork)
                            val tint = when {
                                layer.id == selectedLayerId -> DxrCyan
                                layer.puppetPart != null -> DxrMagenta
                                else -> DxrPurple
                            }
                            boxFillPaint.color = tint.copy(alpha = 0.14f * effOpacity).toArgb()
                            native.drawRoundRect(rect, 14f, 14f, boxFillPaint)
                            boxStrokePaint.color = tint.copy(alpha = 0.65f * effOpacity).toArgb()
                            boxStrokePaint.strokeWidth = (2.2f / effectiveScale).coerceAtLeast(1.2f)
                            native.drawRoundRect(rect, 14f, 14f, boxStrokePaint)

                            val part = layer.puppetPart
                            if (evaluatedFacial != null && part in setOf(
                                    studio.dxr.animation.animation.PuppetPartType.MOUTH,
                                    studio.dxr.animation.animation.PuppetPartType.LEFT_EYE,
                                    studio.dxr.animation.animation.PuppetPartType.RIGHT_EYE,
                                    studio.dxr.animation.animation.PuppetPartType.EYEBROWS,
                                )
                            ) {
                                val cx = layer.width / 2f
                                val cy = layer.height / 2f
                                when (part) {
                                    studio.dxr.animation.animation.PuppetPartType.MOUTH -> {
                                        val mw = layer.width * (0.28f + 0.56f * evaluatedFacial.mouthWidth)
                                        val mh = (layer.height * (0.14f + 0.72f * evaluatedFacial.jawOpen)).coerceAtLeast(4f)
                                        val smileShift = (evaluatedFacial.frown - evaluatedFacial.smile) * (layer.height * 0.22f)
                                        val mRect = RectF(cx - mw / 2f, cy - mh / 2f + smileShift * 0.2f, cx + mw / 2f, cy + mh / 2f + smileShift * 0.2f)
                                        boxFillPaint.color = android.graphics.Color.argb((effOpacity * 230).roundToInt(), 38, 12, 24)
                                        native.drawRoundRect(mRect, mh * 0.45f, mh * 0.45f, boxFillPaint)
                                        if (evaluatedFacial.teethVisible && evaluatedFacial.jawOpen > 0.14f) {
                                            boxFillPaint.color = android.graphics.Color.argb((effOpacity * 235).roundToInt(), 245, 245, 250)
                                            native.drawRect(mRect.left + mw * 0.18f, mRect.top + 2f, mRect.right - mw * 0.18f, mRect.top + mh * 0.28f, boxFillPaint)
                                        }
                                        if (evaluatedFacial.tongueVisible && evaluatedFacial.jawOpen > 0.20f) {
                                            boxFillPaint.color = android.graphics.Color.argb((effOpacity * 225).roundToInt(), 230, 82, 112)
                                            native.drawOval(RectF(mRect.left + mw * 0.25f, mRect.bottom - mh * 0.35f, mRect.right - mw * 0.25f, mRect.bottom - 1f), boxFillPaint)
                                        }
                                    }
                                    studio.dxr.animation.animation.PuppetPartType.LEFT_EYE,
                                    studio.dxr.animation.animation.PuppetPartType.RIGHT_EYE -> {
                                        val blink = if (part == studio.dxr.animation.animation.PuppetPartType.LEFT_EYE) evaluatedFacial.blinkLeft else evaluatedFacial.blinkRight
                                        val openFrac = (1f - blink).coerceIn(0.08f, 1f)
                                        val eh = layer.height * 0.72f * openFrac
                                        val eRect = RectF(cx - layer.width * 0.38f, cy - eh / 2f, cx + layer.width * 0.38f, cy + eh / 2f)
                                        boxFillPaint.color = android.graphics.Color.argb((effOpacity * 235).roundToInt(), 240, 244, 252)
                                        native.drawOval(eRect, boxFillPaint)
                                        if (openFrac > 0.25f) {
                                            val pr = min(layer.width, eh) * 0.34f
                                            val px = cx + evaluatedFacial.eyeLookX * layer.width * 0.16f
                                            val py = cy - evaluatedFacial.eyeLookY * eh * 0.18f
                                            boxFillPaint.color = android.graphics.Color.argb((effOpacity * 245).roundToInt(), 18, 22, 34)
                                            native.drawCircle(px, py, pr, boxFillPaint)
                                        }
                                    }
                                    studio.dxr.animation.animation.PuppetPartType.EYEBROWS -> {
                                        val raiseY = -evaluatedFacial.browRaise * layer.height * 0.35f + evaluatedFacial.browFurrow * layer.height * 0.25f
                                        val tilt = evaluatedFacial.browFurrow * layer.height * 0.32f
                                        boxStrokePaint.color = DxrInkPrimary.copy(alpha = effOpacity * 0.9f).toArgb()
                                        boxStrokePaint.strokeWidth = 4f
                                        native.drawLine(layer.width * 0.08f, cy + raiseY - tilt * 0.4f, layer.width * 0.42f, cy + raiseY + tilt, boxStrokePaint)
                                        native.drawLine(layer.width * 0.58f, cy + raiseY + tilt, layer.width * 0.92f, cy + raiseY - tilt * 0.4f, boxStrokePaint)
                                    }
                                    else -> Unit
                                }
                            } else {
                                labelPaint.color = android.graphics.Color.argb((effOpacity * 220f).roundToInt(), 245, 245, 249)
                                labelPaint.textSize = (layer.height * 0.22f).coerceIn(16f, 28f)
                                native.drawText(
                                    layer.name.take(12),
                                    layer.width / 2f,
                                    layer.height / 2f + labelPaint.textSize / 3f,
                                    labelPaint,
                                )
                            }
                        }
                        native.restore()
                    }

                    // Draw parent -> child bone lines for puppet hierarchy clarity
                    val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = DxrMagenta.copy(alpha = 0.50f).toArgb()
                        strokeWidth = (2.2f / effectiveScale).coerceAtLeast(1.2f)
                    }
                    for (layer in sortedLayers) {
                        val pid = layer.parentId ?: continue
                        val parent = byId[pid] ?: continue
                        if (!Transform2DMath.effectiveVisibility(layer, byId)) continue
                        val (cx, cy) = Transform2DMath.worldPivot(layer, byId)
                        val (px, py) = Transform2DMath.worldPivot(parent, byId)
                        native.drawLine(px, py, cx, cy, bonePaint)
                    }

                    // Draw selection bounding box, transform handles & pivot marker
                    selectedLayer?.let { sel ->
                        if (Transform2DMath.effectiveVisibility(sel, byId)) {
                            val wm = Transform2DMath.worldMatrix(sel, byId)
                            val c0 = wm.mapPoint(0f, 0f)
                            val c1 = wm.mapPoint(sel.width, 0f)
                            val c2 = wm.mapPoint(sel.width, sel.height)
                            val c3 = wm.mapPoint(0f, sel.height)
                            val (pvX, pvY) = Transform2DMath.worldPivot(sel, byId)

                            val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = (if (sel.isLocked) DxrWarning else DxrCyan).toArgb()
                                strokeWidth = (3f / effectiveScale).coerceAtLeast(1.8f)
                                style = Paint.Style.STROKE
                            }
                            native.drawLine(c0.first, c0.second, c1.first, c1.second, selPaint)
                            native.drawLine(c1.first, c1.second, c2.first, c2.second, selPaint)
                            native.drawLine(c2.first, c2.second, c3.first, c3.second, selPaint)
                            native.drawLine(c3.first, c3.second, c0.first, c0.second, selPaint)

                            // Corner transform handles
                            val hr = (8f / effectiveScale).coerceAtLeast(5f)
                            boxFillPaint.color = DxrInkPrimary.toArgb()
                            listOf(c0, c1, c2, c3).forEach { (hx, hy) ->
                                native.drawCircle(hx, hy, hr, boxFillPaint)
                                native.drawCircle(hx, hy, hr, selPaint)
                            }

                            // Pivot marker crosshair
                            val pr = (11f / effectiveScale).coerceAtLeast(7f)
                            val pvPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = (if (pivotEditMode) DxrWarning else DxrRed).toArgb()
                                strokeWidth = (3f / effectiveScale).coerceAtLeast(1.8f)
                                style = Paint.Style.STROKE
                            }
                            native.drawCircle(pvX, pvY, pr, pvPaint)
                            native.drawLine(pvX - pr * 1.4f, pvY, pvX + pr * 1.4f, pvY, pvPaint)
                            native.drawLine(pvX, pvY - pr * 1.4f, pvX, pvY + pr * 1.4f, pvPaint)
                        }
                    }
                }

                native.restore()
            }
        }

        // Honest 3D mode badge overlay
        if (project.workspaceMode == WorkspaceMode.MODE_3D) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xCC0D0D14),
                modifier = Modifier
                    .align(Alignment.Center)
                    .border(1.dp, DxrCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
            ) {
                Box(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "3D Renderer Architecture Ready\n${FilamentEvaluationNotes.CANDIDATE_NAME} (${FilamentEvaluationNotes.MODEL_FORMATS})\nNot active in Phase 2 — switch to 2D for puppet animation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DxrInkPrimary,
                    )
                }
            }
        }

        // Floating HUD pill showing active selection info & frame
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DxrBadgePill(
                text = "F$currentFrame • ${project.workspaceMode.shortLabel}",
                accent = modeAccent,
            )
            if (pivotEditMode) {
                DxrBadgePill(text = "PIVOT MODE", accent = DxrWarning)
            }
            if (selectedLayer != null) {
                DxrBadgePill(
                    text = "${selectedLayer.name} (${selectedLayer.posX.roundToInt()},${selectedLayer.posY.roundToInt()} • ${selectedLayer.rotationDeg.roundToInt()}°)",
                    accent = DxrCyan,
                )
            }
        }
    }
}
