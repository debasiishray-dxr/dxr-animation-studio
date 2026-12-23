package studio.dxr.animation.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.CameraAnimatableProperty
import studio.dxr.animation.animation.DepthPlaneCategory
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.DxrCamera
import studio.dxr.animation.animation.DxrCameraMotionPreset
import studio.dxr.animation.animation.DxrCameraPreset
import studio.dxr.animation.animation.DxrDepthPlane
import studio.dxr.animation.animation.EditorTool
import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.audio.AudioStudioActions
import studio.dxr.animation.audio.AudioStudioPanel
import studio.dxr.animation.video.ProductionStudioActions
import studio.dxr.animation.video.ProductionStudioPanel
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.EditorInspectorTab
import studio.dxr.animation.core.StudioUiState
import studio.dxr.animation.core.TimelineChannelMode
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.d3.BoneTransform
import studio.dxr.animation.d3.Clips3DPanel
import studio.dxr.animation.d3.ClipPresetType
import studio.dxr.animation.d3.Dxr3DCamera
import studio.dxr.animation.d3.Dxr3DCameraPreset
import studio.dxr.animation.d3.Dxr3DEnvironment
import studio.dxr.animation.d3.Dxr3DLight
import studio.dxr.animation.d3.Dxr3DLightType
import studio.dxr.animation.d3.Dxr3DMaterialOverride
import studio.dxr.animation.d3.Dxr3DQualityPreset
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.d3.Dxr3DViewport
import studio.dxr.animation.d3.Facial3DPanel
import studio.dxr.animation.d3.FacialControlChannel
import studio.dxr.animation.d3.FacialPreset3D
import studio.dxr.animation.d3.HumanoidBone
import studio.dxr.animation.d3.MaterialsLights3DPanel
import studio.dxr.animation.d3.Rig3DPanel
import studio.dxr.animation.d3.Scene3DHierarchyPanel
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrGradientButton

data class Editor3DActions(
    val onImportModel: () -> Unit = {},
    val onAddStarterMannequin: () -> Unit = {},
    val onSelectObject: (String) -> Unit = {},
    val onDuplicateObject: (String) -> Unit = {},
    val onDeleteObject: (String) -> Unit = {},
    val onRenameObject: (String, String) -> Unit = { _, _ -> },
    val onToggleVisibility: (String) -> Unit = {},
    val onToggleLock: (String) -> Unit = {},
    val onTransformObject: (String, Dxr3DSceneObject.() -> Dxr3DSceneObject) -> Unit = { _, _ -> },
    val onSelectQuality: (Dxr3DQualityPreset) -> Unit = {},
    val onOrbitPanZoom: (Float, Float, Float, Float, Float) -> Unit = { _, _, _, _, _ -> },
    val onUpdateCamera: (Dxr3DCamera.() -> Dxr3DCamera) -> Unit = {},
    val onApplyCameraPreset: (Dxr3DCameraPreset) -> Unit = {},
    val onInsertCameraKeyframe: () -> Unit = {},
    val onSelectBone: (HumanoidBone) -> Unit = {},
    val onUpdateBone: (HumanoidBone, BoneTransform) -> Unit = { _, _ -> },
    val onResetPose: () -> Unit = {},
    val onToggleJointLimits: (Boolean) -> Unit = {},
    val onInsertBoneKeyframe: () -> Unit = {},
    val onSelectFacialPreset: (FacialPreset3D) -> Unit = {},
    val onUpdateFacialChannel: (FacialControlChannel, Float) -> Unit = { _, _ -> },
    val onInsertFacialKeyframe: (FacialControlChannel) -> Unit = {},
    val onUpdateMaterial: (String, Int, Dxr3DMaterialOverride.() -> Dxr3DMaterialOverride) -> Unit = { _, _, _ -> },
    val onPickTextureForMaterial: (String, Int) -> Unit = { _, _ -> },
    val onAddLight: (Dxr3DLightType) -> Unit = {},
    val onUpdateLight: (String, Dxr3DLight.() -> Dxr3DLight) -> Unit = { _, _ -> },
    val onDeleteLight: (String) -> Unit = {},
    val onUpdateEnvironment: (Dxr3DEnvironment.() -> Dxr3DEnvironment) -> Unit = {},
    val onApplyPresetClip: (ClipPresetType) -> Unit = {},
    val onSelectClip: (String) -> Unit = {},
    val onDuplicateClip: (String) -> Unit = {},
    val onDeleteClip: (String) -> Unit = {},
    val onToggleTrackMute: (String, String) -> Unit = { _, _ -> },
    val onSelectImportedClip: (String, Int?) -> Unit = { _, _ -> },
)

@Composable
fun AnimationEditorScreen(
    state: StudioUiState,
    imageAssets: List<AssetReference>,
    onCreateProject: () -> Unit,
    onImportImage: () -> Unit,
    onSaveProject: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSwitchMode: (WorkspaceMode) -> Unit,
    onSelectTool: (EditorTool) -> Unit,
    onTogglePivotMode: () -> Unit,
    onSelectRigPart: (CharacterRigPart) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleBackdrop: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetFit: () -> Unit,
    onPanAndZoom: (Float, Float, Float) -> Unit,
    onSelectInspectorTab: (EditorInspectorTab) -> Unit,
    onSelectLayer: (String?) -> Unit,
    onAddBlankLayer: () -> Unit,
    onCreatePuppet: () -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onRenameLayer: (String, String) -> Unit,
    onToggleLayerVisibility: (String) -> Unit,
    onToggleLayerLock: (String) -> Unit,
    onReorderLayer: (String, Int) -> Unit,
    onAssignParent: (String, String?) -> Unit,
    onAssignAsset: (String, AssetReference) -> Unit,
    onBeginTransform: () -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onEndTransform: (String) -> Unit,
    onResetLayerTransform: (String) -> Unit,
    onSetExpression: (FacialExpressionState) -> Unit,
    onSetMouth: (MouthState) -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onToggleLoop: () -> Unit,
    onSeekFrame: (Int) -> Unit,
    onTimelineZoom: (Float) -> Unit,
    onSelectProperty: (AnimatableProperty) -> Unit,
    onSelectKeyframe: (String?) -> Unit,
    onInsertKeyframe: () -> Unit,
    onDeleteKeyframe: () -> Unit,
    onDuplicateKeyframe: () -> Unit,
    onSelectInterpolation: (InterpolationMode) -> Unit,
    // Phase 3 2.5D callbacks
    onToggleDepthPreview: () -> Unit = {},
    onToggleDepthEnabled: () -> Unit = {},
    onSelectPlane: (String) -> Unit = {},
    onCreatePlane: (String, DepthPlaneCategory, Float) -> Unit = { _, _, _ -> },
    onRenamePlane: (String, String) -> Unit = { _, _ -> },
    onDeletePlane: (String) -> Unit = {},
    onUpdatePlaneLive: (String, DxrDepthPlane.() -> DxrDepthPlane) -> Unit = { _, _ -> },
    onTogglePlaneVisibility: (String) -> Unit = {},
    onTogglePlaneLock: (String) -> Unit = {},
    onMoveLayerToPlane: (String, String) -> Unit = { _, _ -> },
    onAssignBlendMode: (String, DxrBlendMode) -> Unit = { _, _ -> },
    onAutoSeparateDepth: () -> Unit = {},
    onUpdateCameraLive: (DxrCamera.() -> DxrCamera) -> Unit = {},
    onCameraPanZoom: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onApplyCameraPreset: (DxrCameraPreset) -> Unit = {},
    onApplyMotionPreset: (DxrCameraMotionPreset) -> Unit = {},
    onResetCamera: () -> Unit = {},
    onCenterCamera: () -> Unit = {},
    onFitCamera: () -> Unit = {},
    onSelectTimelineChannel: (TimelineChannelMode) -> Unit = {},
    onSelectCameraProperty: (CameraAnimatableProperty) -> Unit = {},
    onSelectCameraKeyframe: (String?) -> Unit = {},
    onInsertCameraKeyframe: () -> Unit = {},
    onDeleteCameraKeyframe: () -> Unit = {},
    onDuplicateCameraKeyframe: () -> Unit = {},
    onClearCameraKeyframes: () -> Unit = {},
    actions3D: Editor3DActions = Editor3DActions(),
    audioActions: AudioStudioActions = AudioStudioActions(),
    productionActions: ProductionStudioActions = ProductionStudioActions(),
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
        val isWide = maxWidth >= 760.dp
        val isExtraWide = maxWidth >= 1100.dp

        Column(modifier = Modifier.fillMaxSize()) {
            EditorTopBar(
                project = project,
                isDirty = state.isDirty,
                isImporting = state.isImportingImage,
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                showGrid = state.showGrid,
                showDarkBackdrop = state.showDarkBackdrop,
                showDepthPreview = state.showDepthPreview,
                viewportZoom = state.viewportZoom,
                onSwitchMode = onSwitchMode,
                onUndo = onUndo,
                onRedo = onRedo,
                onSave = onSaveProject,
                onImportImage = onImportImage,
                onToggleGrid = onToggleGrid,
                onToggleBackdrop = onToggleBackdrop,
                onToggleDepthPreview = onToggleDepthPreview,
                onZoomIn = onZoomIn,
                onZoomOut = onZoomOut,
                onResetFit = onResetFit,
                onExportMp4 = productionActions.onOpenExportManager,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                ToolRail(
                    selectedTool = state.selectedTool,
                    pivotEditMode = state.pivotEditMode,
                    onSelectTool = onSelectTool,
                    onTogglePivotMode = onTogglePivotMode,
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    if (project.workspaceMode == WorkspaceMode.MODE_3D) {
                        Dxr3DViewport(
                            scene3D = state.scene.scene3D,
                            evaluatedFrame = state.evaluated3DFrame,
                            onOrbitPanZoom = actions3D.onOrbitPanZoom,
                            onImportModel = actions3D.onImportModel,
                            onAddStarterMannequin = actions3D.onAddStarterMannequin,
                            modifier = Modifier.weight(1f),
                        )
                    } else if (project.workspaceMode == WorkspaceMode.MODE_2_5D) {
                        InteractiveCanvas25D(
                            project = project,
                            evaluated = state.evaluatedScene25D,
                            loadedBitmaps = state.loadedBitmaps,
                            selectedLayerId = state.selectedLayerId,
                            selectedTool = state.selectedTool,
                            pivotEditMode = state.pivotEditMode,
                            showGrid = state.showGrid,
                            showDarkBackdrop = state.showDarkBackdrop,
                            showDepthPreview = state.showDepthPreview,
                            viewportZoom = state.viewportZoom,
                            backgroundColorHex = state.scene.backgroundColorHex,
                            onSelectLayer = onSelectLayer,
                            onBeginGesture = onBeginTransform,
                            onEndGesture = onEndTransform,
                            onTransformLayer = onTransformLayer,
                            onCameraPanZoom = onCameraPanZoom,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        InteractiveCanvas2D(
                            project = project,
                            evaluatedLayers = state.evaluatedLayers,
                            loadedBitmaps = state.loadedBitmaps,
                            selectedLayerId = state.selectedLayerId,
                            selectedTool = state.selectedTool,
                            pivotEditMode = state.pivotEditMode,
                            showGrid = state.showGrid,
                            showDarkBackdrop = state.showDarkBackdrop,
                            zoom = state.viewportZoom,
                            panX = state.viewportPanX,
                            panY = state.viewportPanY,
                            backgroundColorHex = state.scene.backgroundColorHex,
                            currentFrame = state.timeline.currentFrame,
                            onSelectLayer = onSelectLayer,
                            onBeginGesture = onBeginTransform,
                            onEndGesture = onEndTransform,
                            onTransformLayer = onTransformLayer,
                            onPanAndZoom = onPanAndZoom,
                            evaluatedFacial = state.evaluatedFacial,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (!isWide) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        EditorInspectorPane(
                            workspaceMode = project.workspaceMode,
                            state = state,
                            imageAssets = imageAssets,
                            onSelectInspectorTab = onSelectInspectorTab,
                            onSelectLayer = { onSelectLayer(it) },
                            onImportImage = onImportImage,
                            onAddBlankLayer = onAddBlankLayer,
                            onCreatePuppet = onCreatePuppet,
                            onDuplicateLayer = onDuplicateLayer,
                            onDeleteLayer = onDeleteLayer,
                            onRenameLayer = onRenameLayer,
                            onToggleLayerVisibility = onToggleLayerVisibility,
                            onToggleLayerLock = onToggleLayerLock,
                            onReorderLayer = onReorderLayer,
                            onAssignParent = onAssignParent,
                            onAssignAsset = onAssignAsset,
                            onBeginTransform = onBeginTransform,
                            onTransformLayer = onTransformLayer,
                            onEndTransform = onEndTransform,
                            onSelectRigPart = onSelectRigPart,
                            onTogglePivotMode = onTogglePivotMode,
                            onResetLayerTransform = onResetLayerTransform,
                            onSetExpression = onSetExpression,
                            onSetMouth = onSetMouth,
                            onPlay = onPlay,
                            onPause = onPause,
                            onStop = onStop,
                            onToggleLoop = onToggleLoop,
                            onSeekFrame = onSeekFrame,
                            onTimelineZoom = onTimelineZoom,
                            onSelectProperty = onSelectProperty,
                            onSelectKeyframe = onSelectKeyframe,
                            onInsertKeyframe = onInsertKeyframe,
                            onDeleteKeyframe = onDeleteKeyframe,
                            onDuplicateKeyframe = onDuplicateKeyframe,
                            onSelectInterpolation = onSelectInterpolation,
                            onToggleDepthPreview = onToggleDepthPreview,
                            onToggleDepthEnabled = onToggleDepthEnabled,
                            onSelectPlane = onSelectPlane,
                            onCreatePlane = onCreatePlane,
                            onRenamePlane = onRenamePlane,
                            onDeletePlane = onDeletePlane,
                            onUpdatePlaneLive = onUpdatePlaneLive,
                            onTogglePlaneVisibility = onTogglePlaneVisibility,
                            onTogglePlaneLock = onTogglePlaneLock,
                            onMoveLayerToPlane = onMoveLayerToPlane,
                            onAssignBlendMode = onAssignBlendMode,
                            onAutoSeparateDepth = onAutoSeparateDepth,
                            onUpdateCameraLive = onUpdateCameraLive,
                            onApplyCameraPreset = onApplyCameraPreset,
                            onApplyMotionPreset = onApplyMotionPreset,
                            onResetCamera = onResetCamera,
                            onCenterCamera = onCenterCamera,
                            onFitCamera = onFitCamera,
                            onSelectTimelineChannel = onSelectTimelineChannel,
                            onSelectCameraProperty = onSelectCameraProperty,
                            onSelectCameraKeyframe = onSelectCameraKeyframe,
                            onInsertCameraKeyframe = onInsertCameraKeyframe,
                            onDeleteCameraKeyframe = onDeleteCameraKeyframe,
                            onDuplicateCameraKeyframe = onDuplicateCameraKeyframe,
                            onClearCameraKeyframes = onClearCameraKeyframes,
                            actions3D = actions3D,
                            audioActions = audioActions,
                            productionActions = productionActions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                        )
                    }
                }

                if (isWide) {
                    EditorInspectorPane(
                        workspaceMode = project.workspaceMode,
                        state = state,
                        imageAssets = imageAssets,
                        onSelectInspectorTab = onSelectInspectorTab,
                        onSelectLayer = { onSelectLayer(it) },
                        onImportImage = onImportImage,
                        onAddBlankLayer = onAddBlankLayer,
                        onCreatePuppet = onCreatePuppet,
                        onDuplicateLayer = onDuplicateLayer,
                        onDeleteLayer = onDeleteLayer,
                        onRenameLayer = onRenameLayer,
                        onToggleLayerVisibility = onToggleLayerVisibility,
                        onToggleLayerLock = onToggleLayerLock,
                        onReorderLayer = onReorderLayer,
                        onAssignParent = onAssignParent,
                        onAssignAsset = onAssignAsset,
                        onBeginTransform = onBeginTransform,
                        onTransformLayer = onTransformLayer,
                        onEndTransform = onEndTransform,
                        onSelectRigPart = onSelectRigPart,
                        onTogglePivotMode = onTogglePivotMode,
                        onResetLayerTransform = onResetLayerTransform,
                        onSetExpression = onSetExpression,
                        onSetMouth = onSetMouth,
                        onPlay = onPlay,
                        onPause = onPause,
                        onStop = onStop,
                        onToggleLoop = onToggleLoop,
                        onSeekFrame = onSeekFrame,
                        onTimelineZoom = onTimelineZoom,
                        onSelectProperty = onSelectProperty,
                        onSelectKeyframe = onSelectKeyframe,
                        onInsertKeyframe = onInsertKeyframe,
                        onDeleteKeyframe = onDeleteKeyframe,
                        onDuplicateKeyframe = onDuplicateKeyframe,
                        onSelectInterpolation = onSelectInterpolation,
                        onToggleDepthPreview = onToggleDepthPreview,
                        onToggleDepthEnabled = onToggleDepthEnabled,
                        onSelectPlane = onSelectPlane,
                        onCreatePlane = onCreatePlane,
                        onRenamePlane = onRenamePlane,
                        onDeletePlane = onDeletePlane,
                        onUpdatePlaneLive = onUpdatePlaneLive,
                        onTogglePlaneVisibility = onTogglePlaneVisibility,
                        onTogglePlaneLock = onTogglePlaneLock,
                        onMoveLayerToPlane = onMoveLayerToPlane,
                        onAssignBlendMode = onAssignBlendMode,
                        onAutoSeparateDepth = onAutoSeparateDepth,
                        onUpdateCameraLive = onUpdateCameraLive,
                        onApplyCameraPreset = onApplyCameraPreset,
                        onApplyMotionPreset = onApplyMotionPreset,
                        onResetCamera = onResetCamera,
                        onCenterCamera = onCenterCamera,
                        onFitCamera = onFitCamera,
                        onSelectTimelineChannel = onSelectTimelineChannel,
                        onSelectCameraProperty = onSelectCameraProperty,
                        onSelectCameraKeyframe = onSelectCameraKeyframe,
                        onInsertCameraKeyframe = onInsertCameraKeyframe,
                        onDeleteCameraKeyframe = onDeleteCameraKeyframe,
                        onDuplicateCameraKeyframe = onDuplicateCameraKeyframe,
                        onClearCameraKeyframes = onClearCameraKeyframes,
                        actions3D = actions3D,
                        audioActions = audioActions,
                        productionActions = productionActions,
                        modifier = Modifier
                            .width(if (isExtraWide) 356.dp else 316.dp)
                            .fillMaxHeight()
                            .border(width = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant),
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorInspectorPane(
    workspaceMode: WorkspaceMode,
    state: StudioUiState,
    imageAssets: List<AssetReference>,
    onSelectInspectorTab: (EditorInspectorTab) -> Unit,
    onSelectLayer: (String) -> Unit,
    onImportImage: () -> Unit,
    onAddBlankLayer: () -> Unit,
    onCreatePuppet: () -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onRenameLayer: (String, String) -> Unit,
    onToggleLayerVisibility: (String) -> Unit,
    onToggleLayerLock: (String) -> Unit,
    onReorderLayer: (String, Int) -> Unit,
    onAssignParent: (String, String?) -> Unit,
    onAssignAsset: (String, AssetReference) -> Unit,
    onBeginTransform: () -> Unit,
    onTransformLayer: (String, SceneLayer.() -> SceneLayer) -> Unit,
    onEndTransform: (String) -> Unit,
    onSelectRigPart: (CharacterRigPart) -> Unit,
    onTogglePivotMode: () -> Unit,
    onResetLayerTransform: (String) -> Unit,
    onSetExpression: (FacialExpressionState) -> Unit,
    onSetMouth: (MouthState) -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onToggleLoop: () -> Unit,
    onSeekFrame: (Int) -> Unit,
    onTimelineZoom: (Float) -> Unit,
    onSelectProperty: (AnimatableProperty) -> Unit,
    onSelectKeyframe: (String?) -> Unit,
    onInsertKeyframe: () -> Unit,
    onDeleteKeyframe: () -> Unit,
    onDuplicateKeyframe: () -> Unit,
    onSelectInterpolation: (InterpolationMode) -> Unit,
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
    onAssignBlendMode: (String, DxrBlendMode) -> Unit,
    onAutoSeparateDepth: () -> Unit,
    onUpdateCameraLive: (DxrCamera.() -> DxrCamera) -> Unit,
    onApplyCameraPreset: (DxrCameraPreset) -> Unit,
    onApplyMotionPreset: (DxrCameraMotionPreset) -> Unit,
    onResetCamera: () -> Unit,
    onCenterCamera: () -> Unit,
    onFitCamera: () -> Unit,
    onSelectTimelineChannel: (TimelineChannelMode) -> Unit,
    onSelectCameraProperty: (CameraAnimatableProperty) -> Unit,
    onSelectCameraKeyframe: (String?) -> Unit,
    onInsertCameraKeyframe: () -> Unit,
    onDeleteCameraKeyframe: () -> Unit,
    onDuplicateCameraKeyframe: () -> Unit,
    onClearCameraKeyframes: () -> Unit,
    actions3D: Editor3DActions = Editor3DActions(),
    audioActions: AudioStudioActions = AudioStudioActions(),
    productionActions: ProductionStudioActions = ProductionStudioActions(),
    modifier: Modifier = Modifier,
) {
    val is25D = workspaceMode == WorkspaceMode.MODE_2_5D
    val is3D = workspaceMode == WorkspaceMode.MODE_3D
    val tabs = when {
        is3D -> listOf(
            EditorInspectorTab.SCENE_3D,
            EditorInspectorTab.RIG_3D,
            EditorInspectorTab.FACE_3D,
            EditorInspectorTab.LOOKS_3D,
            EditorInspectorTab.CLIPS_3D,
            EditorInspectorTab.AUDIO_STUDIO,
            EditorInspectorTab.PRODUCTION,
            EditorInspectorTab.TIMELINE,
        )
        is25D -> listOf(
            EditorInspectorTab.PLANES,
            EditorInspectorTab.CAMERA,
            EditorInspectorTab.LAYERS,
            EditorInspectorTab.CONTROLS,
            EditorInspectorTab.AUDIO_STUDIO,
            EditorInspectorTab.PRODUCTION,
            EditorInspectorTab.TIMELINE,
        )
        else -> listOf(
            EditorInspectorTab.LAYERS,
            EditorInspectorTab.CONTROLS,
            EditorInspectorTab.AUDIO_STUDIO,
            EditorInspectorTab.PRODUCTION,
            EditorInspectorTab.TIMELINE,
        )
    }

    Column(modifier = modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEach { tab ->
                val selected = tab == state.inspectorTab
                val accent = if (tab == EditorInspectorTab.PLANES || tab == EditorInspectorTab.CAMERA) DxrMagenta else DxrRed
                Surface(
                    onClick = { onSelectInspectorTab(tab) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, accent) else null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(38.dp)
                        .testTag("inspector_tab_${tab.name.lowercase()}"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when (state.inspectorTab) {
            EditorInspectorTab.AUDIO_STUDIO -> AudioStudioPanel(
                audioScene = state.scene.audioScene,
                facialTimeline = state.scene.facialTimeline,
                evaluatedFacial = state.evaluatedFacial,
                capabilities = state.facialCapabilities,
                waveformsByAssetId = state.waveformsByAssetId,
                timeline = state.timeline,
                loopPlayback = state.scene.loopPlayback,
                isDecodingAudio = state.isDecodingAudio,
                actions = audioActions,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.PRODUCTION -> ProductionStudioPanel(
                composition = state.scene.composition,
                exportSettings = state.scene.exportSettings,
                timeline = state.timeline,
                actions = productionActions,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.SCENE_3D -> Scene3DHierarchyPanel(
                scene3D = state.scene.scene3D,
                onImportModel = actions3D.onImportModel,
                onAddStarterMannequin = actions3D.onAddStarterMannequin,
                onSelectObject = actions3D.onSelectObject,
                onDuplicateObject = actions3D.onDuplicateObject,
                onDeleteObject = actions3D.onDeleteObject,
                onRenameObject = actions3D.onRenameObject,
                onToggleVisibility = actions3D.onToggleVisibility,
                onToggleLock = actions3D.onToggleLock,
                onTransformObject = actions3D.onTransformObject,
                onSelectQuality = actions3D.onSelectQuality,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.RIG_3D -> Rig3DPanel(
                scene3D = state.scene.scene3D,
                onSelectBone = actions3D.onSelectBone,
                onUpdateBone = actions3D.onUpdateBone,
                onResetPose = actions3D.onResetPose,
                onToggleJointLimits = actions3D.onToggleJointLimits,
                onInsertBoneKeyframe = actions3D.onInsertBoneKeyframe,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.FACE_3D -> Facial3DPanel(
                scene3D = state.scene.scene3D,
                onSelectPreset = actions3D.onSelectFacialPreset,
                onUpdateChannel = actions3D.onUpdateFacialChannel,
                onInsertFacialKeyframe = actions3D.onInsertFacialKeyframe,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.LOOKS_3D -> MaterialsLights3DPanel(
                scene3D = state.scene.scene3D,
                onUpdateMaterial = actions3D.onUpdateMaterial,
                onPickTextureForMaterial = actions3D.onPickTextureForMaterial,
                onUpdateCamera = actions3D.onUpdateCamera,
                onApplyCameraPreset = actions3D.onApplyCameraPreset,
                onInsertCameraKeyframe = actions3D.onInsertCameraKeyframe,
                onUpdateLight = actions3D.onUpdateLight,
                onAddLight = actions3D.onAddLight,
                onDeleteLight = actions3D.onDeleteLight,
                onUpdateEnvironment = actions3D.onUpdateEnvironment,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.CLIPS_3D -> Clips3DPanel(
                scene3D = state.scene.scene3D,
                currentFrame = state.timeline.currentFrame,
                activeInterpolation = state.activeInterpolation,
                onSelectInterpolation = onSelectInterpolation,
                onApplyPresetClip = actions3D.onApplyPresetClip,
                onSelectClip = actions3D.onSelectClip,
                onDuplicateClip = actions3D.onDuplicateClip,
                onDeleteClip = actions3D.onDeleteClip,
                onToggleTrackMute = actions3D.onToggleTrackMute,
                onSelectImportedClip = actions3D.onSelectImportedClip,
                onSeekFrame = onSeekFrame,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.PLANES -> DepthPlanesInspectorPanel(
                scene = state.scene,
                selectedPlaneId = state.selectedPlaneId,
                selectedLayer = state.selectedLayer,
                showDepthPreview = state.showDepthPreview,
                onToggleDepthPreview = onToggleDepthPreview,
                onToggleDepthEnabled = onToggleDepthEnabled,
                onSelectPlane = onSelectPlane,
                onCreatePlane = onCreatePlane,
                onRenamePlane = onRenamePlane,
                onDeletePlane = onDeletePlane,
                onUpdatePlaneLive = onUpdatePlaneLive,
                onTogglePlaneVisibility = onTogglePlaneVisibility,
                onTogglePlaneLock = onTogglePlaneLock,
                onMoveLayerToPlane = onMoveLayerToPlane,
                onAutoSeparateDepth = onAutoSeparateDepth,
                onBeginTransform = onBeginTransform,
                onTransformLayer = onTransformLayer,
                onEndTransform = onEndTransform,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.CAMERA -> Camera25DPanel(
                camera = state.scene.camera,
                cameraKeyframeCount = state.scene.cameraKeyframes.size,
                onUpdateCameraLive = onUpdateCameraLive,
                onBeginGesture = onBeginTransform,
                onEndGesture = onEndTransform,
                onApplyPreset = onApplyCameraPreset,
                onApplyMotionPreset = onApplyMotionPreset,
                onResetCamera = onResetCamera,
                onCenterScene = onCenterCamera,
                onFitScene = onFitCamera,
                onClearCameraKeyframes = onClearCameraKeyframes,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.LAYERS -> LayersInspectorPanel(
                scene = state.scene,
                selectedLayerId = state.selectedLayerId,
                imageAssets = imageAssets,
                onSelectLayer = onSelectLayer,
                onImportImage = onImportImage,
                onAddBlankLayer = onAddBlankLayer,
                onCreatePuppet = onCreatePuppet,
                onDuplicateLayer = onDuplicateLayer,
                onDeleteLayer = onDeleteLayer,
                onRenameLayer = onRenameLayer,
                onToggleVisibility = onToggleLayerVisibility,
                onToggleLock = onToggleLayerLock,
                onReorderLayer = onReorderLayer,
                onAssignParent = onAssignParent,
                onAssignAsset = onAssignAsset,
                onBeginTransform = onBeginTransform,
                onTransformLayer = onTransformLayer,
                onEndTransform = onEndTransform,
                showDepthControls = is25D,
                onMoveLayerToPlane = onMoveLayerToPlane,
                onAssignBlendMode = onAssignBlendMode,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.CONTROLS -> PuppetControlsPanel(
                scene = state.scene,
                selectedLayer = state.selectedLayer,
                selectedPart = state.selectedRigPart,
                pivotEditMode = state.pivotEditMode,
                onSelectPart = onSelectRigPart,
                onTogglePivotMode = onTogglePivotMode,
                onResetTransform = onResetLayerTransform,
                onToggleVisibility = onToggleLayerVisibility,
                onToggleLock = onToggleLayerLock,
                onBeginTransform = onBeginTransform,
                onTransformLayer = onTransformLayer,
                onEndTransform = onEndTransform,
                onSetExpression = onSetExpression,
                onSetMouth = onSetMouth,
                onCreatePuppet = onCreatePuppet,
                modifier = Modifier.weight(1f),
            )
            EditorInspectorTab.TIMELINE -> KeyframeTimelinePanel(
                scene = state.scene,
                timeline = state.timeline,
                selectedLayer = state.selectedLayer,
                selectedProperty = state.selectedProperty,
                selectedKeyframeId = state.selectedKeyframeId,
                activeInterpolation = state.activeInterpolation,
                effectiveEndFrame = state.effectivePlaybackEndFrame,
                onPlay = onPlay,
                onPause = onPause,
                onStop = onStop,
                onToggleLoop = onToggleLoop,
                onSeekFrame = onSeekFrame,
                onZoomChange = onTimelineZoom,
                onSelectProperty = onSelectProperty,
                onSelectKeyframe = onSelectKeyframe,
                onInsertKeyframe = onInsertKeyframe,
                onDeleteKeyframe = onDeleteKeyframe,
                onDuplicateKeyframe = onDuplicateKeyframe,
                onSelectInterpolation = onSelectInterpolation,
                timelineChannelMode = state.timelineChannelMode,
                selectedCameraProperty = state.selectedCameraProperty,
                selectedCameraKeyframeId = state.selectedCameraKeyframeId,
                showCameraChannelToggle = is25D,
                onSelectChannelMode = onSelectTimelineChannel,
                onSelectCameraProperty = onSelectCameraProperty,
                onSelectCameraKeyframe = onSelectCameraKeyframe,
                onInsertCameraKeyframe = onInsertCameraKeyframe,
                onDeleteCameraKeyframe = onDeleteCameraKeyframe,
                onDuplicateCameraKeyframe = onDuplicateCameraKeyframe,
                modifier = Modifier.weight(1f),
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
                    modifier = Modifier.testTag("editor_empty_new_project"),
                )
            }
        }
    }
}

@Composable
private fun EditorTopBar(
    project: DxrProject,
    isDirty: Boolean,
    isImporting: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    showGrid: Boolean,
    showDarkBackdrop: Boolean,
    showDepthPreview: Boolean,
    viewportZoom: Float,
    onSwitchMode: (WorkspaceMode) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onImportImage: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleBackdrop: () -> Unit,
    onToggleDepthPreview: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetFit: () -> Unit,
    onExportMp4: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(modifier = Modifier.padding(end = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = DxrInkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isDirty) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(DxrWarning))
                }
            }
            Text(
                text = "${project.resolutionLabel} • ${project.frameRate} fps",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Workspace mode switcher: 2D | 2.5D | 3D
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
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
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, accent) else null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(34.dp)
                        .testTag("mode_switch_${mode.shortLabel}"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(mode.shortLabel, style = MaterialTheme.typography.labelLarge, color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.testTag("editor_undo_button")) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
        }
        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.testTag("editor_redo_button")) {
            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
        }
        IconButton(onClick = onImportImage, enabled = !isImporting, modifier = Modifier.testTag("editor_import_image_button")) {
            if (isImporting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = DxrRed)
            } else {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Import character image", tint = DxrRed)
            }
        }
        IconButton(onClick = onSave, modifier = Modifier.testTag("editor_save_button")) {
            Icon(Icons.Rounded.Save, contentDescription = "Save project", tint = if (isDirty) DxrWarning else DxrCyan)
        }
        IconButton(onClick = onToggleGrid, modifier = Modifier.testTag("viewport_grid_toggle")) {
            Icon(Icons.Rounded.GridOn, contentDescription = "Toggle grid", tint = if (showGrid) DxrCyan else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (project.workspaceMode == WorkspaceMode.MODE_2_5D) {
            IconButton(onClick = onToggleDepthPreview, modifier = Modifier.testTag("viewport_depth_preview_toggle")) {
                Icon(Icons.Rounded.Layers, contentDescription = "Toggle depth plane preview", tint = if (showDepthPreview) DxrWarning else DxrMagenta)
            }
        }
        IconButton(onClick = onToggleBackdrop) {
            Icon(Icons.Rounded.Layers, contentDescription = "Toggle backdrop", tint = if (showDarkBackdrop) DxrInkPrimary else DxrMagenta)
        }
        IconButton(onClick = onZoomOut) { Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out") }
        Text("${(viewportZoom * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onZoomIn) { Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in") }
        IconButton(onClick = onResetFit) { Icon(Icons.Rounded.FitScreen, contentDescription = "Fit to screen") }
        Surface(
            onClick = onExportMp4,
            shape = RoundedCornerShape(9.dp),
            color = DxrRed.copy(alpha = 0.22f),
            border = BorderStroke(1.dp, DxrRed),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("editor_topbar_export_btn"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Icon(Icons.Rounded.MovieCreation, contentDescription = "Export MP4", tint = DxrRed, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Export", style = MaterialTheme.typography.labelMedium, color = DxrInkPrimary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ToolRail(
    selectedTool: EditorTool,
    pivotEditMode: Boolean,
    onSelectTool: (EditorTool) -> Unit,
    onTogglePivotMode: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(52.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .border(width = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        EditorTool.entries.forEach { tool ->
            val selected = tool == selectedTool && !pivotEditMode
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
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
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(10.dp))
                .background(if (pivotEditMode) DxrWarning.copy(alpha = 0.2f) else Color.Transparent)
                .clickable(onClick = onTogglePivotMode)
                .testTag("tool_pivot_toggle"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MyLocation,
                contentDescription = "Edit Pivot",
                tint = if (pivotEditMode) DxrWarning else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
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
