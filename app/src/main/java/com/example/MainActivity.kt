package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.DxrProject
import studio.dxr.animation.core.StudioDestination
import studio.dxr.animation.core.StudioEvent
import studio.dxr.animation.core.StudioUiState
import studio.dxr.animation.core.StudioViewModel
import studio.dxr.animation.feature.assets.AssetLibraryScreen
import studio.dxr.animation.feature.character.CharacterStudioScreen
import studio.dxr.animation.feature.character.HumanToCharActions
import studio.dxr.animation.feature.character.Recon3DActions
import studio.dxr.animation.recon3d.ReconViewRole
import studio.dxr.animation.audio.AudioStudioActions
import studio.dxr.animation.audio.AudioTrackRole
import studio.dxr.animation.video.CompositionTimelineOps
import studio.dxr.animation.video.ExportManagerScreen
import studio.dxr.animation.video.ProductionStudioActions
import studio.dxr.animation.feature.editor.AnimationEditorScreen
import studio.dxr.animation.feature.editor.Editor3DActions
import studio.dxr.animation.feature.home.HomeScreen
import studio.dxr.animation.feature.projects.ProjectsScreen
import studio.dxr.animation.feature.settings.SettingsScreen
import studio.dxr.animation.theme.DxrAnimationTheme
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.ui.NewProjectDialog

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            DxrAnimationTheme {
                DxrStudioRoot()
            }
        }
    }
}

@Composable
private fun DxrStudioRoot(
    viewModel: StudioViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val humanToCharState by viewModel.humanToCharController.state.collectAsStateWithLifecycle()
    val reconState by viewModel.recon3DController.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingExportProject by remember { mutableStateOf<DxrProject?>(null) }

    val openProjectJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importProjectFromSaf(uri)
        }
    }

    val exportProjectJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val project = pendingExportProject
        pendingExportProject = null
        if (uri != null && project != null) {
            viewModel.exportProjectJsonToSaf(project, uri)
        }
    }

    val importAssetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importAssetFromSaf(uri)
        }
    }

    val importCharacterImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importCharacterImageToEditor(uri, assignToSelectedLayer = false)
        }
    }

    val humanToCharPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.humanToCharController.importPhoto(uri)
        }
    }

    val humanToCharSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.humanToCharController.importPhoto(uri)
        }
    }

    var pendingReconRole by remember { mutableStateOf(ReconViewRole.FRONT) }

    val reconPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.recon3DController.importViewPhoto(pendingReconRole, uri)
        }
    }

    val reconSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.recon3DController.importViewPhoto(pendingReconRole, uri)
        }
    }

    var pendingTextureTarget by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var pendingAudioRole by remember { mutableStateOf(AudioTrackRole.MUSIC) }

    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importAudioFromSaf(uri, pendingAudioRole)
        }
    }

    val importPhonemeCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importPhonemeCsvFromSaf(uri)
        }
    }

    val createExportMp4Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
    ) { uri ->
        if (uri != null) {
            viewModel.setExportDestinationUri(uri)
        }
    }

    val importModel3DLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.import3DModelFromSaf(uri)
        }
    }

    val importMaterialTextureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = pendingTextureTarget
        pendingTextureTarget = null
        if (uri != null && target != null) {
            viewModel.assign3DMaterialTextureFromSaf(target.first, target.second, uri)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is StudioEvent.Toast -> snackbarHostState.showSnackbar(
                    message = event.message,
                    duration = SnackbarDuration.Short,
                )
            }
        }
    }

    BackHandler(enabled = state.destination != StudioDestination.HOME) {
        viewModel.navigateTo(StudioDestination.HOME)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = DxrInkPrimary,
                        actionColor = DxrRed,
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.navigationBarsPadding(),
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            val selected = dest == state.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = destinationIcon(dest, selected),
                                        contentDescription = dest.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = dest.label,
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                alwaysShowLabel = false,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = DxrRed,
                                    selectedTextColor = DxrRed,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("nav_${dest.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        header = {
                            Image(
                                painter = painterResource(id = R.drawable.dxr_launcher_icon),
                                contentDescription = "DXR Animation",
                                modifier = Modifier
                                    .padding(vertical = 8.dp)
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(9.dp)),
                            )
                        },
                        modifier = Modifier.fillMaxHeight().statusBarsPadding(),
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            val selected = dest == state.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = destinationIcon(dest, selected),
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = DxrRed,
                                    selectedTextColor = DxrRed,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("rail_${dest.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    AnimatedContent(
                        targetState = state.destination,
                        transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(130)) },
                        label = "dxrScreen",
                    ) { dest ->
                        when (dest) {
                            StudioDestination.HOME -> HomeScreen(
                                projects = projects,
                                onNewProject = { viewModel.setNewProjectDialogVisible(true) },
                                onOpenProjectFile = {
                                    openProjectJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                onOpenProject = viewModel::openProject,
                                onNavigate = viewModel::navigateTo,
                            )

                            StudioDestination.CHARACTER_STUDIO -> {
                                val h2c = viewModel.humanToCharController
                                val h2cActions = remember(h2c) {
                                    HumanToCharActions(
                                        onSelectStep = h2c::setStep,
                                        onPickPhoto = {
                                            humanToCharPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                        },
                                        onPickPhotoSafFallback = {
                                            humanToCharSafLauncher.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/*"))
                                        },
                                        onRemovePhoto = h2c::removePhoto,
                                        onSelectCropPreset = h2c::selectCropPreset,
                                        onUpdateCropRect = h2c::updateCropRect,
                                        onToggleNormalizeLighting = h2c::toggleNormalizeLighting,
                                        onRefreshModels = h2c::refreshModelHealth,
                                        onStartAnalysis = h2c::startAnalysis,
                                        onCancelAnalysis = h2c::cancelAnalysis,
                                        onUpdateDraftSpec = h2c::updateDraftSpec,
                                        onSelectJointPart = h2c::selectJointPart,
                                        onUpdateJointRotation = h2c::updateJointRotation,
                                        onResetJoints = h2c::resetJoints,
                                        onToggleSkeletonOverlay = h2c::toggleSkeletonOverlay,
                                        onToggleReferenceUnderlay = h2c::toggleReferenceUnderlay,
                                        onSetCompareMode = h2c::setCompareMode,
                                        onGenerateGlbPreview = h2c::generateGlbMannequinPreview,
                                        onSaveDraft = h2c::saveDraft,
                                        onReopenDraft = h2c::reopenDraft,
                                        onDeleteDraft = h2c::deleteDraft,
                                        onExportDraftBundle = h2c::exportDraftBundle,
                                        onRegisterInAssetLibrary = h2c::registerDraftInAssetLibrary,
                                    )
                                }
                                val recon = viewModel.recon3DController
                                val reconActions = remember(recon, viewModel) {
                                    Recon3DActions(
                                        onSelectStep = recon::setStep,
                                        onSetCharacterName = recon::setCharacterName,
                                        onSetMode = recon::setMode,
                                        onPickViewPhoto = { role ->
                                            pendingReconRole = role
                                            reconPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                        },
                                        onPickViewPhotoSaf = { role ->
                                            pendingReconRole = role
                                            reconSafLauncher.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/*"))
                                        },
                                        onRemoveViewPhoto = recon::removeViewPhoto,
                                        onImportFromPhase81Draft = recon::loadFromPhase81Draft,
                                        onSelectStylePreset = recon::selectStylePreset,
                                        onSelectPolygonBudget = recon::selectPolygonBudget,
                                        onToggleGenerateLods = recon::toggleGenerateLods,
                                        onSelectHairStyle = recon::selectHairStyle,
                                        onUpdateAppearance = recon::updateAppearance,
                                        onSetProviderType = recon::setProviderType,
                                        onSelectModel = recon::selectModel,
                                        onUpdateExternalEndpoint = recon::updateExternalEndpoint,
                                        onSetExternalConsent = recon::setExternalConsent,
                                        onStartReconstruction = recon::startReconstruction,
                                        onCancelReconstruction = recon::cancelReconstruction,
                                        onSelectCameraAngle = recon::setCameraAngle,
                                        onSelectLighting = recon::setLightingPreset,
                                        onToggleWireframe = recon::toggleWireframeOverlay,
                                        onToggleTransparentBg = recon::toggleTransparentPreviewBg,
                                        onSelectLod = recon::selectLodLevel,
                                        onSaveRecord = recon::saveActiveRecord,
                                        onExportGlb = recon::exportValidatedGlb,
                                        onOpenIn3DEditor = viewModel::openReconstructedGlbInEditor,
                                        onReopenRecord = recon::reopenRecord,
                                        onDeleteRecord = recon::deleteRecord,
                                    )
                                }
                                CharacterStudioScreen(
                                    selectedTabIndex = state.characterTabIndex,
                                    selectedTemplateId = state.selectedTemplateId,
                                    selectedStyleFilter = state.selectedStyleFilter,
                                    customSpec = state.customCharacter,
                                    onSelectTab = viewModel::setCharacterTab,
                                    onSelectStyleFilter = viewModel::selectStyleFilter,
                                    onSelectTemplate = viewModel::selectTemplate,
                                    onUpdateCustomSpec = viewModel::updateCustomCharacter,
                                    humanToCharState = humanToCharState,
                                    humanToCharActions = h2cActions,
                                    reconState = reconState,
                                    reconActions = reconActions,
                                    latestPhase81Draft = humanToCharState.draft,
                                )
                            }

                            StudioDestination.ANIMATION_EDITOR -> AnimationEditorDestination(
                                viewModel = viewModel,
                                state = state,
                                imageAssets = assets,
                                onImportImage = {
                                    importCharacterImageLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/*"))
                                },
                                onImportModel3D = {
                                    importModel3DLauncher.launch(arrayOf("model/gltf-binary", "model/gltf+json", "application/octet-stream", "*/*"))
                                },
                                onPickTextureForMaterial = { objId, matIdx ->
                                    pendingTextureTarget = objId to matIdx
                                    importMaterialTextureLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/*"))
                                },
                                onImportAudio = { role ->
                                    pendingAudioRole = role
                                    importAudioLauncher.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream", "*/*"))
                                },
                                onImportPhonemeCsv = {
                                    importPhonemeCsvLauncher.launch(arrayOf("text/csv", "text/plain", "*/*"))
                                },
                            )

                            StudioDestination.ASSET_LIBRARY -> AssetLibraryScreen(
                                assets = assets,
                                selectedFilter = state.selectedAssetFilter,
                                onSelectFilter = viewModel::setAssetFilter,
                                onImportAsset = {
                                    importAssetLauncher.launch(arrayOf("image/*", "audio/*", "model/*", "*/*"))
                                },
                                onDeleteAsset = viewModel::deleteAsset,
                            )

                            StudioDestination.PROJECTS -> ProjectsScreen(
                                projects = projects,
                                activeProjectId = state.activeProject?.id,
                                onNewProject = { viewModel.setNewProjectDialogVisible(true) },
                                onImportProject = {
                                    openProjectJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                onOpenProject = viewModel::openProject,
                                onExportProjectJson = { project ->
                                    pendingExportProject = project
                                    val fileName = "${project.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "dxr_project" }}.dxr.json"
                                    exportProjectJsonLauncher.launch(fileName)
                                },
                                onDeleteProject = viewModel::deleteProject,
                            )

                            StudioDestination.SETTINGS -> SettingsScreen(
                                projectCount = projects.size,
                                assetCount = assets.size,
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showExportManager && state.activeProject != null) {
        val activeProj = state.activeProject!!
        val effDuration = CompositionTimelineOps.computeEffectiveDurationMs(state.scene.composition, activeProj.durationMs)
        Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            ExportManagerScreen(
                projectName = activeProj.name,
                durationMs = effDuration,
                audioClipCount = state.scene.audioScene.clips.size,
                settings = state.scene.exportSettings,
                exportResult = state.exportResult,
                onUpdateSettings = viewModel::updateExportSettings,
                onPickDestination = {
                    createExportMp4Launcher.launch(state.scene.exportSettings.sanitizedMp4FileName())
                },
                onStartExport = viewModel::startMp4Export,
                onCancelExport = viewModel::cancelMp4Export,
                onBack = viewModel::closeExportManager,
            )
        }
    }

    if (state.showNewProjectDialog) {
        NewProjectDialog(
            onDismiss = { viewModel.setNewProjectDialogVisible(false) },
            onCreate = viewModel::createProject,
        )
    }
}

@Composable
private fun AnimationEditorDestination(
    viewModel: StudioViewModel,
    state: StudioUiState,
    imageAssets: List<AssetReference>,
    onImportImage: () -> Unit,
    onImportModel3D: () -> Unit,
    onPickTextureForMaterial: (String, Int) -> Unit,
    onImportAudio: (AudioTrackRole) -> Unit,
    onImportPhonemeCsv: () -> Unit,
) {
    val actions3D = remember(viewModel, onImportModel3D, onPickTextureForMaterial) {
        buildEditor3DActions(viewModel, onImportModel3D, onPickTextureForMaterial)
    }
    val audioActions = remember(viewModel, onImportAudio, onImportPhonemeCsv) {
        buildAudioStudioActions(viewModel, onImportAudio, onImportPhonemeCsv)
    }
    val productionActions = remember(viewModel) {
        buildProductionStudioActions(viewModel)
    }
    AnimationEditorScreen(
        state = state,
        imageAssets = imageAssets,
        onCreateProject = { viewModel.setNewProjectDialogVisible(true) },
        onImportImage = onImportImage,
        onSaveProject = { viewModel.saveActiveProject(showFeedback = true) },
        onUndo = viewModel::undo,
        onRedo = viewModel::redo,
        onSwitchMode = viewModel::switchWorkspaceMode,
        onSelectTool = viewModel::selectTool,
        onTogglePivotMode = viewModel::togglePivotEditMode,
        onSelectRigPart = viewModel::selectRigPart,
        onToggleGrid = viewModel::toggleGrid,
        onToggleBackdrop = viewModel::toggleBackdrop,
        onZoomIn = { viewModel.adjustZoom(0.2f) },
        onZoomOut = { viewModel.adjustZoom(-0.2f) },
        onResetFit = viewModel::resetViewportFit,
        onPanAndZoom = viewModel::panAndZoomViewport,
        onSelectInspectorTab = viewModel::setInspectorTab,
        onSelectLayer = viewModel::selectLayer,
        onAddBlankLayer = { viewModel.addBlankLayer() },
        onCreatePuppet = viewModel::createStandardPuppet,
        onDuplicateLayer = viewModel::duplicateLayer,
        onDeleteLayer = viewModel::deleteLayer,
        onRenameLayer = viewModel::renameLayer,
        onToggleLayerVisibility = viewModel::toggleLayerVisibility,
        onToggleLayerLock = viewModel::toggleLayerLock,
        onReorderLayer = viewModel::moveLayerOrder,
        onAssignParent = viewModel::reassignParent,
        onAssignAsset = viewModel::assignAssetToLayer,
        onBeginTransform = viewModel::beginTransformGesture,
        onTransformLayer = viewModel::updateLayerTransformLive,
        onEndTransform = viewModel::endTransformGesture,
        onResetLayerTransform = viewModel::resetLayerTransform,
        onSetExpression = viewModel::setFacialExpression,
        onSetMouth = viewModel::setMouthState,
        onPlay = viewModel::play,
        onPause = viewModel::pause,
        onStop = viewModel::stopPlayback,
        onToggleLoop = viewModel::toggleLoopPlayback,
        onSeekFrame = viewModel::seekToFrame,
        onTimelineZoom = viewModel::setTimelineZoom,
        onSelectProperty = viewModel::selectProperty,
        onSelectKeyframe = viewModel::selectKeyframe,
        onInsertKeyframe = { viewModel.insertKeyframeAtCurrentFrame() },
        onDeleteKeyframe = viewModel::deleteSelectedKeyframe,
        onDuplicateKeyframe = viewModel::duplicateSelectedKeyframeToCurrentFrame,
        onSelectInterpolation = viewModel::selectInterpolationMode,
        onToggleDepthPreview = viewModel::toggleDepthPreview,
        onToggleDepthEnabled = viewModel::toggleDepthEnabled,
        onSelectPlane = viewModel::selectDepthPlane,
        onCreatePlane = viewModel::createDepthPlane,
        onRenamePlane = viewModel::renameDepthPlane,
        onDeletePlane = viewModel::deleteDepthPlane,
        onUpdatePlaneLive = viewModel::updateDepthPlaneLive,
        onTogglePlaneVisibility = viewModel::togglePlaneVisibility,
        onTogglePlaneLock = viewModel::togglePlaneLock,
        onMoveLayerToPlane = viewModel::moveLayerToPlane,
        onAssignBlendMode = viewModel::assignLayerBlendMode,
        onAutoSeparateDepth = viewModel::autoSeparateCharacterDepth,
        onUpdateCameraLive = viewModel::updateCameraLive,
        onCameraPanZoom = viewModel::cameraPanZoomLive,
        onApplyCameraPreset = viewModel::applyCameraPreset,
        onApplyMotionPreset = viewModel::applyCameraMotionPreset,
        onResetCamera = viewModel::resetCamera,
        onCenterCamera = viewModel::centerCameraScene,
        onFitCamera = viewModel::fitCameraScene,
        onSelectTimelineChannel = viewModel::setTimelineChannelMode,
        onSelectCameraProperty = viewModel::selectCameraProperty,
        onSelectCameraKeyframe = viewModel::selectCameraKeyframe,
        onInsertCameraKeyframe = { viewModel.insertCameraKeyframeAtCurrentFrame() },
        onDeleteCameraKeyframe = viewModel::deleteSelectedCameraKeyframe,
        onDuplicateCameraKeyframe = viewModel::duplicateSelectedCameraKeyframeToCurrentFrame,
        onClearCameraKeyframes = viewModel::clearCameraKeyframes,
        actions3D = actions3D,
        audioActions = audioActions,
        productionActions = productionActions,
    )
}

private fun buildEditor3DActions(
    viewModel: StudioViewModel,
    onImportModel3D: () -> Unit,
    onPickTextureForMaterial: (String, Int) -> Unit,
): Editor3DActions = Editor3DActions(
    onImportModel = onImportModel3D,
    onAddStarterMannequin = viewModel::addStarterMannequin3D,
    onSelectObject = viewModel::select3DObject,
    onDuplicateObject = viewModel::duplicate3DObject,
    onDeleteObject = viewModel::delete3DObject,
    onRenameObject = viewModel::rename3DObject,
    onToggleVisibility = viewModel::toggle3DObjectVisibility,
    onToggleLock = viewModel::toggle3DObjectLock,
    onTransformObject = viewModel::transform3DObject,
    onSelectQuality = viewModel::select3DQualityPreset,
    onOrbitPanZoom = viewModel::orbitPanZoom3DCamera,
    onUpdateCamera = viewModel::update3DCamera,
    onApplyCameraPreset = viewModel::apply3DCameraPreset,
    onInsertCameraKeyframe = viewModel::insert3DCameraKeyframe,
    onSelectBone = viewModel::select3DBone,
    onUpdateBone = viewModel::update3DBoneTransform,
    onResetPose = viewModel::reset3DPose,
    onToggleJointLimits = viewModel::toggle3DJointLimits,
    onInsertBoneKeyframe = viewModel::insert3DBoneKeyframe,
    onSelectFacialPreset = viewModel::apply3DFacialPreset,
    onUpdateFacialChannel = viewModel::update3DFacialChannel,
    onInsertFacialKeyframe = viewModel::insert3DFacialKeyframe,
    onUpdateMaterial = viewModel::update3DMaterial,
    onPickTextureForMaterial = onPickTextureForMaterial,
    onAddLight = viewModel::add3DLight,
    onUpdateLight = viewModel::update3DLight,
    onDeleteLight = viewModel::delete3DLight,
    onUpdateEnvironment = viewModel::update3DEnvironment,
    onApplyPresetClip = viewModel::apply3DPresetClip,
    onSelectClip = viewModel::select3DClip,
    onDuplicateClip = viewModel::duplicate3DClip,
    onDeleteClip = viewModel::delete3DClip,
    onToggleTrackMute = viewModel::toggle3DTrackMute,
    onSelectImportedClip = viewModel::selectImportedClip3D,
)

private fun buildAudioStudioActions(
    viewModel: StudioViewModel,
    onImportAudio: (AudioTrackRole) -> Unit,
    onImportPhonemeCsv: () -> Unit,
): AudioStudioActions = AudioStudioActions(
    onImportAudio = onImportAudio,
    onImportPhonemeCsv = onImportPhonemeCsv,
    onSelectClip = viewModel::selectAudioClip,
    onDeleteClip = viewModel::deleteAudioClip,
    onUpdateClip = viewModel::updateAudioClip,
    onUpdateTrack = viewModel::updateAudioTrack,
    onSetMasterVolume = viewModel::setMasterVolume,
    onToggleMasterMute = viewModel::toggleMasterMute,
    onToggleSync = viewModel::toggleAudioSync,
    onSetWaveformZoom = viewModel::setWaveformZoom,
    onSetFrameRate = viewModel::setProjectFrameRate,
    onToggleSingingMode = viewModel::toggleSingingMode,
    onSetSingingIntensity = viewModel::setSingingIntensity,
    onSetBeatDanceStrength = viewModel::setBeatDanceStrength,
    onSelectLipSyncMode = viewModel::selectLipSyncMode,
    onSelectViseme = viewModel::selectViseme,
    onInsertVisemeKeyframe = viewModel::insertVisemeKeyframe,
    onDeleteVisemeKeyframe = viewModel::deleteVisemeKeyframe,
    onUpdateAmplitudeConfig = viewModel::updateAmplitudeConfig,
    onSetFacialTransitionFrames = viewModel::setFacialTransitionFrames,
    onSetFacialSmoothing = viewModel::setFacialSmoothing,
    onAddPhonemeSegment = viewModel::addPhonemeSegment,
    onUpdatePhonemeViseme = viewModel::updatePhonemeViseme,
    onDeletePhonemeSegment = viewModel::deletePhonemeSegment,
    onBakePhonemesToVisemes = viewModel::bakePhonemesToVisemes,
    onSelectExpression = viewModel::selectUnifiedExpression,
    onSetExpressionIntensity = viewModel::setUnifiedExpressionIntensity,
    onInsertExpressionKeyframe = viewModel::insertExpressionKeyframe,
    onDeleteExpressionKeyframe = viewModel::deleteExpressionKeyframe,
    onSetEyeGaze = viewModel::setEyeGaze,
    onTriggerManualBlink = viewModel::triggerManualBlink,
    onInsertEyeKeyframe = viewModel::insertEyeKeyframe,
    onUpdateAutoBlink = viewModel::updateAutoBlinkConfig,
    onAnalyzeActiveAudio = viewModel::analyzeActiveAudio,
    onAddManualBeat = viewModel::addManualBeatMarker,
    onDeleteBeat = viewModel::deleteBeatMarker,
    onClearBeats = viewModel::clearAllBeats,
    onToggleSnapToBeats = viewModel::toggleSnapToBeats,
    onUpdateBeatRule = viewModel::updateBeatRule,
    onGenerateBeatKeyframes = viewModel::generateBeatKeyframes,
    onPlay = viewModel::play,
    onPause = viewModel::pause,
    onStop = viewModel::stopPlayback,
    onToggleLoop = viewModel::toggleLoopPlayback,
    onSeekFrame = viewModel::seekToFrame,
)

private fun buildProductionStudioActions(
    viewModel: StudioViewModel,
): ProductionStudioActions = ProductionStudioActions(
    onOpenExportManager = viewModel::openExportManager,
    onAddClip = viewModel::addCompositionClip,
    onRemoveClip = viewModel::removeCompositionClip,
    onMoveClip = viewModel::moveCompositionClip,
    onTrimClip = viewModel::trimCompositionClip,
    onSplitClipAtPlayhead = viewModel::splitCompositionClipAtPlayhead,
    onDuplicateClip = viewModel::duplicateCompositionClip,
    onUpdateClipSpeed = viewModel::updateCompositionClipSpeed,
    onReorderTrack = viewModel::reorderCompositionTrack,
    onToggleTrackMute = viewModel::toggleCompositionTrackMute,
    onToggleTrackVisible = viewModel::toggleCompositionTrackVisible,
    onToggleTrackLock = viewModel::toggleCompositionTrackLock,
    onUpdateTrackVolume = viewModel::updateCompositionTrackVolume,
    onUpdateTrackOpacity = viewModel::updateCompositionTrackOpacity,
    onSetPreviewQuality = viewModel::setPreviewQuality,
    onAddLyricCue = viewModel::addLyricCue,
    onUpdateLyricCue = viewModel::updateLyricCue,
    onDeleteLyricCue = viewModel::deleteLyricCue,
    onAddTransition = viewModel::addTransition,
    onUpdateTransition = viewModel::updateTransition,
    onDeleteTransition = viewModel::deleteTransition,
    onAddEffect = viewModel::addEffect,
    onUpdateEffect = viewModel::updateEffect,
    onDeleteEffect = viewModel::deleteEffect,
    onReorderEffect = viewModel::reorderEffect,
    onInsertEffectKeyframe = viewModel::insertEffectKeyframe,
)

private fun destinationIcon(destination: StudioDestination, selected: Boolean): ImageVector = when (destination) {
    StudioDestination.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
    StudioDestination.CHARACTER_STUDIO -> if (selected) Icons.Rounded.Person else Icons.Outlined.PersonOutline
    StudioDestination.ANIMATION_EDITOR -> if (selected) Icons.Rounded.MovieCreation else Icons.Outlined.MovieCreation
    StudioDestination.ASSET_LIBRARY -> if (selected) Icons.Rounded.PermMedia else Icons.Outlined.PermMedia
    StudioDestination.PROJECTS -> if (selected) Icons.Rounded.Folder else Icons.Outlined.Folder
    StudioDestination.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
}
