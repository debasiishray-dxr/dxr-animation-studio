package studio.dxr.animation.feature.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import studio.dxr.animation.animation.EditorTool
import studio.dxr.animation.animation.PlaybackState
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.animation.TrackType
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.FacialExpression
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.StudioUiState
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.rendering.FilamentEvaluationNotes
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.ui.DxrBadgePill
import studio.dxr.animation.ui.DxrGradientButton

@Composable
fun AnimationEditorScreen(
    state: StudioUiState,
    onCreateProject: () -> Unit,
    onSwitchMode: (WorkspaceMode) -> Unit,
    onSelectTool: (EditorTool) -> Unit,
    onSelectRigPart: (CharacterRigPart) -> Unit,
    onSelectExpression: (FacialExpression) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleBackdrop: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetZoom: () -> Unit,
    onToggleRigPanel: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onSeekFrame: (Int) -> Unit,
    onTimelineZoom: (Float) -> Unit,
    onSelectTrack: (String) -> Unit,
    onToggleKeyframe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val project = state.activeProject
    if (project == null) {
        EmptyEditorState(onCreateProject = onCreateProject, modifier = modifier)
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isWide = maxWidth >= 700.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Editor Control Bar
            EditorTopBar(
                project = project,
                showGrid = state.showGrid,
                showDarkBackdrop = state.showDarkBackdrop,
                showRigPanel = state.showRigPanel,
                viewportZoom = state.viewportZoom,
                onSwitchMode = onSwitchMode,
                onToggleGrid = onToggleGrid,
                onToggleBackdrop = onToggleBackdrop,
                onZoomIn = onZoomIn,
                onZoomOut = onZoomOut,
                onResetZoom = onResetZoom,
                onToggleRigPanel = onToggleRigPanel,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Main middle workspace: Tool Rail + Viewport + Character Rig Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                ToolRail(
                    selectedTool = state.selectedTool,
                    onSelectTool = onSelectTool,
                )

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    ViewportArea(
                        project = project,
                        selectedTool = state.selectedTool,
                        selectedRigPart = state.selectedRigPart,
                        selectedExpression = state.selectedExpression,
                        showGrid = state.showGrid,
                        showDarkBackdrop = state.showDarkBackdrop,
                        zoom = state.viewportZoom,
                        currentFrame = state.timeline.currentFrame,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isWide) {
                        AnimatedVisibility(visible = state.showRigPanel) {
                            CompactRigControlsStrip(
                                selectedPart = state.selectedRigPart,
                                selectedExpression = state.selectedExpression,
                                onSelectPart = onSelectRigPart,
                                onSelectExpression = onSelectExpression,
                            )
                        }
                    }
                }

                if (isWide && state.showRigPanel) {
                    HorizontalRigSidebar(
                        selectedPart = state.selectedRigPart,
                        selectedExpression = state.selectedExpression,
                        onSelectPart = onSelectRigPart,
                        onSelectExpression = onSelectExpression,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Bottom Timeline Foundation Panel
            TimelinePanel(
                timeline = state.timeline,
                onPlay = onPlay,
                onPause = onPause,
                onStop = onStop,
                onSeekFrame = onSeekFrame,
                onZoomChange = onTimelineZoom,
                onSelectTrack = onSelectTrack,
                onToggleKeyframe = onToggleKeyframe,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun EmptyEditorState(
    onCreateProject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MovieCreation,
                    contentDescription = null,
                    tint = DxrRed,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = "Animation Editor",
                    style = MaterialTheme.typography.headlineMedium,
                    color = DxrInkPrimary,
                )
                Text(
                    text = stringResource(R.string.editor_no_active_project),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                DxrGradientButton(
                    text = stringResource(R.string.home_new_project),
                    icon = Icons.Rounded.Add,
                    onClick = onCreateProject,
                )
            }
        }
    }
}

@Composable
private fun EditorTopBar(
    project: DxrProject,
    showGrid: Boolean,
    showDarkBackdrop: Boolean,
    showRigPanel: Boolean,
    viewportZoom: Float,
    onSwitchMode: (WorkspaceMode) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleBackdrop: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetZoom: () -> Unit,
    onToggleRigPanel: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.padding(end = 6.dp)) {
            Text(
                text = project.name,
                style = MaterialTheme.typography.titleMedium,
                color = DxrInkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${project.resolutionLabel} • ${project.frameRate} fps",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Workspace mode switcher: 2D | 2.5D | 3D
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            WorkspaceMode.entries.forEach { mode ->
                val selected = mode == project.workspaceMode
                val accent = when (mode) {
                    WorkspaceMode.MODE_2D -> DxrRed
                    WorkspaceMode.MODE_2_5D -> DxrMagenta
                    WorkspaceMode.MODE_3D -> DxrCyan
                }
                Surface(
                    onClick = { onSwitchMode(mode) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, accent) else null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(36.dp)
                        .testTag("mode_switch_${mode.shortLabel}"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) {
                        Text(
                            text = mode.shortLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Viewport quick toggles
        IconButton(onClick = onToggleGrid, modifier = Modifier.testTag("viewport_grid_toggle")) {
            Icon(
                imageVector = Icons.Rounded.GridOn,
                contentDescription = stringResource(R.string.editor_grid),
                tint = if (showGrid) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onToggleBackdrop, modifier = Modifier.testTag("viewport_backdrop_toggle")) {
            Icon(
                imageVector = Icons.Rounded.Layers,
                contentDescription = stringResource(R.string.editor_background),
                tint = if (showDarkBackdrop) DxrInkPrimary else DxrMagenta,
            )
        }
        IconButton(onClick = onZoomOut) {
            Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out")
        }
        Text(
            text = "${(viewportZoom * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(onClick = onZoomIn) {
            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in")
        }
        IconButton(onClick = onResetZoom) {
            Icon(Icons.Rounded.FitScreen, contentDescription = stringResource(R.string.editor_fit))
        }
        IconButton(onClick = onToggleRigPanel) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = stringResource(R.string.editor_controls_label),
                tint = if (showRigPanel) DxrMagenta else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ToolRail(
    selectedTool: EditorTool,
    onSelectTool: (EditorTool) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(56.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .border(width = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        EditorTool.entries.forEach { tool ->
            val selected = tool == selectedTool
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onSelectTool(tool) }
                    .testTag("tool_${tool.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = toolIcon(tool),
                    contentDescription = tool.label,
                    tint = if (selected) DxrRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ViewportArea(
    project: DxrProject,
    selectedTool: EditorTool,
    selectedRigPart: CharacterRigPart,
    selectedExpression: FacialExpression,
    showGrid: Boolean,
    showDarkBackdrop: Boolean,
    zoom: Float,
    currentFrame: Int,
    modifier: Modifier = Modifier,
) {
    val bgBrush = if (showDarkBackdrop) {
        Brush.radialGradient(listOf(Color(0xFF161622), Color(0xFF07070A)))
    } else {
        Brush.radialGradient(listOf(Color(0xFF282838), Color(0xFF181822)))
    }

    val modeAccent = when (project.workspaceMode) {
        WorkspaceMode.MODE_2D -> DxrRed
        WorkspaceMode.MODE_2_5D -> DxrMagenta
        WorkspaceMode.MODE_3D -> DxrCyan
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(bgBrush),
        contentAlignment = Alignment.Center,
    ) {
        // Scaled studio stage canvas foundation
        val aspect = (project.widthPx.toFloat() / project.heightPx.coerceAtLeast(1).toFloat()).coerceIn(0.56f, 2.0f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (aspect >= 1f) 0.94f else 0.56f)
                    .fillMaxHeight(if (aspect >= 1f) 0.78f else 0.94f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0C0C12))
                    .border(1.5.dp, modeAccent.copy(alpha = 0.65f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (showGrid) {
                        val gridColor = when (project.workspaceMode) {
                            WorkspaceMode.MODE_2D -> Color.White.copy(alpha = 0.08f)
                            WorkspaceMode.MODE_2_5D -> DxrMagenta.copy(alpha = 0.14f)
                            WorkspaceMode.MODE_3D -> DxrCyan.copy(alpha = 0.16f)
                        }
                        val steps = 8
                        for (i in 1 until steps) {
                            val x = size.width * (i / steps.toFloat())
                            val y = size.height * (i / steps.toFloat())
                            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        }
                    }

                    // Mode-specific visual schematic
                    when (project.workspaceMode) {
                        WorkspaceMode.MODE_2D -> {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                            drawRect(
                                color = DxrRed.copy(alpha = 0.32f),
                                topLeft = Offset(size.width * 0.12f, size.height * 0.12f),
                                size = Size(size.width * 0.76f, size.height * 0.76f),
                                style = Stroke(width = 2f, pathEffect = dash),
                            )
                        }
                        WorkspaceMode.MODE_2_5D -> {
                            // 3 layered parallax planes
                            listOf(0.24f, 0.16f, 0.08f).forEachIndexed { idx, inset ->
                                drawRoundRect(
                                    color = DxrMagenta.copy(alpha = 0.2f + idx * 0.15f),
                                    topLeft = Offset(size.width * inset, size.height * inset * 0.85f),
                                    size = Size(size.width * (1 - inset * 2), size.height * (1 - inset * 1.7f)),
                                    style = Stroke(width = 2f),
                                )
                            }
                        }
                        WorkspaceMode.MODE_3D -> {
                            // Perspective ground horizon lines (Filament foundation preview)
                            val horizonY = size.height * 0.56f
                            val cx = size.width / 2f
                            drawLine(DxrCyan.copy(alpha = 0.35f), Offset(0f, horizonY), Offset(size.width, horizonY), strokeWidth = 2f)
                            for (i in -4..4) {
                                drawLine(
                                    color = DxrCyan.copy(alpha = 0.22f),
                                    start = Offset(cx + i * 24f, horizonY),
                                    end = Offset(cx + i * 110f, size.height),
                                    strokeWidth = 1.5f,
                                )
                            }
                            for (r in 1..4) {
                                val y = horizonY + (size.height - horizonY) * (r / 4f) * (r / 4f)
                                drawLine(DxrPurple.copy(alpha = 0.2f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                            }
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    DxrBadgePill(
                        text = "${project.workspaceMode.displayName} • Foundation",
                        accent = modeAccent,
                    )
                    Text(
                        text = if (project.workspaceMode == WorkspaceMode.MODE_3D) {
                            "${FilamentEvaluationNotes.CANDIDATE_NAME} (${FilamentEvaluationNotes.MODEL_FORMATS})"
                        } else {
                            "Tool: ${selectedTool.label}  •  Rig: ${selectedRigPart.label}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = DxrInkPrimary,
                    )
                    Text(
                        text = "Frame $currentFrame  •  Expression: ${selectedExpression.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Render evaluation & rigging backend arrive in later phases.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactRigControlsStrip(
    selectedPart: CharacterRigPart,
    selectedExpression: FacialExpression,
    onSelectPart: (CharacterRigPart) -> Unit,
    onSelectExpression: (FacialExpression) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .border(width = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "RIG:",
                style = MaterialTheme.typography.labelSmall,
                color = DxrMagenta,
            )
            CharacterRigPart.entries.forEach { part ->
                val selected = part == selectedPart
                Surface(
                    onClick = { onSelectPart(part) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (selected) DxrMagenta else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.minimumInteractiveComponentSize().height(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(
                            text = part.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "FACE:",
                style = MaterialTheme.typography.labelSmall,
                color = DxrCyan,
            )
            FacialExpression.entries.forEach { exp ->
                val selected = exp == selectedExpression
                Surface(
                    onClick = { onSelectExpression(exp) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) DxrCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (selected) DxrCyan else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.minimumInteractiveComponentSize().height(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(
                            text = exp.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalRigSidebar(
    selectedPart: CharacterRigPart,
    selectedExpression: FacialExpression,
    onSelectPart: (CharacterRigPart) -> Unit,
    onSelectExpression: (FacialExpression) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(192.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .border(width = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.editor_controls_label),
            style = MaterialTheme.typography.labelLarge,
            color = DxrMagenta,
        )
        CharacterRigPart.entries.forEach { part ->
            val selected = part == selectedPart
            Surface(
                onClick = { onSelectPart(part) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                border = if (selected) BorderStroke(1.dp, DxrMagenta) else null,
                modifier = Modifier.fillMaxWidth().height(38.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = part.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = part.group,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Expressions",
            style = MaterialTheme.typography.labelLarge,
            color = DxrCyan,
        )
        FacialExpression.entries.forEach { exp ->
            val selected = exp == selectedExpression
            Surface(
                onClick = { onSelectExpression(exp) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) DxrCyan.copy(alpha = 0.16f) else Color.Transparent,
                modifier = Modifier.fillMaxWidth().height(36.dp),
            ) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = exp.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelinePanel(
    timeline: TimelineState,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onSeekFrame: (Int) -> Unit,
    onZoomChange: (Float) -> Unit,
    onSelectTrack: (String) -> Unit,
    onToggleKeyframe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var rulerWidthPx by remember { mutableFloatStateOf(1f) }
    val progress = TimelineMath.frameProgress(timeline.currentFrame, timeline.totalFrames)

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .padding(bottom = 4.dp),
    ) {
        // Transport controls bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = "${timeline.timecode}  •  F${timeline.currentFrame}/${timeline.totalFrames - 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = DxrCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    onClick = onToggleKeyframe,
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, DxrRed),
                    modifier = Modifier.minimumInteractiveComponentSize().height(34.dp).testTag("timeline_keyframe_button"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Diamond,
                            contentDescription = "Add or remove keyframe",
                            tint = DxrRed,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Key", style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary)
                    }
                }

                Box(modifier = Modifier.width(68.dp)) {
                    Slider(
                        value = timeline.zoom,
                        onValueChange = onZoomChange,
                        valueRange = 0.5f..3.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = DxrCyan,
                            activeTrackColor = DxrCyan,
                        ),
                    )
                }
            }
        }

        // Scrubbable frame ruler + playhead indicator
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .padding(start = 104.dp, end = 12.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(4.dp))
                .onSizeChanged { rulerWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(timeline.totalFrames) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / rulerWidthPx).coerceIn(0f, 1f)
                        onSeekFrame((frac * (timeline.totalFrames - 1)).toInt())
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val ticks = (12 * timeline.zoom).toInt().coerceIn(8, 36)
                for (i in 0..ticks) {
                    val x = size.width * (i / ticks.toFloat())
                    val isMajor = i % 4 == 0
                    drawLine(
                        color = if (isMajor) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.16f),
                        start = Offset(x, size.height),
                        end = Offset(x, if (isMajor) 4f else size.height * 0.55f),
                        strokeWidth = 1f,
                    )
                }
                val playX = size.width * progress
                drawLine(DxrRed, Offset(playX, 0f), Offset(playX, size.height), strokeWidth = 2.5f)
            }
        }

        Spacer(Modifier.height(4.dp))

        // Scrollable tracks list (7 core DXR tracks)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            timeline.tracks.forEach { track ->
                val selected = track.id == timeline.selectedTrackId
                val trackColor = when (track.type) {
                    TrackType.CHARACTER -> DxrRed
                    TrackType.BODY_MOVEMENT -> DxrMagenta
                    TrackType.FACIAL_ANIMATION -> DxrPurple
                    TrackType.CAMERA -> DxrCyan
                    TrackType.EFFECTS -> Color(0xFFF59E0B)
                    TrackType.TEXT -> Color(0xFF34D399)
                    TrackType.AUDIO -> Color(0xFF60A5FA)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selected) trackColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { onSelectTrack(track.id) }
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.width(90.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(trackColor),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = track.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val playX = size.width * progress
                            drawLine(
                                color = DxrRed.copy(alpha = 0.55f),
                                start = Offset(playX, 0f),
                                end = Offset(playX, size.height),
                                strokeWidth = 1.5f,
                            )
                            track.keyframes.forEach { key ->
                                val kx = size.width * TimelineMath.frameProgress(key.frame, timeline.totalFrames)
                                val ky = size.height / 2f
                                val r = 5.dp.toPx()
                                drawCircle(
                                    color = trackColor,
                                    radius = r * 0.72f,
                                    center = Offset(kx, ky),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun toolIcon(tool: EditorTool): ImageVector = when (tool) {
    EditorTool.SELECT -> Icons.Rounded.NearMe
    EditorTool.MOVE -> Icons.Rounded.OpenWith
    EditorTool.ROTATE -> Icons.Rounded.RotateRight
    EditorTool.SCALE -> Icons.Rounded.CenterFocusStrong
    EditorTool.TRANSFORM -> Icons.Rounded.Transform
    EditorTool.RIG -> Icons.Rounded.AccessibilityNew
    EditorTool.FACE -> Icons.Rounded.SentimentSatisfied
    EditorTool.MOTION -> Icons.Rounded.Animation
    EditorTool.CAMERA -> Icons.Rounded.Videocam
    EditorTool.TEXT -> Icons.Rounded.TextFields
}
