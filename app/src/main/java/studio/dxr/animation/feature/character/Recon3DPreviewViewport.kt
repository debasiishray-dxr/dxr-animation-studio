package studio.dxr.animation.feature.character

import android.graphics.PixelFormat
import android.view.Choreographer
import android.view.SurfaceView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import studio.dxr.animation.d3.Dxr3DCamera
import studio.dxr.animation.d3.Dxr3DEnvironment
import studio.dxr.animation.d3.Dxr3DLight
import studio.dxr.animation.d3.Dxr3DLightType
import studio.dxr.animation.d3.Dxr3DQualityPreset
import studio.dxr.animation.d3.Dxr3DScene
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.d3.Evaluated3DFrame
import studio.dxr.animation.d3.FacialAnimationState3D
import studio.dxr.animation.d3.FilamentEngine3D
import studio.dxr.animation.d3.FilamentTelemetry
import studio.dxr.animation.d3.SkeletonPose
import studio.dxr.animation.d3.Vec3
import studio.dxr.animation.recon3d.ReconAssetRecord
import studio.dxr.animation.recon3d.ReconCameraAngle
import studio.dxr.animation.recon3d.ReconLightingPreset
import studio.dxr.animation.recon3d.ReconUiState
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill
import java.io.File

/**
 * Dedicated Phase 8.2 preview stage reusing the EXISTING Google FilamentEngine3D backend
 * (never introduces a second 3D renderer).
 *
 * Supports:
 * - Real GLB v2 loading with PBR materials & embedded texture atlas
 * - Touch orbit & pinch zoom
 * - Front / 3/4 / Side / Rear camera snaps
 * - Three-point studio, dramatic rim, and anime-flat lighting presets
 * - Transparent checkerboard background mode
 * - Projected wireframe topology debug overlay (also works in headless/JVM preview)
 * - LOD switching and UV texture atlas inspection
 */
@Composable
internal fun Recon3DPreviewStage(
    state: ReconUiState,
    onSelectAngle: (ReconCameraAngle) -> Unit,
    onSelectLighting: (ReconLightingPreset) -> Unit,
    onToggleWireframe: () -> Unit,
    onToggleTransparentBg: () -> Unit,
    onSelectLod: (Int) -> Unit,
) {
    val record = state.activeRecord
    if (record == null) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("No Reconstructed 3D Asset Yet", style = MaterialTheme.typography.titleMedium, color = DxrInkPrimary)
                Text(
                    text = "Select source images and run Build to generate a validated GLB v2 character asset for Filament preview.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    var yawDeg by remember(state.selectedCameraAngle) { mutableFloatStateOf(state.selectedCameraAngle.yawDeg) }
    var pitchDeg by remember(state.selectedCameraAngle) { mutableFloatStateOf(state.selectedCameraAngle.pitchDeg) }
    var distance by remember { mutableFloatStateOf(3.0f) }

    val selectedLod = record.lods.firstOrNull { it.level == state.selectedLodLevel } ?: record.lods.firstOrNull()
    val glbPath = selectedLod?.glbPath ?: record.primaryGlbPath

    val lights = remember(state.lightingPreset) {
        when (state.lightingPreset) {
            ReconLightingPreset.THREE_POINT_STUDIO -> listOf(
                Dxr3DLight(name = "Key", type = Dxr3DLightType.DIRECTIONAL, colorHex = 0xFFFFF4E8, intensity = 95_000f, posX = 2.6f, posY = 4.2f, posZ = 3.2f),
                Dxr3DLight(name = "Fill", type = Dxr3DLightType.POINT, colorHex = 0xFF9EDBFF, intensity = 38_000f, posX = -2.8f, posY = 2.2f, posZ = 2.0f),
                Dxr3DLight(name = "Rim", type = Dxr3DLightType.SPOT, colorHex = 0xFFE0119D, intensity = 55_000f, posX = -1.6f, posY = 3.0f, posZ = -2.8f),
            )
            ReconLightingPreset.DRAMATIC_RIM -> listOf(
                Dxr3DLight(name = "Key", type = Dxr3DLightType.DIRECTIONAL, colorHex = 0xFFFFD8B0, intensity = 120_000f, posX = 2.8f, posY = 3.5f, posZ = 2.2f),
                Dxr3DLight(name = "Rim", type = Dxr3DLightType.SPOT, colorHex = 0xFF00E5FF, intensity = 80_000f, posX = -2.4f, posY = 2.6f, posZ = -2.4f),
            )
            ReconLightingPreset.ANIME_FLAT -> listOf(
                Dxr3DLight(name = "Soft Key", type = Dxr3DLightType.DIRECTIONAL, colorHex = 0xFFFFFFFF, intensity = 65_000f, posX = 0.8f, posY = 3.2f, posZ = 3.8f),
            )
        }
    }

    val env = remember(state.lightingPreset, state.transparentPreviewBg) {
        Dxr3DEnvironment(
            skyColorHex = if (state.transparentPreviewBg) 0x00000000L else 0xFF0D101AL,
            ambientIntensity = if (state.lightingPreset == ReconLightingPreset.ANIME_FLAT) 52_000f else 28_000f,
            gridVisible = !state.transparentPreviewBg,
            shadowsEnabled = state.lightingPreset != ReconLightingPreset.ANIME_FLAT,
        )
    }

    val cameraState = Dxr3DCamera(
        targetX = 0f,
        targetY = record.bounds?.centerY ?: 0.86f,
        targetZ = 0f,
        yawDeg = yawDeg,
        pitchDeg = pitchDeg,
        distance = distance,
        fovDeg = 42f,
    )

    val sceneObj = remember(record.id, glbPath, record.name, record.vertexCount) {
        Dxr3DSceneObject(
            id = "recon_${record.id}",
            name = record.name,
            localFilePath = glbPath,
            vertexCount = record.vertexCount,
            isBuiltInMannequin = false,
            isVisible = true,
        )
    }

    val previewScene = Dxr3DScene(
        objects = listOf(sceneObj),
        selectedObjectId = sceneObj.id,
        camera = cameraState,
        lights = lights,
        environment = env,
        qualityPreset = Dxr3DQualityPreset.BALANCED,
    )
    val evalFrame = Evaluated3DFrame(
        camera = cameraState,
        pose = SkeletonPose(),
        facialState = FacialAnimationState3D(),
    )

    val filamentEngine = remember { FilamentEngine3D() }
    var telemetry by remember { mutableStateOf(FilamentTelemetry(backendStatus = "Starting Filament…")) }
    val latestScene by rememberUpdatedState(previewScene)
    val latestEval by rememberUpdatedState(evalFrame)

    LaunchedEffect(state.transparentPreviewBg, telemetry.isReady) {
        if (telemetry.isReady) {
            filamentEngine.setTransparentBackground(state.transparentPreviewBg)
        }
    }

    DisposableEffect(filamentEngine) {
        onDispose { filamentEngine.release() }
    }

    DisposableEffect(filamentEngine, telemetry.isReady) {
        if (!telemetry.isReady) return@DisposableEffect onDispose { }
        val choreographer = Choreographer.getInstance()
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (filamentEngine.isBackendReady) {
                    filamentEngine.syncAndRender(latestScene, latestEval, frameTimeNanos) { telemetry = it }
                    choreographer.postFrameCallback(this)
                }
            }
        }
        choreographer.postFrameCallback(cb)
        onDispose { choreographer.removeFrameCallback(cb) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Honest geometry & provenance summary header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(record.name, style = MaterialTheme.typography.titleLarge, color = DxrInkPrimary)
                Text(
                    text = "${record.geometrySourceLabel} • ${record.vertexCount} verts • ${record.triangleCount} tris",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DxrBadgePill(
                text = if (record.provenance.isNeuralAiReconstruction) "Neural AI GLB" else "Silhouette GLB",
                accent = if (record.provenance.isNeuralAiReconstruction) DxrCyan else DxrWarning,
            )
        }

        // Camera angle snap row (Front / 3/4 / Side / Rear)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReconCameraAngle.entries.forEach { angle ->
                H2cToggleChip(
                    label = angle.label,
                    selected = state.selectedCameraAngle == angle,
                    accent = DxrCyan,
                    tag = "recon_cam_${angle.name.lowercase()}",
                    onClick = { onSelectAngle(angle) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Interactive 3D Preview Box (Filament + optional checkerboard + wireframe overlay)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                .testTag("recon_3d_viewport")
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (kotlin.math.abs(zoom - 1f) > 0.01f) {
                            distance = (distance / zoom).coerceIn(1.2f, 8.0f)
                        } else {
                            yawDeg -= pan.x * 0.35f
                            pitchDeg = (pitchDeg + pan.y * 0.25f).coerceIn(-65f, 70f)
                        }
                    }
                },
        ) {
            if (state.transparentPreviewBg) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tile = 22f
                    val cols = (size.width / tile).toInt() + 1
                    val rows = (size.height / tile).toInt() + 1
                    for (r in 0..rows) for (c in 0..cols) {
                        drawRect(
                            color = if ((r + c) % 2 == 0) Color(0xFF1D1F2C) else Color(0xFF13141E),
                            topLeft = Offset(c * tile, r * tile),
                            size = Size(tile, tile),
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0B0E17)))
            }

            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).also { sv ->
                        if (state.transparentPreviewBg) {
                            sv.setZOrderOnTop(false)
                            sv.holder.setFormat(PixelFormat.TRANSLUCENT)
                        }
                        filamentEngine.attachSurface(sv) { telemetry = it }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Projected wireframe debug overlay (real mesh edges projected via active Dxr3DCamera)
            val edges = state.previewEdges
            if ((state.showWireframeOverlay || !telemetry.isReady) && edges != null && edges.size >= 6) {
                Canvas(modifier = Modifier.fillMaxSize().testTag("recon_wireframe_canvas")) {
                    val aspect = (size.width / size.height.coerceAtLeast(1f)).coerceAtLeast(0.1f)
                    val vp = cameraState.projectionMatrix(aspect) * cameraState.viewMatrix()
                    val strokeColor = if (state.showWireframeOverlay) DxrCyan.copy(alpha = 0.72f) else DxrMagenta.copy(alpha = 0.55f)
                    var i = 0
                    while (i + 5 < edges.size) {
                        val p0 = vp.projectPoint(Vec3(edges[i], edges[i + 1], edges[i + 2]))
                        val p1 = vp.projectPoint(Vec3(edges[i + 3], edges[i + 4], edges[i + 5]))
                        if (p0 != null && p1 != null) {
                            drawLine(
                                color = strokeColor,
                                start = Offset((p0.x * 0.5f + 0.5f) * size.width, (0.5f - p0.y * 0.5f) * size.height),
                                end = Offset((p1.x * 0.5f + 0.5f) * size.width, (0.5f - p1.y * 0.5f) * size.height),
                                strokeWidth = 1.25f,
                            )
                        }
                        i += 6
                    }
                }
            }

            // Telemetry badge
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, if (telemetry.isReady) DxrCyan.copy(alpha = 0.5f) else DxrWarning.copy(alpha = 0.5f)),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            ) {
                Text(
                    text = if (telemetry.isReady) {
                        "Filament PBR • ${state.lightingPreset.label}"
                    } else {
                        "Wireframe fallback (${telemetry.backendStatus})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = DxrInkPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // Wireframe / Transparent / Lighting controls
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            H2cToggleChip("Wireframe", state.showWireframeOverlay, DxrCyan, "recon_toggle_wireframe", onToggleWireframe)
            H2cToggleChip("Transparent BG", state.transparentPreviewBg, DxrMagenta, "recon_toggle_transparent", onToggleTransparentBg)
            ReconLightingPreset.entries.forEach { preset ->
                H2cToggleChip(
                    label = preset.label,
                    selected = state.lightingPreset == preset,
                    accent = DxrRed,
                    tag = "recon_light_${preset.name.lowercase()}",
                    onClick = { onSelectLighting(preset) },
                )
            }
        }

        // LOD switcher
        if (record.lods.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                record.lods.forEach { lod ->
                    H2cToggleChip(
                        label = lod.label,
                        selected = state.selectedLodLevel == lod.level,
                        accent = DxrCyan,
                        tag = "recon_lod_${lod.level}",
                        onClick = { onSelectLod(lod.level) },
                    )
                }
            }
        }

        // Validation & UV Atlas Inspection Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val atlasBmp = rememberBoundedBitmap(record.textureAtlasPath, maxDimPx = 256)
                if (atlasBmp != null) {
                    Image(
                        bitmap = atlasBmp.asImageBitmap(),
                        contentDescription = "Generated UV texture atlas",
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, DxrCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "GLB v2: ${if (record.glbValidation?.isValid == true) "SPEC VALID" else "CHECK"} • Atlas ${record.textureWidthPx}×${record.textureHeightPx} (${record.mipmapLevels} mips)",
                        style = MaterialTheme.typography.labelLarge,
                        color = DxrCyan,
                    )
                    Text(
                        text = "Coords: ${record.coordinateSystem} • Confidence: ${(record.overallConfidence * 100).toInt()}% • ${File(glbPath).name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (record.unobservedRegions.isNotEmpty()) {
                        Text(
                            text = "Estimated: ${record.unobservedRegions.joinToString()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrWarning,
                        )
                    }
                }
            }
        }
    }
}

private fun studio.dxr.animation.d3.Mat4.projectPoint(p: Vec3): Vec3? {
    val cx = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12]
    val cy = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13]
    val cz = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
    val cw = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
    if (!cw.isFinite() || cw <= 0.01f) return null
    return Vec3(cx / cw, cy / cw, cz / cw)
}
