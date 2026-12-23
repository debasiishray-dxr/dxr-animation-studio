package studio.dxr.animation.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.DepthPlaneCategory
import studio.dxr.animation.animation.DxrCamera
import studio.dxr.animation.animation.DxrCameraMotionPreset
import studio.dxr.animation.animation.DxrCameraPreset
import studio.dxr.animation.animation.DxrDepthPlane
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import kotlin.math.roundToInt

@Composable
fun DepthPlanesInspectorPanel(
    scene: SceneData,
    selectedPlaneId: String,
    selectedLayer: SceneLayer?,
    showDepthPreview: Boolean,
    onToggleDepthPreview: () -> Unit,
    onToggleDepthEnabled: () -> Unit,
    onSelectPlane: (String) -> Unit,
    onCreatePlane: (String, DepthPlaneCategory, Float) -> Unit,
    onRenamePlane: (String, String) -> Unit,
    onDeletePlane: (String) -> Unit,
    onUpdatePlaneLive: (String, DxrDepthPlane.() -> DxrDepthPlane) -> Unit,
    onTogglePlaneVisibility: (String) -> Unit,
    onTogglePlaneLock: (String) -> Unit,
    onMoveLayerToPlane: (String, String) -> Unit,
    onAutoSeparateDepth: () -> Unit,
    onBeginTransform: () -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onEndTransform: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val planesFrontToBack = remember(scene.depthPlanes) {
        scene.depthPlanes.sortedWith(compareByDescending<DxrDepthPlane> { it.baseDepthZ }.thenByDescending { it.sortOrder })
    }
    val selectedPlane = remember(selectedPlaneId, scene.depthPlanes) {
        scene.depthPlanes.firstOrNull { it.id == selectedPlaneId } ?: planesFrontToBack.firstOrNull()
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DxrDepthPlane?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Quick depth mode actions
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PanelActionChip("+ Plane", Icons.Rounded.Add, DxrMagenta, { showCreateDialog = true }, "planes_add_button")
            PanelActionChip(
                label = if (showDepthPreview) "Preview ON" else "Preview",
                icon = Icons.Rounded.Layers,
                accent = if (showDepthPreview) DxrWarning else DxrCyan,
                onClick = onToggleDepthPreview,
                tag = "planes_preview_toggle",
            )
            PanelActionChip("Separate Rig", Icons.Rounded.AutoAwesome, DxrPurple, onAutoSeparateDepth, "planes_separate_rig")
        }

        // Depth master switch
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("2.5D Depth Compositing", style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary)
                Text(
                    text = if (scene.depthEnabled) "Sorted by Z depth with perspective & parallax" else "Flat 2D mode (depth transforms disabled)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = scene.depthEnabled,
                onCheckedChange = { onToggleDepthEnabled() },
                colors = SwitchDefaults.colors(checkedThumbColor = DxrMagenta, checkedTrackColor = DxrMagenta.copy(alpha = 0.35f)),
                modifier = Modifier.testTag("planes_depth_enabled_switch"),
            )
        }

        // Depth plane stack (Foreground -> Midground -> Background)
        planesFrontToBack.forEach { plane ->
            val isSel = plane.id == selectedPlane?.id
            val count = scene.layers.count { it.planeId == plane.id }
            val accent = when (plane.category) {
                DepthPlaneCategory.FOREGROUND -> DxrRed
                DepthPlaneCategory.MIDGROUND -> DxrPurple
                DepthPlaneCategory.BACKGROUND -> DxrCyan
                DepthPlaneCategory.CUSTOM -> DxrWarning
            }
            Surface(
                onClick = { onSelectPlane(plane.id) },
                shape = RoundedCornerShape(10.dp),
                color = if (isSel) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, if (isSel) accent else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().testTag("depth_plane_row_${plane.id}"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(plane.name, style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "Z:${plane.baseDepthZ.roundToInt()} • ${(plane.parallaxMultiplier * 100).roundToInt()}% par • $count obj",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                        )
                    }
                    IconButton(onClick = { onTogglePlaneVisibility(plane.id) }) {
                        Icon(
                            imageVector = if (plane.isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle plane visibility",
                            tint = if (plane.isVisible) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = { onTogglePlaneLock(plane.id) }) {
                        Icon(
                            imageVector = if (plane.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = "Toggle plane lock",
                            tint = if (plane.isLocked) DxrWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Selected plane inspector sliders
        if (selectedPlane != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Plane: ${selectedPlane.name}",
                            style = MaterialTheme.typography.titleMedium,
                            color = DxrMagenta,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row {
                            IconButton(onClick = { renameTarget = selectedPlane }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename plane", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { onDeletePlane(selectedPlane.id) },
                                enabled = scene.depthPlanes.size > 1,
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete plane", tint = DxrError, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    PanelSlider(
                        label = "Plane Depth Z",
                        value = selectedPlane.baseDepthZ,
                        valueRange = -1200f..600f,
                        valueText = "${selectedPlane.baseDepthZ.roundToInt()}",
                        accent = DxrMagenta,
                        onChange = { v ->
                            onBeginTransform()
                            onUpdatePlaneLive(selectedPlane.id) { copy(baseDepthZ = v) }
                        },
                        onFinished = { onEndTransform("Adjust plane depth") },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PanelSlider(
                            label = "Opacity",
                            value = selectedPlane.opacity,
                            valueRange = 0f..1f,
                            valueText = "${(selectedPlane.opacity * 100).roundToInt()}%",
                            accent = DxrCyan,
                            onChange = { v ->
                                onBeginTransform()
                                onUpdatePlaneLive(selectedPlane.id) { copy(opacity = v) }
                            },
                            onFinished = { onEndTransform("Adjust plane opacity") },
                            modifier = Modifier.weight(1f),
                        )
                        PanelSlider(
                            label = "Parallax",
                            value = selectedPlane.parallaxMultiplier,
                            valueRange = 0f..2.2f,
                            valueText = "%.2f×".format(selectedPlane.parallaxMultiplier),
                            accent = DxrWarning,
                            onChange = { v ->
                                onBeginTransform()
                                onUpdatePlaneLive(selectedPlane.id) { copy(parallaxMultiplier = v) }
                            },
                            onFinished = { onEndTransform("Adjust plane parallax") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Active object depth plane assignment & individual Z offset
        if (selectedLayer != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Object: ${selectedLayer.name}", style = MaterialTheme.typography.labelLarge, color = DxrCyan)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        planesFrontToBack.forEach { plane ->
                            PanelChip(plane.name, selectedLayer.planeId == plane.id, DxrMagenta) {
                                onMoveLayerToPlane(selectedLayer.id, plane.id)
                            }
                        }
                    }
                    PanelSlider(
                        label = "Object Z Offset",
                        value = selectedLayer.depthOffset,
                        valueRange = -400f..400f,
                        valueText = "${selectedLayer.depthOffset.roundToInt()}",
                        accent = DxrCyan,
                        onChange = { v ->
                            onBeginTransform()
                            onTransformLayer(selectedLayer.id) { copy(depthOffset = v) }
                        },
                        onFinished = { onEndTransform("Adjust object Z depth") },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("Depth Plane") }
        var category by remember { mutableStateOf(DepthPlaneCategory.CUSTOM) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Create Depth Plane") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text("Plane name") },
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DepthPlaneCategory.entries.forEach { cat ->
                            PanelChip(cat.label, category == cat, DxrMagenta) { category = cat }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val defaultZ = when (category) {
                            DepthPlaneCategory.BACKGROUND -> -650f
                            DepthPlaneCategory.MIDGROUND -> 0f
                            DepthPlaneCategory.FOREGROUND -> 320f
                            DepthPlaneCategory.CUSTOM -> 120f
                        }
                        onCreatePlane(name, category, defaultZ)
                        showCreateDialog = false
                    },
                ) { Text("Create") }
            },
        )
    }

    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Rename Depth Plane") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Plane name") },
                )
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    onRenamePlane(target.id, text)
                    renameTarget = null
                }) { Text("Save") }
            },
        )
    }
}

@Composable
fun Camera25DPanel(
    camera: DxrCamera,
    cameraKeyframeCount: Int,
    onUpdateCameraLive: (DxrCamera.() -> DxrCamera) -> Unit,
    onBeginGesture: () -> Unit,
    onEndGesture: (String) -> Unit,
    onApplyPreset: (DxrCameraPreset) -> Unit,
    onApplyMotionPreset: (DxrCameraMotionPreset) -> Unit,
    onResetCamera: () -> Unit,
    onCenterScene: () -> Unit,
    onFitScene: () -> Unit,
    onClearCameraKeyframes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Camera utility actions
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PanelActionChip("Reset", Icons.Rounded.RestartAlt, DxrCyan, onResetCamera, "camera_reset_button")
            PanelActionChip("Center", Icons.Rounded.CenterFocusStrong, DxrPurple, onCenterScene, "camera_center_button")
            PanelActionChip("Fit Scene", Icons.Rounded.FitScreen, DxrMagenta, onFitScene, "camera_fit_button")
        }

        // Static camera pose presets
        Text("Camera Presets", style = MaterialTheme.typography.labelSmall, color = DxrCyan)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DxrCameraPreset.entries.forEach { preset ->
                PanelChip(preset.label, false, DxrCyan, tag = "camera_preset_${preset.name.lowercase()}") {
                    onApplyPreset(preset)
                }
            }
        }

        // Transform controls
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelSlider("Pan X", camera.posX, -1000f..1000f, "${camera.posX.roundToInt()}", DxrCyan,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(posX = v) } },
                onFinished = { onEndGesture("Pan camera X") }, modifier = Modifier.weight(1f))
            PanelSlider("Pan Y", camera.posY, -1000f..1000f, "${camera.posY.roundToInt()}", DxrCyan,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(posY = v) } },
                onFinished = { onEndGesture("Pan camera Y") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelSlider("Zoom", camera.zoom, 0.3f..3.5f, "%.2f×".format(camera.zoom), DxrRed,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(zoom = v) } },
                onFinished = { onEndGesture("Zoom camera") }, modifier = Modifier.weight(1f))
            PanelSlider("Rotation", camera.rotationDeg, -45f..45f, "${camera.rotationDeg.roundToInt()}°", DxrMagenta,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(rotationDeg = v) } },
                onFinished = { onEndGesture("Rotate camera") }, modifier = Modifier.weight(1f))
        }

        // Perspective & depth controls
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelSlider("Cam Z", camera.posZ, -600f..400f, "${camera.posZ.roundToInt()}", DxrPurple,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(posZ = v) } },
                onFinished = { onEndGesture("Camera distance") }, modifier = Modifier.weight(1f))
            PanelSlider("Focal Dist", camera.focalDistance, 300f..2500f, "${camera.focalDistance.roundToInt()}", DxrPurple,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(focalDistance = v) } },
                onFinished = { onEndGesture("Focal distance") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelSlider("Perspective", camera.perspectiveStrength, 0f..1.5f, "${(camera.perspectiveStrength * 100).roundToInt()}%", DxrMagenta,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(perspectiveStrength = v) } },
                onFinished = { onEndGesture("Perspective strength") }, modifier = Modifier.weight(1f))
            PanelSlider("Parallax", camera.parallaxStrength, 0f..2.0f, "${(camera.parallaxStrength * 100).roundToInt()}%", DxrWarning,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(parallaxStrength = v) } },
                onFinished = { onEndGesture("Parallax strength") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelSlider("Offset X", camera.manualParallaxOffsetX, -400f..400f, "${camera.manualParallaxOffsetX.roundToInt()}", DxrWarning,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(manualParallaxOffsetX = v) } },
                onFinished = { onEndGesture("Parallax offset X") }, modifier = Modifier.weight(1f))
            PanelSlider("Offset Y", camera.manualParallaxOffsetY, -400f..400f, "${camera.manualParallaxOffsetY.roundToInt()}", DxrWarning,
                onChange = { v -> onBeginGesture(); onUpdateCameraLive { copy(manualParallaxOffsetY = v) } },
                onFinished = { onEndGesture("Parallax offset Y") }, modifier = Modifier.weight(1f))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Scale Objects With Depth", style = MaterialTheme.typography.labelLarge, color = DxrInkPrimary)
            Switch(
                checked = camera.scaleWithDepth,
                onCheckedChange = { checked ->
                    onBeginGesture()
                    onUpdateCameraLive { copy(scaleWithDepth = checked) }
                    onEndGesture("Toggle depth scaling")
                },
                colors = SwitchDefaults.colors(checkedThumbColor = DxrCyan, checkedTrackColor = DxrCyan.copy(alpha = 0.35f)),
            )
        }

        // Editable camera motion presets (generate real CameraKeyframes)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Motion Presets (Generates Keyframes • $cameraKeyframeCount keys)", style = MaterialTheme.typography.labelSmall, color = DxrMagenta)
            if (cameraKeyframeCount > 0) {
                TextButton(onClick = onClearCameraKeyframes) {
                    Text("Clear", color = DxrError, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DxrCameraMotionPreset.entries.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { preset ->
                        Surface(
                            onClick = { onApplyMotionPreset(preset) },
                            shape = RoundedCornerShape(9.dp),
                            color = DxrMagenta.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, DxrMagenta.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .height(38.dp)
                                .testTag("motion_preset_${preset.name.lowercase()}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            ) {
                                Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = DxrMagenta, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(preset.label, style = MaterialTheme.typography.labelSmall, color = DxrInkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PanelActionChip(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = Modifier.minimumInteractiveComponentSize().height(36.dp).testTag(tag),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp)) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun PanelChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .let { if (tag != null) it.testTag(tag) else it },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PanelSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    accent: Color,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.height(30.dp),
        )
    }
}
