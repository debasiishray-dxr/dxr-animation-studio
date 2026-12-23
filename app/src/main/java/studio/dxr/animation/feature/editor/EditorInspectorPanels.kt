package studio.dxr.animation.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.CameraAnimatableProperty
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.PlaybackState
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.animation.Transform2DMath
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.core.TimelineChannelMode
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrError
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import kotlin.math.roundToInt

@Composable
fun LayersInspectorPanel(
    scene: SceneData,
    selectedLayerId: String?,
    imageAssets: List<AssetReference>,
    onSelectLayer: (String) -> Unit,
    onImportImage: () -> Unit,
    onAddBlankLayer: () -> Unit,
    onCreatePuppet: () -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onRenameLayer: (String, String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onReorderLayer: (String, Int) -> Unit,
    onAssignParent: (String, String?) -> Unit,
    onAssignAsset: (String, AssetReference) -> Unit,
    onBeginTransform: () -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onEndTransform: (String) -> Unit,
    showDepthControls: Boolean = false,
    onMoveLayerToPlane: (String, String) -> Unit = { _, _ -> },
    onAssignBlendMode: (String, DxrBlendMode) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val layersDesc = remember(scene.layers) { Transform2DMath.sortedByZOrder(scene.layers).asReversed() }
    val selected = remember(selectedLayerId, scene.layers) { scene.layers.firstOrNull { it.id == selectedLayerId } }
    var renameTarget by remember { mutableStateOf<SceneLayer?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Quick creation bar
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CompactActionChip("Import Img", Icons.Rounded.AddPhotoAlternate, DxrRed, onImportImage, "layers_import_image")
            CompactActionChip("+ Layer", Icons.Rounded.Add, DxrCyan, onAddBlankLayer, "layers_add_blank")
            CompactActionChip("+ Puppet", Icons.Rounded.AccessibilityNew, DxrMagenta, onCreatePuppet, "layers_create_puppet")
        }

        if (layersDesc.isEmpty()) {
            Text(
                text = "No layers yet. Import a PNG/JPEG/WebP image or add the 21-part puppet hierarchy.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            layersDesc.forEach { layer ->
                val isSel = layer.id == selectedLayerId
                val parentName = layer.parentId?.let { pid -> scene.layers.firstOrNull { it.id == pid }?.name }
                Surface(
                    onClick = { onSelectLayer(layer.id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (isSel) DxrCyan else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().testTag("layer_row_${layer.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = layer.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = DxrInkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(layer.puppetPart?.label ?: layer.layerType.label)
                                    if (parentName != null) append(" • parent: $parentName")
                                    if (layer.assetId != null) append(" • img")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onReorderLayer(layer.id, +1) }) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move layer up", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { onReorderLayer(layer.id, -1) }) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move layer down", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { onToggleVisibility(layer.id) }) {
                            Icon(
                                imageVector = if (layer.isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "Toggle visibility",
                                tint = if (layer.isVisible) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = { onToggleLock(layer.id) }) {
                            Icon(
                                imageVector = if (layer.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = "Toggle lock",
                                tint = if (layer.isLocked) DxrWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        // Selected layer inspector controls
        if (selected != null) {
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
                        Text("Layer: ${selected.name}", style = MaterialTheme.typography.titleMedium, color = DxrCyan, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Row {
                            IconButton(onClick = { renameTarget = selected }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename layer", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDuplicateLayer(selected.id) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate layer", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDeleteLayer(selected.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete layer", tint = DxrError, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // Opacity slider
                    LabeledSlider(
                        label = "Opacity",
                        value = selected.opacity,
                        valueRange = 0f..1f,
                        valueText = "${(selected.opacity * 100).roundToInt()}%",
                        onChange = { v ->
                            onBeginTransform()
                            onTransformLayer(selected.id) { copy(opacity = v) }
                        },
                        onFinished = { onEndTransform("Change opacity") },
                    )

                    // Pivot sliders
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LabeledSlider(
                            label = "Pivot X",
                            value = selected.pivotX,
                            valueRange = 0f..1f,
                            valueText = "%.2f".format(selected.pivotX),
                            onChange = { v ->
                                onBeginTransform()
                                onTransformLayer(selected.id) { copy(pivotX = v) }
                            },
                            onFinished = { onEndTransform("Move pivot") },
                            modifier = Modifier.weight(1f),
                        )
                        LabeledSlider(
                            label = "Pivot Y",
                            value = selected.pivotY,
                            valueRange = 0f..1f,
                            valueText = "%.2f".format(selected.pivotY),
                            onChange = { v ->
                                onBeginTransform()
                                onTransformLayer(selected.id) { copy(pivotY = v) }
                            },
                            onFinished = { onEndTransform("Move pivot") },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Assign imported image asset manually
                    if (imageAssets.isNotEmpty()) {
                        Text("Assign Image Asset", style = MaterialTheme.typography.labelSmall, color = DxrMagenta)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            imageAssets.filter { it.assetType == AssetType.IMAGE }.forEach { asset ->
                                val assigned = selected.assetId == asset.id
                                MiniChip(asset.displayName.take(14), assigned, DxrMagenta) {
                                    onAssignAsset(selected.id, asset)
                                }
                            }
                        }
                    }

                    // Parent hierarchy assignment (cycle prevention enforced in ViewModel)
                    Text("Parent Layer", style = MaterialTheme.typography.labelSmall, color = DxrCyan)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MiniChip("None", selected.parentId == null, DxrCyan) {
                            onAssignParent(selected.id, null)
                        }
                        scene.layers.filter { it.id != selected.id }.forEach { candidate ->
                            MiniChip(candidate.name.take(12), selected.parentId == candidate.id, DxrCyan) {
                                onAssignParent(selected.id, candidate.id)
                            }
                        }
                    }

                    if (showDepthControls) {
                        Text("Depth Plane & Z Offset", style = MaterialTheme.typography.labelSmall, color = DxrMagenta)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            scene.depthPlanes.sortedByDescending { it.baseDepthZ }.forEach { plane ->
                                MiniChip(plane.name, selected.planeId == plane.id, DxrMagenta) {
                                    onMoveLayerToPlane(selected.id, plane.id)
                                }
                            }
                        }
                        LabeledSlider(
                            label = "Z Offset",
                            value = selected.depthOffset,
                            valueRange = -400f..400f,
                            valueText = "${selected.depthOffset.roundToInt()}",
                            accent = DxrMagenta,
                            onChange = { v ->
                                onBeginTransform()
                                onTransformLayer(selected.id) { copy(depthOffset = v) }
                            },
                            onFinished = { onEndTransform("Adjust Z depth") },
                        )
                        Text("Blend Mode", style = MaterialTheme.typography.labelSmall, color = DxrPurple)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DxrBlendMode.entries.forEach { mode ->
                                MiniChip(mode.label, selected.blendMode == mode, DxrPurple) {
                                    onAssignBlendMode(selected.id, mode)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Rename Layer") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Layer name") },
                )
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameLayer(target.id, text)
                        renameTarget = null
                    },
                ) { Text("Save") }
            },
        )
    }
}

@Composable
fun PuppetControlsPanel(
    scene: SceneData,
    selectedLayer: SceneLayer?,
    selectedPart: CharacterRigPart,
    pivotEditMode: Boolean,
    onSelectPart: (CharacterRigPart) -> Unit,
    onTogglePivotMode: () -> Unit,
    onResetTransform: (String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onBeginTransform: () -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onEndTransform: (String) -> Unit,
    onSetExpression: (FacialExpressionState) -> Unit,
    onSetMouth: (MouthState) -> Unit,
    onCreatePuppet: () -> Unit,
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
        // Selectable character parts
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (scene.layers.none { it.puppetPart != null }) {
                CompactActionChip("Build Puppet", Icons.Rounded.AccessibilityNew, DxrMagenta, onCreatePuppet, "puppet_build_button")
            }
            CharacterRigPart.entries.forEach { part ->
                MiniChip(part.label, part == selectedPart, DxrMagenta) { onSelectPart(part) }
            }
        }

        if (selectedLayer != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Active: ${selectedLayer.name}",
                    style = MaterialTheme.typography.titleMedium,
                    color = DxrInkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MiniChip(if (pivotEditMode) "Pivot ON" else "Pivot", pivotEditMode, DxrWarning, onClick = onTogglePivotMode)
                    IconButton(onClick = { onToggleVisibility(selectedLayer.id) }) {
                        Icon(if (selectedLayer.isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = "Visibility", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onToggleLock(selectedLayer.id) }) {
                        Icon(if (selectedLayer.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, contentDescription = "Lock", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onResetTransform(selectedLayer.id) }) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset transform", modifier = Modifier.size(18.dp))
                    }
                }
            }

            LabeledSlider(
                label = "Rotation",
                value = selectedLayer.rotationDeg,
                valueRange = -180f..180f,
                valueText = "${selectedLayer.rotationDeg.roundToInt()}°",
                accent = DxrRed,
                onChange = { v ->
                    onBeginTransform()
                    onTransformLayer(selectedLayer.id) { copy(rotationDeg = v) }
                },
                onFinished = { onEndTransform("Rotate layer") },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledSlider(
                    label = "Scale X",
                    value = selectedLayer.scaleX,
                    valueRange = 0.2f..3.0f,
                    valueText = "%.2f×".format(selectedLayer.scaleX),
                    accent = DxrCyan,
                    onChange = { v ->
                        onBeginTransform()
                        onTransformLayer(selectedLayer.id) { copy(scaleX = v) }
                    },
                    onFinished = { onEndTransform("Scale layer") },
                    modifier = Modifier.weight(1f),
                )
                LabeledSlider(
                    label = "Scale Y",
                    value = selectedLayer.scaleY,
                    valueRange = 0.2f..3.0f,
                    valueText = "%.2f×".format(selectedLayer.scaleY),
                    accent = DxrCyan,
                    onChange = { v ->
                        onBeginTransform()
                        onTransformLayer(selectedLayer.id) { copy(scaleY = v) }
                    },
                    onFinished = { onEndTransform("Scale layer") },
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Text(
                text = "Tap a layer or build the puppet skeleton to adjust rotation, scale, and pivots.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Facial expression variant foundation
        Text("Facial Expression (layer-swap foundation)", style = MaterialTheme.typography.labelSmall, color = DxrCyan)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FacialExpressionState.entries.forEach { state ->
                MiniChip(state.label, scene.activeExpression == state, DxrCyan) { onSetExpression(state) }
            }
        }

        Text("Mouth State (layer-swap foundation)", style = MaterialTheme.typography.labelSmall, color = DxrPurple)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MouthState.entries.forEach { state ->
                MiniChip(state.label, scene.activeMouth == state, DxrPurple) { onSetMouth(state) }
            }
        }
    }
}

@Composable
fun KeyframeTimelinePanel(
    scene: SceneData,
    timeline: TimelineState,
    selectedLayer: SceneLayer?,
    selectedProperty: AnimatableProperty,
    selectedKeyframeId: String?,
    activeInterpolation: InterpolationMode,
    effectiveEndFrame: Int,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onToggleLoop: () -> Unit,
    onSeekFrame: (Int) -> Unit,
    onZoomChange: (Float) -> Unit,
    onSelectProperty: (AnimatableProperty) -> Unit,
    onSelectKeyframe: (String?) -> Unit,
    onInsertKeyframe: () -> Unit,
    onDeleteKeyframe: () -> Unit,
    onDuplicateKeyframe: () -> Unit,
    onSelectInterpolation: (InterpolationMode) -> Unit,
    timelineChannelMode: TimelineChannelMode = TimelineChannelMode.OBJECT,
    selectedCameraProperty: CameraAnimatableProperty = CameraAnimatableProperty.ZOOM,
    selectedCameraKeyframeId: String? = null,
    showCameraChannelToggle: Boolean = false,
    onSelectChannelMode: (TimelineChannelMode) -> Unit = {},
    onSelectCameraProperty: (CameraAnimatableProperty) -> Unit = {},
    onSelectCameraKeyframe: (String?) -> Unit = {},
    onInsertCameraKeyframe: () -> Unit = {},
    onDeleteCameraKeyframe: () -> Unit = {},
    onDuplicateCameraKeyframe: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var rulerWidthPx by remember { mutableFloatStateOf(1f) }
    val progress = TimelineMath.frameProgress(timeline.currentFrame, timeline.totalFrames)
    val isCameraMode = timelineChannelMode == TimelineChannelMode.CAMERA
    val layerKeys = remember(scene.keyframes, selectedLayer) {
        if (selectedLayer == null) scene.keyframes else scene.keyframes.filter { it.layerId == selectedLayer.id }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Transport controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onSeekFrame(timeline.currentFrame - 1) }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous frame", modifier = Modifier.size(18.dp))
                }
                if (timeline.playbackState == PlaybackState.PLAYING) {
                    IconButton(onClick = onPause, modifier = Modifier.testTag("timeline_pause_button")) {
                        Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = DxrRed)
                    }
                } else {
                    IconButton(onClick = onPlay, modifier = Modifier.testTag("timeline_play_button")) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = DxrRed)
                    }
                }
                IconButton(onClick = onStop, modifier = Modifier.testTag("timeline_stop_button")) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = DxrInkPrimary)
                }
                IconButton(onClick = { onSeekFrame(timeline.currentFrame + 1) }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next frame", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onToggleLoop) {
                    Icon(
                        imageVector = Icons.Rounded.Repeat,
                        contentDescription = "Loop playback",
                        tint = if (scene.loopPlayback) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = "${timeline.timecode} • F${timeline.currentFrame}/$effectiveEndFrame • ${timeline.fps}fps",
                    style = MaterialTheme.typography.labelSmall,
                    color = DxrCyan,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }

        // Scrubbable ruler
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .onSizeChanged { rulerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(timeline.totalFrames) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / rulerWidthPx).coerceIn(0f, 1f)
                        onSeekFrame((frac * (timeline.totalFrames - 1)).roundToInt())
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val ticks = (16 * timeline.zoom).toInt().coerceIn(8, 48)
                for (i in 0..ticks) {
                    val x = size.width * (i / ticks.toFloat())
                    val major = i % 4 == 0
                    drawLine(
                        color = if (major) Color.White.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.16f),
                        start = Offset(x, size.height),
                        end = Offset(x, if (major) 4f else size.height * 0.5f),
                        strokeWidth = 1f,
                    )
                }
                // Keyframe diamonds on ruler for active channel
                if (isCameraMode) {
                    scene.cameraKeyframes.forEach { kf ->
                        val kx = size.width * TimelineMath.frameProgress(kf.frame, timeline.totalFrames)
                        val selected = kf.id == selectedCameraKeyframeId
                        drawCircle(
                            color = if (selected) DxrWarning else DxrCyan,
                            radius = if (selected) 6.dp.toPx() else 4.dp.toPx(),
                            center = Offset(kx, size.height / 2f),
                        )
                    }
                } else {
                    layerKeys.forEach { kf ->
                        val kx = size.width * TimelineMath.frameProgress(kf.frame, timeline.totalFrames)
                        val selected = kf.id == selectedKeyframeId
                        drawCircle(
                            color = if (selected) DxrWarning else DxrMagenta,
                            radius = if (selected) 6.dp.toPx() else 4.dp.toPx(),
                            center = Offset(kx, size.height / 2f),
                        )
                    }
                }
                val px = size.width * progress
                drawLine(DxrRed, Offset(px, 0f), Offset(px, size.height), strokeWidth = 2.5f)
            }
        }

        // Channel switcher (Object vs Camera), keyframe insertion/edit actions & zoom
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showCameraChannelToggle || scene.cameraKeyframes.isNotEmpty()) {
                TimelineChannelMode.entries.forEach { ch ->
                    MiniChip(
                        label = ch.label,
                        selected = ch == timelineChannelMode,
                        accent = if (ch == TimelineChannelMode.CAMERA) DxrCyan else DxrMagenta,
                        tag = "timeline_channel_${ch.name.lowercase()}",
                    ) {
                        onSelectChannelMode(ch)
                    }
                }
            }
            if (isCameraMode) {
                CompactActionChip("+ Cam Key", Icons.Rounded.Diamond, DxrCyan, onInsertCameraKeyframe, "timeline_add_camera_keyframe")
                if (selectedCameraKeyframeId != null) {
                    CompactActionChip("Duplicate", Icons.Rounded.ContentCopy, DxrCyan, onDuplicateCameraKeyframe, "timeline_dup_camera_keyframe")
                    CompactActionChip("Delete", Icons.Rounded.DeleteOutline, DxrError, onDeleteCameraKeyframe, "timeline_del_camera_keyframe")
                }
            } else {
                CompactActionChip("+ Key", Icons.Rounded.Diamond, DxrRed, onInsertKeyframe, "timeline_add_keyframe")
                if (selectedKeyframeId != null) {
                    CompactActionChip("Duplicate", Icons.Rounded.ContentCopy, DxrCyan, onDuplicateKeyframe, "timeline_dup_keyframe")
                    CompactActionChip("Delete", Icons.Rounded.DeleteOutline, DxrError, onDeleteKeyframe, "timeline_del_keyframe")
                }
            }
            Spacer(Modifier.width(4.dp))
            Box(modifier = Modifier.width(86.dp)) {
                Slider(
                    value = timeline.zoom,
                    onValueChange = onZoomChange,
                    valueRange = 0.5f..3.0f,
                    colors = SliderDefaults.colors(thumbColor = DxrCyan, activeTrackColor = DxrCyan),
                )
            }
        }

        // Property & interpolation pickers
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isCameraMode) {
                CameraAnimatableProperty.entries.forEach { prop ->
                    MiniChip(prop.label, prop == selectedCameraProperty, DxrCyan) { onSelectCameraProperty(prop) }
                }
            } else {
                AnimatableProperty.entries.forEach { prop ->
                    MiniChip(prop.label, prop == selectedProperty, DxrMagenta) { onSelectProperty(prop) }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            InterpolationMode.entries.forEach { mode ->
                MiniChip(mode.label, mode == activeInterpolation, DxrCyan) { onSelectInterpolation(mode) }
            }
        }

        // Keyframe track rows for active channel
        if (isCameraMode) {
            val camGrouped = remember(scene.cameraKeyframes) { scene.cameraKeyframes.groupBy { it.property } }
            if (camGrouped.isEmpty()) {
                Text(
                    text = "No camera keyframes yet. Adjust camera or pick a Motion Preset in the Camera tab, or tap + Cam Key.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                camGrouped.forEach { (prop, keys) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = prop.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrCyan,
                            modifier = Modifier.width(74.dp),
                            maxLines = 1,
                        )
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            keys.sortedBy { it.frame }.forEach { kf ->
                                val isSel = kf.id == selectedCameraKeyframeId
                                Surface(
                                    onClick = { onSelectCameraKeyframe(kf.id) },
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isSel) DxrWarning.copy(alpha = 0.25f) else DxrCyan.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, if (isSel) DxrWarning else DxrCyan),
                                ) {
                                    Text(
                                        text = "F${kf.frame} (${kf.interpolation.label.take(3)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DxrInkPrimary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val grouped = remember(layerKeys) { layerKeys.groupBy { it.property } }
            if (grouped.isEmpty()) {
                Text(
                    text = "No keyframes yet. Move a layer, adjust Z depth, or rotate a joint, then tap + Key.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                grouped.forEach { (prop, keys) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = prop.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrInkPrimary,
                            modifier = Modifier.width(74.dp),
                            maxLines = 1,
                        )
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            keys.sortedBy { it.frame }.forEach { kf ->
                                val isSel = kf.id == selectedKeyframeId
                                Surface(
                                    onClick = { onSelectKeyframe(kf.id) },
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isSel) DxrWarning.copy(alpha = 0.25f) else DxrMagenta.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, if (isSel) DxrWarning else DxrMagenta),
                                ) {
                                    Text(
                                        text = "F${kf.frame} (${kf.interpolation.label.take(3)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DxrInkPrimary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary)
        }
    }
}

@Composable
private fun MiniChip(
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
private fun LabeledSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    accent: Color = DxrCyan,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = accent)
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
