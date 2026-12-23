package studio.dxr.animation.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.DxrSceneEvaluator
import studio.dxr.animation.animation.EditorTool
import studio.dxr.animation.animation.EvaluatedScene25D
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.Transform2DMath
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.rendering.DxrCompositor
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dedicated interactive 2.5D depth-composited viewport powered by [DxrCompositor].
 *
 * - Supports live depth sorting, perspective scaling, parallax movement, and camera transforms
 * - Camera tool or dragging empty space / two-finger pinch drives the actual [DxrCamera]
 * - Dragging an unlocked object transforms it accurately inside projected parent/depth space
 */
@Composable
fun InteractiveCanvas25D(
    project: DxrProject,
    evaluated: EvaluatedScene25D,
    loadedBitmaps: Map<String, Bitmap>,
    selectedLayerId: String?,
    selectedTool: EditorTool,
    pivotEditMode: Boolean,
    showGrid: Boolean,
    showDarkBackdrop: Boolean,
    showDepthPreview: Boolean,
    viewportZoom: Float,
    backgroundColorHex: Long,
    onSelectLayer: (String?) -> Unit,
    onBeginGesture: () -> Unit,
    onEndGesture: (String) -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onCameraPanZoom: (dx: Float, dy: Float, zoomFactor: Float) -> Unit,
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
    val effectiveScale = baseFitScale * viewportZoom

    val compositor = remember { DxrCompositor() }
    DisposableEffect(Unit) {
        compositor.initialize(viewportW.roundToInt(), viewportH.roundToInt())
        onDispose { compositor.release() }
    }

    val currentEval by rememberUpdatedState(evaluated)
    val currentSelectedId by rememberUpdatedState(selectedLayerId)
    val currentTool by rememberUpdatedState(selectedTool)
    val currentPivotMode by rememberUpdatedState(pivotEditMode)
    val currentEffScale by rememberUpdatedState(effectiveScale)

    val bgBrush = if (showDarkBackdrop) {
        Brush.radialGradient(listOf(Color(0xFF1A1124), Color(0xFF07070A)))
    } else {
        Brush.radialGradient(listOf(Color(0xFF332642), Color(0xFF1A1624)))
    }

    val selectedNode = remember(selectedLayerId, evaluated) {
        evaluated.renderNodes.firstOrNull { it.layer.id == selectedLayerId }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
            .clipToBounds()
            .onSizeChanged {
                viewportW = it.width.toFloat().coerceAtLeast(1f)
                viewportH = it.height.toFloat().coerceAtLeast(1f)
                compositor.resize(it.width, it.height)
            }
            .pointerInput(docW, docH) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val vcx = viewportW / 2f
                    val vcy = viewportH / 2f
                    val snap = currentEval
                    val cameraMode = currentTool == EditorTool.CAMERA

                    val (docDownX, docDownY) = Transform2DMath.screenToDocument(
                        screenX = downPos.x,
                        screenY = downPos.y,
                        viewportCenterX = vcx,
                        viewportCenterY = vcy,
                        docWidth = docW,
                        docHeight = docH,
                        panX = 0f,
                        panY = 0f,
                        zoom = currentEffScale,
                    )

                    val hitNode = if (cameraMode) null else DxrSceneEvaluator.hitTestProjected(snap, docDownX, docDownY)
                    val nodeMap = snap.renderNodes.associateBy { it.layer.id }

                    var moved = false
                    var gestureStarted = false
                    var lastSinglePos = downPos
                    val activeIdAtStart = hitNode?.layer?.id ?: if (!cameraMode) currentSelectedId else null

                    if (hitNode != null && hitNode.layer.id != currentSelectedId) {
                        onSelectLayer(hitNode.layer.id)
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            val pan = event.calculatePan()
                            val zoomFactor = event.calculateZoom()
                            if (pan != Offset.Zero || abs(zoomFactor - 1f) > 0.002f) {
                                if (!gestureStarted) {
                                    onBeginGesture()
                                    gestureStarted = true
                                }
                                val safeS = currentEffScale.coerceAtLeast(0.05f)
                                onCameraPanZoom(-pan.x / safeS, -pan.y / safeS, zoomFactor)
                                moved = true
                                pressed.forEach { it.consume() }
                            }
                        } else if (pressed.size == 1) {
                            val change = pressed.first()
                            val delta = change.position - lastSinglePos
                            if (hypot(delta.x, delta.y) > 1.5f) {
                                moved = true
                                val safeS = currentEffScale.coerceAtLeast(0.05f)
                                val targetNode = activeIdAtStart?.let { nodeMap[it] }
                                val planeLocked = targetNode?.plane?.isLocked == true
                                val canEditTarget = !cameraMode && targetNode != null && !targetNode.layer.isLocked && !planeLocked

                                if (canEditTarget && targetNode != null) {
                                    if (!gestureStarted) {
                                        onBeginGesture()
                                        gestureStarted = true
                                    }
                                    val docDx = delta.x / safeS
                                    val docDy = delta.y / safeS
                                    when {
                                        currentPivotMode -> {
                                            val inv = targetNode.projectedMatrix.invert()
                                            if (inv != null) {
                                                val (ldx, ldy) = inv.mapVector(docDx, docDy)
                                                val npx = (targetNode.layer.pivotX + ldx / targetNode.layer.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                val npy = (targetNode.layer.pivotY + ldy / targetNode.layer.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                onTransformLayer(targetNode.layer.id) { copy(pivotX = npx, pivotY = npy) }
                                            }
                                        }
                                        currentTool == EditorTool.ROTATE -> {
                                            val (pxDoc, pyDoc) = Transform2DMath.screenToDocument(lastSinglePos.x, lastSinglePos.y, vcx, vcy, docW, docH, 0f, 0f, safeS)
                                            val (cxDoc, cyDoc) = Transform2DMath.screenToDocument(change.position.x, change.position.y, vcx, vcy, docW, docH, 0f, 0f, safeS)
                                            val a1 = Math.toDegrees(atan2((pyDoc - targetNode.projectedPivotY).toDouble(), (pxDoc - targetNode.projectedPivotX).toDouble())).toFloat()
                                            val a2 = Math.toDegrees(atan2((cyDoc - targetNode.projectedPivotY).toDouble(), (cxDoc - targetNode.projectedPivotX).toDouble())).toFloat()
                                            onTransformLayer(targetNode.layer.id) { copy(rotationDeg = rotationDeg + (a2 - a1)) }
                                        }
                                        currentTool == EditorTool.SCALE -> {
                                            val factor = (1f + (delta.x - delta.y) * 0.004f).coerceIn(0.85f, 1.15f)
                                            onTransformLayer(targetNode.layer.id) {
                                                copy(
                                                    scaleX = (scaleX * factor).coerceIn(0.15f, 5f),
                                                    scaleY = (scaleY * factor).coerceIn(0.15f, 5f),
                                                )
                                            }
                                        }
                                        else -> {
                                            // Convert projected drag delta back into parent space accounting for perspective & camera zoom
                                            val invScale = (1f / (targetNode.perspectiveScale * snap.camera.zoom).coerceAtLeast(0.15f))
                                            val scaledDx = docDx * invScale
                                            val scaledDy = docDy * invScale
                                            val parentWorld = targetNode.layer.parentId?.let { pid -> nodeMap[pid]?.worldMatrix2D }
                                            val localDelta = parentWorld?.invert()?.mapVector(scaledDx, scaledDy) ?: (scaledDx to scaledDy)
                                            onTransformLayer(targetNode.layer.id) {
                                                copy(posX = posX + localDelta.first, posY = posY + localDelta.second)
                                            }
                                        }
                                    }
                                    change.consume()
                                } else {
                                    // Pan 2.5D Camera when Camera tool is active or dragging empty/locked space
                                    if (!gestureStarted) {
                                        onBeginGesture()
                                        gestureStarted = true
                                    }
                                    onCameraPanZoom(-delta.x / safeS, -delta.y / safeS, 1f)
                                    change.consume()
                                }
                                lastSinglePos = change.position
                            }
                        }
                    }

                    if (gestureStarted) {
                        val label = when {
                            cameraMode || activeIdAtStart == null -> "Move 2.5D camera"
                            currentPivotMode -> "Move pivot"
                            currentTool == EditorTool.ROTATE -> "Rotate object"
                            currentTool == EditorTool.SCALE -> "Scale object"
                            else -> "Move object"
                        }
                        onEndGesture(label)
                    } else if (!moved && hitNode == null && !cameraMode) {
                        onSelectLayer(null)
                    }
                }
            }
            .testTag("editor_canvas_25d"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas { composeCanvas ->
                compositor.renderScene(
                    canvas = composeCanvas.nativeCanvas,
                    evaluated = evaluated,
                    loadedBitmaps = loadedBitmaps,
                    docWidth = docW,
                    docHeight = docH,
                    viewportCenterX = size.width / 2f,
                    viewportCenterY = size.height / 2f,
                    effectiveScale = effectiveScale,
                    backgroundColorHex = backgroundColorHex,
                    showGrid = showGrid,
                    showDepthPreview = showDepthPreview,
                    selectedLayerId = selectedLayerId,
                    pivotEditMode = pivotEditMode,
                )
            }
        }

        // Live 2.5D Camera & Depth HUD
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DxrBadgePill(
                text = "F${evaluated.frame} • 2.5D",
                accent = DxrMagenta,
            )
            DxrBadgePill(
                text = "CAM (${evaluated.camera.posX.roundToInt()},${evaluated.camera.posY.roundToInt()}) ${"%.2f".format(evaluated.camera.zoom)}×",
                accent = DxrCyan,
            )
            if (showDepthPreview) {
                DxrBadgePill(text = "DEPTH PLANES", accent = DxrWarning)
            }
            if (selectedNode != null) {
                DxrBadgePill(
                    text = "${selectedNode.layer.name} • Z:${selectedNode.effectiveZ.roundToInt()} • ${"%.2f".format(selectedNode.perspectiveScale)}×",
                    accent = DxrMagenta,
                )
            }
        }
    }
}
