package studio.dxr.animation.d3

import android.view.Choreographer
import android.view.SurfaceView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrSuccess
import studio.dxr.animation.theme.DxrWarning
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import studio.dxr.animation.ui.DxrGradientButton
import kotlin.math.cos
import kotlin.math.sin

/**
 * Interactive real-time 3D viewport powered by Google Filament ([FilamentEngine3D]).
 *
 * Touch controls:
 * - Single-finger drag: Orbit camera around target (Yaw / Pitch)
 * - Two-finger pinch: Zoom camera distance (or ortho half-height)
 * - Two-finger pan: Shift target horizontally/vertically in camera space
 *
 * Never fakes a 3D render with a 2D image. If Filament native libraries fail to initialize
 * (e.g. headless JVM/Robolectric test environment), shows an explicit honest status card.
 */
@Composable
fun Dxr3DViewport(
    scene3D: Dxr3DScene,
    evaluatedFrame: Evaluated3DFrame,
    onOrbitPanZoom: (deltaYawDeg: Float, deltaPitchDeg: Float, zoomFactor: Float, panX: Float, panY: Float) -> Unit,
    onImportModel: () -> Unit,
    onAddStarterMannequin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestScene by rememberUpdatedState(scene3D)
    val latestEval by rememberUpdatedState(evaluatedFrame)
    val filamentEngine = remember { FilamentEngine3D() }
    var telemetry by remember { mutableStateOf(FilamentTelemetry(backendStatus = "Starting Filament…")) }

    DisposableEffect(filamentEngine) {
        onDispose {
            filamentEngine.release()
        }
    }

    DisposableEffect(filamentEngine, telemetry.isReady) {
        if (!telemetry.isReady) {
            return@DisposableEffect onDispose { }
        }
        val choreographer = Choreographer.getInstance()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (filamentEngine.isBackendReady) {
                    filamentEngine.syncAndRender(
                        sceneState = latestScene,
                        evaluatedFrame = latestEval,
                        frameTimeNano = frameTimeNanos,
                        onTelemetry = { telemetry = it },
                    )
                    choreographer.postFrameCallback(this)
                }
            }
        }
        choreographer.postFrameCallback(callback)
        onDispose {
            choreographer.removeFrameCallback(callback)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("editor_canvas_3d")
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val cam = latestScene.camera
                    val yawRad = cam.yawDeg * (Math.PI / 180.0)
                    val isZoom = kotlin.math.abs(zoom - 1f) > 0.01f
                    if (isZoom) {
                        val rightX = cos(yawRad).toFloat()
                        val rightZ = -sin(yawRad).toFloat()
                        val panScale = 0.002f * cam.distance
                        onOrbitPanZoom(
                            0f,
                            0f,
                            zoom,
                            -pan.x * panScale * rightX,
                            pan.y * panScale,
                        )
                    } else {
                        onOrbitPanZoom(
                            -pan.x * 0.28f,
                            pan.y * 0.24f,
                            1f,
                            0f,
                            0f,
                        )
                    }
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).also { sv ->
                    filamentEngine.attachSurface(sv) { updated ->
                        telemetry = updated
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Top-left live Filament telemetry badge
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
            border = BorderStroke(1.dp, if (telemetry.isReady) DxrCyan.copy(alpha = 0.45f) else DxrWarning.copy(alpha = 0.55f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.ViewInAr,
                    contentDescription = "Filament 3D Engine",
                    tint = if (telemetry.isReady) DxrSuccess else DxrWarning,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (telemetry.isReady) {
                        val fpsTxt = if (telemetry.fps > 0.5f) "${telemetry.fps.toInt()} FPS" else "Ready"
                        "Filament • $fpsTxt • ${scene3D.qualityPreset.label} • ${scene3D.objects.size} obj"
                    } else {
                        telemetry.backendStatus
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = DxrInkPrimary,
                    maxLines = 1,
                )
            }
        }

        // Top-right camera lens badge
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
        ) {
            Text(
                text = "${evaluatedFrame.camera.mode.label.take(5)} • ${evaluatedFrame.camera.equivalentFocalLengthMm().toInt()}mm • ${scene3D.selectedBone.label}",
                style = MaterialTheme.typography.labelSmall,
                color = DxrCyan,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        // Honest empty-scene prompt when no 3D models are loaded yet
        if (scene3D.objects.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, DxrMagenta.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.ViewInAr,
                        contentDescription = null,
                        tint = DxrCyan,
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = "3D Studio Ready (Google Filament)",
                        style = MaterialTheme.typography.titleMedium,
                        color = DxrInkPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Import a GLB/glTF 2.0 character via SAF or add the real GLB v2 DXR articulated mannequin to test PBR lighting, shadows, bones & clips.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DxrGradientButton(
                            text = "Add Mannequin",
                            icon = Icons.Rounded.Add,
                            onClick = onAddStarterMannequin,
                            modifier = Modifier.testTag("viewport_3d_add_mannequin"),
                        )
                        OutlinedButton(
                            onClick = onImportModel,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DxrCyan.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DxrCyan),
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("viewport_3d_import_glb"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ViewInAr,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Import GLB",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        } else if (!telemetry.isReady && telemetry.lastError != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, DxrRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(10.dp),
            ) {
                Text(
                    text = "Native Filament renderer unavailable here: ${telemetry.lastError}. All scene, rig, facial & clip data remain editable and saved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DxrWarning,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}
