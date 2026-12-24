package studio.dxr.animation.core

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import studio.dxr.animation.DxrApplication
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.CameraAnimatableProperty
import studio.dxr.animation.animation.CameraKeyframe
import studio.dxr.animation.animation.DepthPlaneCategory
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.DxrCamera
import studio.dxr.animation.animation.DxrCameraController
import studio.dxr.animation.animation.DxrCameraMotionPreset
import studio.dxr.animation.animation.DxrCameraPreset
import studio.dxr.animation.animation.DxrDepthPlane
import studio.dxr.animation.animation.DxrSceneEvaluator
import studio.dxr.animation.animation.DxrSceneObject
import studio.dxr.animation.animation.EditorTool
import studio.dxr.animation.animation.EvaluatedScene25D
import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMath
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.LayerType
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.PlaybackState
import studio.dxr.animation.animation.PropertyKeyframe
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.animation.Transform2DMath
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.FacialExpression
import studio.dxr.animation.character.ReadymadeCharacterTemplate
import studio.dxr.animation.d3.BoneKeyframe
import studio.dxr.animation.d3.BoneTransform
import studio.dxr.animation.d3.Camera3DAnimChannel
import studio.dxr.animation.d3.Camera3DKeyframe
import studio.dxr.animation.d3.ClipPresetType
import studio.dxr.animation.d3.Dxr3DAnimationEvaluator
import studio.dxr.animation.d3.Dxr3DCamera
import studio.dxr.animation.d3.Dxr3DCameraPreset
import studio.dxr.animation.d3.Dxr3DEnvironment
import studio.dxr.animation.d3.Dxr3DLight
import studio.dxr.animation.d3.Dxr3DLightType
import studio.dxr.animation.d3.Dxr3DMaterialOverride
import studio.dxr.animation.d3.Dxr3DQualityPreset
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.d3.DxrAnimationClip
import studio.dxr.animation.d3.DxrFacialController
import studio.dxr.animation.d3.Evaluated3DFrame
import studio.dxr.animation.d3.FacialAnimationState3D
import studio.dxr.animation.d3.FacialControlChannel
import studio.dxr.animation.d3.FacialKeyframe
import studio.dxr.animation.d3.FacialPreset3D
import studio.dxr.animation.d3.HumanoidBone
import studio.dxr.animation.d3.Model3DImportEngine
import studio.dxr.animation.data.AssetRepository
import studio.dxr.animation.data.ProjectRepository
import java.util.UUID

sealed interface StudioEvent {
    data class Toast(val message: String, val isError: Boolean = false) : StudioEvent
}

enum class EditorInspectorTab(val label: String) {
    LAYERS("Layers"),
    CONTROLS("Puppet"),
    PLANES("Planes"),
    CAMERA("Camera"),
    SCENE_3D("Scene"),
    RIG_3D("Rig"),
    FACE_3D("Face"),
    LOOKS_3D("Looks"),
    CLIPS_3D("Clips"),
    AUDIO_STUDIO("Audio"),
    PRODUCTION("Video"),
    TIMELINE("Timeline"),
}

enum class TimelineChannelMode(val label: String) {
    OBJECT("Object"),
    CAMERA("Camera"),
}

data class StudioUiState(
    val destination: StudioDestination = StudioDestination.HOME,
    val activeProject: DxrProject? = null,
    val showNewProjectDialog: Boolean = false,
    val isImportingImage: Boolean = false,
    val scene: SceneData = SceneData(),
    val selectedLayerId: String? = null,
    val selectedPlaneId: String = DxrDepthPlane.MIDGROUND_ID,
    val selectedProperty: AnimatableProperty = AnimatableProperty.ROTATION,
    val selectedKeyframeId: String? = null,
    val selectedCameraProperty: CameraAnimatableProperty = CameraAnimatableProperty.ZOOM,
    val selectedCameraKeyframeId: String? = null,
    val timelineChannelMode: TimelineChannelMode = TimelineChannelMode.OBJECT,
    val activeInterpolation: InterpolationMode = InterpolationMode.LINEAR,
    val selectedTool: EditorTool = EditorTool.SELECT,
    val pivotEditMode: Boolean = false,
    val selectedRigPart: CharacterRigPart = CharacterRigPart.HEAD,
    val selectedExpression: FacialExpression = FacialExpression.NEUTRAL,
    val inspectorTab: EditorInspectorTab = EditorInspectorTab.LAYERS,
    val showInspector: Boolean = true,
    val showGrid: Boolean = true,
    val showDarkBackdrop: Boolean = true,
    val showDepthPreview: Boolean = false,
    val viewportZoom: Float = 1.0f,
    val viewportPanX: Float = 0f,
    val viewportPanY: Float = 0f,
    val timeline: TimelineState = TimelineState(
        selectedTrackId = TimelineState.defaultTracks().firstOrNull()?.id,
    ),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isDirty: Boolean = false,
    val loadedBitmaps: Map<String, Bitmap> = emptyMap(),
    val characterTabIndex: Int = 0,
    val selectedTemplateId: String? = null,
    val selectedStyleFilter: CharacterStyle? = null,
    val customCharacter: CustomCharacterSpec = CustomCharacterSpec(),
    val selectedAssetFilter: AssetType? = null,
    // Phase 5 Audio & Unified Facial runtime state (waveforms cached outside Room JSON)
    val waveformsByAssetId: Map<String, studio.dxr.animation.audio.WaveformData> = emptyMap(),
    val isDecodingAudio: Boolean = false,
    // Phase 6 Export Manager overlay state
    val showExportManager: Boolean = false,
    val exportResult: studio.dxr.animation.video.DxrExportResult = studio.dxr.animation.video.DxrExportResult(),
) {
    val selectedLayer: SceneLayer?
        get() = scene.layers.firstOrNull { it.id == selectedLayerId }

    val selectedPlane: DxrDepthPlane?
        get() = scene.depthPlanes.firstOrNull { it.id == selectedPlaneId } ?: scene.depthPlanes.firstOrNull()

    val facialCapabilities: studio.dxr.animation.facial.FacialCapabilities
        get() = when (activeProject?.workspaceMode) {
            WorkspaceMode.MODE_3D -> studio.dxr.animation.facial.FacialCapabilities.detectFor3D(scene.scene3D.selectedObject)
            WorkspaceMode.MODE_2_5D -> studio.dxr.animation.facial.FacialCapabilities.detectFor2DOr25D(scene.layers, is25D = true)
            else -> studio.dxr.animation.facial.FacialCapabilities.detectFor2DOr25D(scene.layers, is25D = false)
        }

    val evaluatedFacial: studio.dxr.animation.facial.EvaluatedFacialFrame
        get() = studio.dxr.animation.facial.DxrFacialEvaluator.evaluateAtFrame(
            facial = scene.facialTimeline,
            audioScene = scene.audioScene,
            waveformsByAssetId = waveformsByAssetId,
            frame = timeline.currentFrame,
            fps = timeline.fps,
            useImportedMorphs = scene.scene3D.selectedObject?.morphTargetNames?.isNotEmpty() == true,
        )

    val evaluatedLayers: List<SceneLayer>
        get() {
            val base = InterpolationMath.evaluateSceneAtFrame(scene, timeline.currentFrame)
            val ft = scene.facialTimeline
            val shouldDriveMouth = ft.visemeKeyframes.isNotEmpty() ||
                ft.phonemeSegments.isNotEmpty() ||
                ft.lipSyncMode == studio.dxr.animation.audio.LipSyncMode.AMPLITUDE ||
                scene.audioScene.singingModeEnabled
            val ef = evaluatedFacial
            val shouldDriveExpr = ft.expressionKeyframes.isNotEmpty() ||
                ft.activeExpression != studio.dxr.animation.facial.UnifiedExpression.NEUTRAL ||
                (ft.autoBlink.enabled && ef.blinkLeft > 0.72f)
            val shouldDriveMotion = ef.headRollDeg != 0f || ef.bodyBounceY != 0f
            if (!shouldDriveMouth && !shouldDriveExpr && !shouldDriveMotion) return base
            val targetMouth = ef.toMouthState2D(ft.mapping)
            val targetExpr = ef.toExpressionState2D()
            return base.map { layer ->
                var next = layer
                if (shouldDriveMouth && layer.mouthState != null) {
                    next = next.copy(isVisible = layer.mouthState == targetMouth)
                }
                if (shouldDriveExpr && layer.expressionState != null) {
                    next = next.copy(isVisible = layer.expressionState == targetExpr)
                }
                if (layer.puppetPart == PuppetPartType.HEAD && ef.headRollDeg != 0f) {
                    next = next.copy(rotationDeg = next.rotationDeg + ef.headRollDeg * 0.45f)
                }
                if (layer.puppetPart == PuppetPartType.TORSO && ef.bodyBounceY != 0f) {
                    next = next.copy(posY = next.posY + ef.bodyBounceY * 0.35f)
                }
                next
            }
        }

    val evaluatedScene25D: EvaluatedScene25D
        get() = DxrSceneEvaluator.evaluateScene(
            scene = scene.copy(layers = evaluatedLayers),
            frame = timeline.currentFrame,
            docWidth = (activeProject?.widthPx ?: 1920).toFloat(),
            docHeight = (activeProject?.heightPx ?: 1080).toFloat(),
        )

    val evaluated3DFrame: Evaluated3DFrame
        get() {
            val s3 = scene.scene3D
            val obj = s3.selectedObject
            val baseEval = Dxr3DAnimationEvaluator.evaluateClipAtFrame(
                clip = s3.activeClip,
                basePose = obj?.skeletonPose ?: studio.dxr.animation.d3.SkeletonPose(),
                baseFacial = obj?.facialState ?: FacialAnimationState3D(),
                baseCamera = s3.camera,
                frame = timeline.currentFrame,
            )
            val ft = scene.facialTimeline
            val hasUnifiedFacial = ft.visemeKeyframes.isNotEmpty() ||
                ft.expressionKeyframes.isNotEmpty() ||
                ft.eyeKeyframes.isNotEmpty() ||
                ft.phonemeSegments.isNotEmpty() ||
                ft.lipSyncMode == studio.dxr.animation.audio.LipSyncMode.AMPLITUDE ||
                scene.audioScene.singingModeEnabled ||
                scene.audioScene.beatMarkers.isNotEmpty()
            if (!hasUnifiedFacial) return baseEval
            val ef = evaluatedFacial
            val nextFacial = ef.toFacialState3D(baseEval.facialState, obj?.morphTargetNames?.isNotEmpty() == true)
            val headBase = baseEval.pose.transformFor(HumanoidBone.HEAD)
            val nextHead = headBase.copy(
                rotXDeg = (headBase.rotXDeg + ef.headPitchDeg).coerceIn(-60f, 60f),
                rotYDeg = (headBase.rotYDeg + ef.headYawDeg).coerceIn(-75f, 75f),
                rotZDeg = (headBase.rotZDeg + ef.headRollDeg).coerceIn(-45f, 45f),
            )
            val nextPose = baseEval.pose.withBoneTransform(HumanoidBone.HEAD, nextHead)
            return baseEval.copy(pose = nextPose, facialState = nextFacial)
        }

    val effectivePlaybackEndFrame: Int
        get() = (scene.playbackEndFrame ?: (timeline.totalFrames - 1)).coerceIn(0, (timeline.totalFrames - 1).coerceAtLeast(0))
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DxrApplication
    private val projectRepository: ProjectRepository = app.projectRepository
    private val assetRepository: AssetRepository = app.assetRepository

    val projects: StateFlow<List<DxrProject>> = projectRepository.projects.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val assets: StateFlow<List<AssetReference>> = assetRepository.assets.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<StudioEvent>()
    val events: SharedFlow<StudioEvent> = _events.asSharedFlow()

    private val history = CommandHistory(maxEntries = 80)
    private var pendingBeforeGesture: SceneData? = null
    private var playbackJob: Job? = null
    private var autoSaveJob: Job? = null
    private val audioEngine = studio.dxr.animation.audio.DxrAudioEngine(
        context = application,
        onAudioFocusLost = { pause() },
    )
    private val audioClock = studio.dxr.animation.audio.AudioClockController()
    private val exportController = studio.dxr.animation.video.DxrExportController(application)
    private var exportJob: Job? = null

    val humanToCharController = studio.dxr.animation.human2char.HumanToCharController(
        context = application,
        scope = viewModelScope,
        draftRepository = app.characterDraftRepository,
        assetRepository = assetRepository,
        onToast = { msg, isError -> _events.emit(StudioEvent.Toast(msg, isError)) },
    )

    val recon3DController = studio.dxr.animation.recon3d.Recon3DController(
        context = application,
        scope = viewModelScope,
        reconRepository = app.recon3DRepository,
        assetRepository = assetRepository,
        onToast = { msg, isError -> _events.emit(StudioEvent.Toast(msg, isError)) },
    )

    init {
        studio.dxr.animation.video.ExportJobStore.cleanupStaleTempFiles(application)
        viewModelScope.launch {
            exportController.state.collect { res ->
                _uiState.update { it.copy(exportResult = res) }
            }
        }
    }

    fun navigateTo(destination: StudioDestination) {
        _uiState.update { it.copy(destination = destination) }
    }

    fun setNewProjectDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showNewProjectDialog = visible) }
    }

    fun setInspectorTab(tab: EditorInspectorTab) {
        _uiState.update { it.copy(inspectorTab = tab, showInspector = true) }
    }

    fun toggleInspector() {
        _uiState.update { it.copy(showInspector = !it.showInspector) }
    }

    fun togglePivotEditMode() {
        _uiState.update { it.copy(pivotEditMode = !it.pivotEditMode) }
    }

    fun createProject(
        name: String,
        workspaceMode: WorkspaceMode,
        resolution: ResolutionPreset,
        frameRate: Int,
        durationSeconds: Int,
    ) {
        val project = DxrProject(
            name = name.trim(),
            projectVersion = 6,
            workspaceMode = workspaceMode,
            widthPx = resolution.width,
            heightPx = resolution.height,
            frameRate = frameRate,
            durationMs = durationSeconds.coerceIn(1, 3600) * 1000L,
            scene = SceneData(schemaVersion = 6),
        )
        when (val validation = ProjectValidator.validateProject(project)) {
            is ValidationResult.Invalid -> {
                viewModelScope.launch { _events.emit(StudioEvent.Toast(validation.reason, isError = true)) }
                return
            }
            ValidationResult.Valid -> Unit
        }
        viewModelScope.launch {
            val saved = projectRepository.save(project)
            openProject(saved)
            _uiState.update { it.copy(showNewProjectDialog = false) }
            _events.emit(StudioEvent.Toast("Created \"${saved.name}\""))
        }
    }

    fun openProject(project: DxrProject) {
        stopPlayback()
        history.clear()
        pendingBeforeGesture = null
        val rawScene = project.effectiveScene
        val loadedScene = if (rawScene.depthPlanes.isEmpty()) {
            rawScene.copy(depthPlanes = DxrDepthPlane.defaultPlanes())
        } else rawScene
        val totalFrames = TimelineMath.durationToTotalFrames(project.durationMs, project.frameRate)
        val defaultTracks = TimelineState.defaultTracks()
        val startFrame = loadedScene.playbackStartFrame.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
        val defaultTab = when (project.workspaceMode) {
            WorkspaceMode.MODE_2_5D -> EditorInspectorTab.PLANES
            WorkspaceMode.MODE_3D -> EditorInspectorTab.SCENE_3D
            WorkspaceMode.MODE_2D -> EditorInspectorTab.LAYERS
        }

        _uiState.update {
            it.copy(
                activeProject = project,
                scene = loadedScene,
                selectedLayerId = loadedScene.layers.maxByOrNull { l -> l.zOrder }?.id,
                selectedPlaneId = loadedScene.depthPlanes.firstOrNull { p -> p.category == DepthPlaneCategory.MIDGROUND }?.id
                    ?: loadedScene.depthPlanes.first().id,
                selectedKeyframeId = null,
                selectedCameraKeyframeId = null,
                inspectorTab = defaultTab,
                destination = StudioDestination.ANIMATION_EDITOR,
                viewportZoom = 1.0f,
                viewportPanX = 0f,
                viewportPanY = 0f,
                pivotEditMode = false,
                canUndo = false,
                canRedo = false,
                isDirty = false,
                loadedBitmaps = emptyMap(),
                timeline = TimelineState(
                    fps = project.frameRate,
                    totalFrames = totalFrames,
                    currentFrame = startFrame,
                    playbackState = PlaybackState.STOPPED,
                    zoom = 1.0f,
                    selectedTrackId = defaultTracks.firstOrNull()?.id,
                    tracks = defaultTracks,
                ),
            )
        }
        preloadProjectBitmaps(project.id, loadedScene)
        preloadProjectWaveforms(loadedScene)
        audioEngine.syncScene(loadedScene.audioScene)
    }

    private fun preloadProjectWaveforms(scene: SceneData) {
        if (scene.audioScene.clips.isEmpty()) {
            _uiState.update { it.copy(waveformsByAssetId = emptyMap()) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = mutableMapOf<String, studio.dxr.animation.audio.WaveformData>()
            for (clip in scene.audioScene.clips) {
                studio.dxr.animation.audio.AndroidAudioDecoder.loadOrDecodeWaveform(clip).getOrNull()?.let { wf ->
                    loaded[clip.assetId] = wf
                }
            }
            if (loaded.isNotEmpty()) {
                _uiState.update { it.copy(waveformsByAssetId = it.waveformsByAssetId + loaded) }
            }
        }
    }

    private fun preloadProjectBitmaps(projectId: String, scene: SceneData) {
        viewModelScope.launch {
            val neededIds = scene.layers.mapNotNull { it.assetId }.toSet()
            if (neededIds.isEmpty()) return@launch
            val matchingAssets = assets.value.filter { it.id in neededIds || it.projectId == projectId }
            val loaded = mutableMapOf<String, Bitmap>()
            for (asset in matchingAssets) {
                val path = asset.localFilePath ?: continue
                ImageImportEngine.loadPreviewBitmap(path)?.let { bmp ->
                    loaded[asset.id] = bmp
                }
            }
            if (loaded.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.activeProject?.id == projectId) {
                        state.copy(loadedBitmaps = state.loadedBitmaps + loaded)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun ensureBitmapLoaded(assetId: String) {
        if (_uiState.value.loadedBitmaps.containsKey(assetId)) return
        val asset = assets.value.firstOrNull { it.id == assetId } ?: return
        val path = asset.localFilePath ?: return
        viewModelScope.launch {
            val bmp = ImageImportEngine.loadPreviewBitmap(path) ?: return@launch
            _uiState.update { state ->
                state.copy(loadedBitmaps = state.loadedBitmaps + (assetId to bmp))
            }
        }
    }

    fun saveActiveProject(showFeedback: Boolean = true) {
        val state = _uiState.value
        val project = state.activeProject ?: return
        val assetIds = (project.assetIds + state.scene.layers.mapNotNull { it.assetId }).distinct()
        viewModelScope.launch {
            val saved = projectRepository.updateScene(project, state.scene, assetIds)
            _uiState.update { it.copy(activeProject = saved, isDirty = false) }
            if (showFeedback) {
                _events.emit(StudioEvent.Toast("Saved \"${saved.name}\""))
            }
        }
    }

    private fun scheduleAutoSave() {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(1200L)
            saveActiveProject(showFeedback = false)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            projectRepository.deleteById(projectId)
            _uiState.update { state ->
                if (state.activeProject?.id == projectId) {
                    stopPlayback()
                    history.clear()
                    state.copy(activeProject = null, scene = SceneData(), loadedBitmaps = emptyMap(), canUndo = false, canRedo = false)
                } else {
                    state
                }
            }
            _events.emit(StudioEvent.Toast("Project deleted"))
        }
    }

    fun importProjectFromSaf(uri: Uri) {
        viewModelScope.launch {
            val result = FileStorageManager.readUtf8Text(getApplication(), uri)
                .mapCatching { json -> ProjectSerializer.fromJson(json).getOrThrow() }
            result.onSuccess { imported ->
                val validation = ProjectValidator.validateProject(imported)
                if (validation is ValidationResult.Invalid) {
                    _events.emit(StudioEvent.Toast(validation.reason, isError = true))
                    return@onSuccess
                }
                val saved = projectRepository.save(imported)
                openProject(saved)
                _events.emit(StudioEvent.Toast("Opened \"${saved.name}\""))
            }.onFailure {
                _events.emit(StudioEvent.Toast("Invalid DXR project JSON file", isError = true))
            }
        }
    }

    fun exportProjectJsonToSaf(project: DxrProject, uri: Uri) {
        viewModelScope.launch {
            val payload = if (project.id == _uiState.value.activeProject?.id) {
                project.copy(scene = _uiState.value.scene)
            } else {
                project
            }
            val json = ProjectSerializer.toJson(payload)
            FileStorageManager.writeUtf8Text(getApplication(), uri, json)
                .onSuccess { _events.emit(StudioEvent.Toast("Exported project JSON (v2)")) }
                .onFailure { _events.emit(StudioEvent.Toast("Failed to write JSON file", isError = true)) }
        }
    }

    fun switchWorkspaceMode(mode: WorkspaceMode) {
        val current = _uiState.value.activeProject ?: return
        if (current.workspaceMode == mode) return
        viewModelScope.launch {
            val updated = projectRepository.updateWorkspaceMode(current, mode)
            _uiState.update { state ->
                val is3DTab = state.inspectorTab in setOf(
                    EditorInspectorTab.SCENE_3D,
                    EditorInspectorTab.RIG_3D,
                    EditorInspectorTab.FACE_3D,
                    EditorInspectorTab.LOOKS_3D,
                    EditorInspectorTab.CLIPS_3D,
                )
                val adjustedTab = when {
                    state.inspectorTab == EditorInspectorTab.AUDIO_STUDIO || state.inspectorTab == EditorInspectorTab.TIMELINE -> state.inspectorTab
                    mode == WorkspaceMode.MODE_3D && !is3DTab -> EditorInspectorTab.SCENE_3D
                    mode == WorkspaceMode.MODE_2_5D && (is3DTab || state.inspectorTab == EditorInspectorTab.CONTROLS) -> EditorInspectorTab.PLANES
                    mode == WorkspaceMode.MODE_2D && (is3DTab || state.inspectorTab == EditorInspectorTab.PLANES || state.inspectorTab == EditorInspectorTab.CAMERA) -> EditorInspectorTab.LAYERS
                    else -> state.inspectorTab
                }
                state.copy(activeProject = updated, inspectorTab = adjustedTab)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Real Image Import (PNG / JPEG / WebP -> Project-managed storage + Layer)
    // -------------------------------------------------------------------------
    fun importCharacterImageToEditor(uri: Uri, assignToSelectedLayer: Boolean = false) {
        val project = _uiState.value.activeProject
        if (project == null) {
            importAssetFromSaf(uri)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingImage = true) }
            val result = ImageImportEngine.importCharacterImage(
                context = getApplication(),
                projectId = project.id,
                sourceUri = uri,
                existingAssets = assets.value,
            )
            result.onSuccess { imported ->
                val asset = imported.asset
                if (!imported.isDuplicate) {
                    assetRepository.save(asset)
                }
                val bmp = asset.localFilePath?.let { ImageImportEngine.loadPreviewBitmap(it) }
                if (bmp != null) {
                    _uiState.update { st -> st.copy(loadedBitmaps = st.loadedBitmaps + (asset.id to bmp)) }
                }

                val selectedId = _uiState.value.selectedLayerId
                if (assignToSelectedLayer && selectedId != null) {
                    assignAssetToLayer(selectedId, asset)
                    _events.emit(StudioEvent.Toast(if (imported.isDuplicate) "Reused existing image on layer" else "Assigned \"${asset.displayName}\""))
                } else {
                    addImageLayer(asset)
                    _events.emit(StudioEvent.Toast(if (imported.isDuplicate) "Added layer from existing image" else "Imported \"${asset.displayName}\""))
                }
                _uiState.update { it.copy(isImportingImage = false) }
            }.onFailure { err ->
                _uiState.update { it.copy(isImportingImage = false) }
                _events.emit(StudioEvent.Toast(err.message ?: "Image import failed", isError = true))
            }
        }
    }

    fun importAssetFromSaf(uri: Uri) {
        val activeProjId = _uiState.value.activeProject?.id
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = FileStorageManager.inspectDocument(ctx, uri)
            if (ImageFormatValidator.isSupportedImage(info.mimeType, info.displayName) && activeProjId != null) {
                importCharacterImageToEditor(uri, assignToSelectedLayer = false)
                return@launch
            }
            FileStorageManager.tryTakePersistableReadPermission(ctx, uri)
            val type = ProjectValidator.classifyAssetType(info.mimeType, info.displayName)
            val asset = AssetReference(
                projectId = activeProjId,
                displayName = info.displayName,
                uriString = uri.toString(),
                mimeType = info.mimeType,
                assetType = type,
                sizeBytes = info.sizeBytes,
            )
            when (val validation = ProjectValidator.validateAsset(asset)) {
                is ValidationResult.Invalid -> {
                    _events.emit(StudioEvent.Toast(validation.reason, isError = true))
                    return@launch
                }
                ValidationResult.Valid -> Unit
            }
            assetRepository.save(asset)
            _events.emit(StudioEvent.Toast("Registered \"${asset.displayName}\""))
        }
    }

    fun deleteAsset(assetId: String) {
        viewModelScope.launch {
            val all = assets.value
            val target = all.firstOrNull { it.id == assetId } ?: return@launch
            val referencedByOtherProjects = projects.value.any { proj ->
                proj.effectiveScene.layers.any { it.assetId == assetId } && proj.id != target.projectId
            }
            assetRepository.deleteById(assetId)
            if (!referencedByOtherProjects) {
                ImageImportEngine.deleteAssetFileIfUnreferenced(target, all)
            }
            _uiState.update { st -> st.copy(loadedBitmaps = st.loadedBitmaps - assetId) }
            _events.emit(StudioEvent.Toast("Asset removed"))
        }
    }

    // -------------------------------------------------------------------------
    // Layer & Hierarchy Management (Undo/Redo enabled)
    // -------------------------------------------------------------------------
    private fun commitSceneChange(label: String, transform: SceneData.() -> SceneData) {
        val before = _uiState.value.scene
        val after = before.transform()
        if (before == after) return
        history.record(label, before, after)
        _uiState.update {
            it.copy(
                scene = after,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                isDirty = true,
            )
        }
        scheduleAutoSave()
    }

    fun addImageLayer(asset: AssetReference) {
        val project = _uiState.value.activeProject ?: return
        val maxZ = _uiState.value.scene.layers.maxOfOrNull { it.zOrder } ?: -1
        val aspect = if (asset.widthPx > 0 && asset.heightPx > 0) {
            asset.widthPx.toFloat() / asset.heightPx.toFloat()
        } else 1f
        val baseH = (project.heightPx * 0.45f).coerceIn(180f, 640f)
        val baseW = (baseH * aspect).coerceIn(120f, project.widthPx * 0.75f)
        val layer = SceneLayer(
            name = asset.displayName.substringBeforeLast('.').ifBlank { "Image Layer" },
            assetId = asset.id,
            posX = project.widthPx / 2f,
            posY = project.heightPx / 2f,
            width = baseW,
            height = baseH,
            zOrder = maxZ + 1,
            layerType = LayerType.IMAGE,
        )
        commitSceneChange("Add image layer") { copy(layers = layers + layer) }
        _uiState.update { it.copy(selectedLayerId = layer.id) }
    }

    fun addBlankLayer(name: String = "New Layer", partType: PuppetPartType? = null) {
        val project = _uiState.value.activeProject ?: return
        val maxZ = _uiState.value.scene.layers.maxOfOrNull { it.zOrder } ?: -1
        val layer = SceneLayer(
            name = partType?.label ?: name,
            posX = project.widthPx / 2f,
            posY = project.heightPx / 2f,
            width = 160f,
            height = 160f,
            zOrder = maxZ + 1,
            layerType = if (partType != null) LayerType.PUPPET_PART else LayerType.IMAGE,
            puppetPart = partType,
        )
        commitSceneChange("Create layer") { copy(layers = layers + layer) }
        _uiState.update { it.copy(selectedLayerId = layer.id) }
    }

    fun createStandardPuppet() {
        val project = _uiState.value.activeProject ?: return
        val existingIds = _uiState.value.scene.layers.map { it.id }.toSet()
        val template = Transform2DMath.createStandardPuppetHierarchy(
            project.widthPx.toFloat(),
            project.heightPx.toFloat(),
        ).filterNot { it.id in existingIds }

        if (template.isEmpty()) {
            viewModelScope.launch { _events.emit(StudioEvent.Toast("Standard puppet hierarchy already exists in this project.")) }
            return
        }
        commitSceneChange("Create puppet skeleton") { copy(layers = layers + template) }
        _uiState.update { it.copy(selectedLayerId = template.firstOrNull { l -> l.puppetPart == PuppetPartType.HEAD }?.id ?: template.first().id) }
        viewModelScope.launch { _events.emit(StudioEvent.Toast("Added 21-part puppet hierarchy — assign images or animate joints!")) }
    }

    fun selectLayer(layerId: String?) {
        _uiState.update { it.copy(selectedLayerId = layerId) }
    }

    fun deleteLayer(layerId: String) {
        val current = _uiState.value.scene
        if (current.layers.none { it.id == layerId }) return
        val deleted = current.layers.first { it.id == layerId }
        commitSceneChange("Delete layer") {
            val remaining = layers
                .filterNot { it.id == layerId }
                .map { if (it.parentId == layerId) it.copy(parentId = deleted.parentId) else it }
            copy(
                layers = remaining,
                keyframes = keyframes.filterNot { it.layerId == layerId },
            )
        }
        _uiState.update { st ->
            if (st.selectedLayerId == layerId) {
                st.copy(selectedLayerId = st.scene.layers.maxByOrNull { l -> l.zOrder }?.id)
            } else st
        }
    }

    fun duplicateLayer(layerId: String) {
        val source = _uiState.value.scene.layers.firstOrNull { it.id == layerId } ?: return
        val maxZ = _uiState.value.scene.layers.maxOfOrNull { it.zOrder } ?: 0
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = "${source.name} Copy",
            posX = source.posX + 28f,
            posY = source.posY + 28f,
            zOrder = maxZ + 1,
        )
        commitSceneChange("Duplicate layer") { copy(layers = layers + copy) }
        _uiState.update { it.copy(selectedLayerId = copy.id) }
    }

    fun renameLayer(layerId: String, newName: String) {
        val clean = newName.trim().take(48)
        if (clean.isEmpty()) return
        commitSceneChange("Rename layer") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(name = clean) else it })
        }
    }

    fun assignAssetToLayer(layerId: String, asset: AssetReference) {
        ensureBitmapLoaded(asset.id)
        commitSceneChange("Assign image to layer") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(assetId = asset.id) else it })
        }
    }

    fun toggleLayerVisibility(layerId: String) {
        commitSceneChange("Toggle visibility") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(isVisible = !it.isVisible) else it })
        }
    }

    fun toggleLayerLock(layerId: String) {
        commitSceneChange("Toggle lock") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(isLocked = !it.isLocked) else it })
        }
    }

    fun moveLayerOrder(layerId: String, delta: Int) {
        val sorted = Transform2DMath.sortedByZOrder(_uiState.value.scene.layers).toMutableList()
        val idx = sorted.indexOfFirst { it.id == layerId }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (target == idx) return
        val item = sorted.removeAt(idx)
        sorted.add(target, item)
        val reindexed = sorted.mapIndexed { index, layer -> layer.copy(zOrder = index) }
        commitSceneChange("Reorder layers") { copy(layers = reindexed) }
    }

    fun reassignParent(layerId: String, newParentId: String?) {
        val layers = _uiState.value.scene.layers
        if (Transform2DMath.wouldCreateCycle(layers, layerId, newParentId)) {
            viewModelScope.launch {
                _events.emit(StudioEvent.Toast("Cannot assign parent: circular hierarchy prevented.", isError = true))
            }
            return
        }
        commitSceneChange("Change parent") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(parentId = newParentId) else it })
        }
    }

    fun assignPuppetPart(layerId: String, partType: PuppetPartType?) {
        commitSceneChange("Assign puppet part") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(puppetPart = partType) else it })
        }
    }

    // Smooth gesture / slider transforms coalesced into a single undo entry
    fun beginTransformGesture() {
        if (pendingBeforeGesture == null) {
            pendingBeforeGesture = _uiState.value.scene
        }
    }

    fun endTransformGesture(label: String = "Transform layer") {
        val before = pendingBeforeGesture ?: return
        pendingBeforeGesture = null
        val after = _uiState.value.scene
        if (before != after) {
            history.record(label, before, after)
            _uiState.update {
                it.copy(canUndo = history.canUndo, canRedo = history.canRedo, isDirty = true)
            }
            scheduleAutoSave()
        }
    }

    fun updateLayerTransformLive(layerId: String, transform: SceneLayer.() -> SceneLayer) {
        if (pendingBeforeGesture == null) {
            pendingBeforeGesture = _uiState.value.scene
        }
        _uiState.update { state ->
            val updatedLayers = state.scene.layers.map {
                if (it.id == layerId && !it.isLocked) it.transform() else it
            }
            state.copy(scene = state.scene.copy(layers = updatedLayers))
        }
    }

    fun updateLayerPivot(layerId: String, pivotX: Float, pivotY: Float) {
        val px = pivotX.coerceIn(0f, 1f)
        val py = pivotY.coerceIn(0f, 1f)
        updateLayerTransformLive(layerId) { copy(pivotX = px, pivotY = py) }
    }

    fun resetLayerTransform(layerId: String) {
        val project = _uiState.value.activeProject ?: return
        val layer = _uiState.value.scene.layers.firstOrNull { it.id == layerId } ?: return
        if (layer.isLocked) return
        commitSceneChange("Reset transform") {
            copy(
                layers = layers.map {
                    if (it.id == layerId) {
                        it.copy(
                            posX = if (it.parentId == null) project.widthPx / 2f else it.posX,
                            posY = if (it.parentId == null) project.heightPx / 2f else it.posY,
                            rotationDeg = 0f,
                            scaleX = 1f,
                            scaleY = 1f,
                            opacity = 1f,
                        )
                    } else it
                },
            )
        }
    }

    // Facial expressions & mouth states (wired to replaceable facial variant layers)
    fun setFacialExpression(stateValue: FacialExpressionState) {
        commitSceneChange("Set facial expression") {
            val updated = layers.map { layer ->
                if (layer.expressionState != null) {
                    layer.copy(isVisible = layer.expressionState == stateValue)
                } else {
                    layer
                }
            }
            copy(activeExpression = stateValue, layers = updated)
        }
    }

    fun setMouthState(mouthValue: MouthState) {
        commitSceneChange("Set mouth state") {
            val updated = layers.map { layer ->
                if (layer.mouthState != null) {
                    layer.copy(isVisible = layer.mouthState == mouthValue)
                } else {
                    layer
                }
            }
            copy(activeMouth = mouthValue, layers = updated)
        }
    }

    // Undo / Redo
    fun undo() {
        val prev = history.undo() ?: return
        _uiState.update {
            it.copy(
                scene = prev,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                isDirty = true,
            )
        }
        scheduleAutoSave()
    }

    fun redo() {
        val next = history.redo() ?: return
        _uiState.update {
            it.copy(
                scene = next,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                isDirty = true,
            )
        }
        scheduleAutoSave()
    }

    // -------------------------------------------------------------------------
    // Viewport controls
    // -------------------------------------------------------------------------
    fun selectTool(tool: EditorTool) {
        _uiState.update { it.copy(selectedTool = tool) }
    }

    fun selectRigPart(part: CharacterRigPart) {
        _uiState.update { it.copy(selectedRigPart = part) }
        val match = when (part) {
            CharacterRigPart.HEAD -> PuppetPartType.HEAD
            CharacterRigPart.NECK -> PuppetPartType.NECK
            CharacterRigPart.BODY -> PuppetPartType.TORSO
            CharacterRigPart.LEFT_ARM -> PuppetPartType.LEFT_UPPER_ARM
            CharacterRigPart.RIGHT_ARM -> PuppetPartType.RIGHT_UPPER_ARM
            CharacterRigPart.LEFT_HAND -> PuppetPartType.LEFT_HAND
            CharacterRigPart.RIGHT_HAND -> PuppetPartType.RIGHT_HAND
            CharacterRigPart.LEFT_LEG -> PuppetPartType.LEFT_UPPER_LEG
            CharacterRigPart.RIGHT_LEG -> PuppetPartType.RIGHT_UPPER_LEG
            CharacterRigPart.EYES -> PuppetPartType.LEFT_EYE
            CharacterRigPart.EYEBROWS -> PuppetPartType.EYEBROWS
            CharacterRigPart.MOUTH -> PuppetPartType.MOUTH
            CharacterRigPart.FACIAL_EXPRESSIONS -> PuppetPartType.HEAD
        }
        _uiState.value.scene.layers.firstOrNull { it.puppetPart == match }?.let { selectLayer(it.id) }
    }

    fun selectExpression(expression: FacialExpression) {
        _uiState.update { it.copy(selectedExpression = expression) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleBackdrop() {
        _uiState.update { it.copy(showDarkBackdrop = !it.showDarkBackdrop) }
    }

    fun panAndZoomViewport(panDeltaX: Float, panDeltaY: Float, zoomFactor: Float) {
        _uiState.update {
            it.copy(
                viewportZoom = (it.viewportZoom * zoomFactor).coerceIn(0.35f, 4.0f),
                viewportPanX = it.viewportPanX + panDeltaX,
                viewportPanY = it.viewportPanY + panDeltaY,
            )
        }
    }

    fun adjustZoom(delta: Float) {
        _uiState.update { it.copy(viewportZoom = (it.viewportZoom + delta).coerceIn(0.35f, 4.0f)) }
    }

    fun resetViewportFit() {
        _uiState.update { it.copy(viewportZoom = 1.0f, viewportPanX = 0f, viewportPanY = 0f) }
    }

    // -------------------------------------------------------------------------
    // Keyframes & Interpolation Engine
    // -------------------------------------------------------------------------
    fun selectProperty(property: AnimatableProperty) {
        _uiState.update { it.copy(selectedProperty = property) }
    }

    fun selectInterpolationMode(mode: InterpolationMode) {
        val st = _uiState.value
        if (st.timelineChannelMode == TimelineChannelMode.CAMERA && st.selectedCameraKeyframeId != null) {
            val ckfId = st.selectedCameraKeyframeId
            commitSceneChange("Change camera interpolation") {
                copy(cameraKeyframes = cameraKeyframes.map { if (it.id == ckfId) it.copy(interpolation = mode) else it })
            }
        } else if (st.selectedKeyframeId != null) {
            val kfId = st.selectedKeyframeId
            commitSceneChange("Change interpolation") {
                copy(keyframes = keyframes.map { if (it.id == kfId) it.copy(interpolation = mode) else it })
            }
        }
        _uiState.update { it.copy(activeInterpolation = mode) }
    }

    fun selectKeyframe(keyframeId: String?) {
        val kf = _uiState.value.scene.keyframes.firstOrNull { it.id == keyframeId }
        _uiState.update {
            it.copy(
                selectedKeyframeId = keyframeId,
                activeInterpolation = kf?.interpolation ?: it.activeInterpolation,
                selectedProperty = kf?.property ?: it.selectedProperty,
            )
        }
        if (kf != null) seekToFrame(kf.frame)
    }

    fun insertKeyframeAtCurrentFrame(property: AnimatableProperty = _uiState.value.selectedProperty) {
        val state = _uiState.value
        val layer = state.selectedLayer ?: run {
            viewModelScope.launch { _events.emit(StudioEvent.Toast("Select a layer first to add a keyframe.")) }
            return
        }
        val evaluated = InterpolationMath.evaluateLayerAtFrame(layer, state.scene.keyframes, state.timeline.currentFrame)
        val value = InterpolationMath.valueOfProperty(evaluated, property)
        val frame = state.timeline.currentFrame
        val existing = state.scene.keyframes.firstOrNull {
            it.layerId == layer.id && it.property == property && it.frame == frame
        }
        val kf = existing?.copy(value = value, interpolation = state.activeInterpolation)
            ?: PropertyKeyframe(
                layerId = layer.id,
                property = property,
                frame = frame,
                value = value,
                interpolation = state.activeInterpolation,
            )
        commitSceneChange("Insert keyframe") {
            val cleaned = keyframes.filterNot { it.id == existing?.id }
            copy(keyframes = (cleaned + kf).sortedBy { it.frame })
        }
        _uiState.update { it.copy(selectedKeyframeId = kf.id) }
    }

    fun deleteSelectedKeyframe() {
        val kfId = _uiState.value.selectedKeyframeId ?: return
        commitSceneChange("Delete keyframe") {
            copy(keyframes = keyframes.filterNot { it.id == kfId })
        }
        _uiState.update { it.copy(selectedKeyframeId = null) }
    }

    fun duplicateSelectedKeyframeToCurrentFrame() {
        val state = _uiState.value
        val source = state.scene.keyframes.firstOrNull { it.id == state.selectedKeyframeId } ?: return
        val targetFrame = state.timeline.currentFrame
        val copy = source.copy(id = UUID.randomUUID().toString(), frame = targetFrame)
        commitSceneChange("Duplicate keyframe") {
            val cleaned = keyframes.filterNot { it.layerId == source.layerId && it.property == source.property && it.frame == targetFrame }
            copy(keyframes = (cleaned + copy).sortedBy { it.frame })
        }
        _uiState.update { it.copy(selectedKeyframeId = copy.id) }
    }

    // -------------------------------------------------------------------------
    // Phase 3: 2.5D Depth Planes, Blend Modes, Camera & Motion Presets
    // -------------------------------------------------------------------------
    fun toggleDepthPreview() {
        _uiState.update { it.copy(showDepthPreview = !it.showDepthPreview) }
    }

    fun toggleDepthEnabled() {
        commitSceneChange("Toggle 2.5D depth") { copy(depthEnabled = !depthEnabled) }
    }

    fun selectDepthPlane(planeId: String) {
        _uiState.update { it.copy(selectedPlaneId = planeId) }
    }

    fun createDepthPlane(name: String, category: DepthPlaneCategory = DepthPlaneCategory.CUSTOM, depthZ: Float = 120f) {
        val clean = name.trim().ifBlank { "Plane ${_uiState.value.scene.depthPlanes.size + 1}" }.take(32)
        val maxSort = _uiState.value.scene.depthPlanes.maxOfOrNull { it.sortOrder } ?: 0
        val parallax = when (category) {
            DepthPlaneCategory.BACKGROUND -> 0.5f
            DepthPlaneCategory.MIDGROUND -> 1.0f
            DepthPlaneCategory.FOREGROUND -> 1.4f
            DepthPlaneCategory.CUSTOM -> (1f + depthZ / 1000f).coerceIn(0.25f, 2.2f)
        }
        val plane = DxrDepthPlane(
            name = clean,
            category = category,
            baseDepthZ = depthZ.coerceIn(-1500f, 700f),
            parallaxMultiplier = parallax,
            sortOrder = maxSort + 1,
        )
        commitSceneChange("Create depth plane") { copy(depthPlanes = depthPlanes + plane) }
        _uiState.update { it.copy(selectedPlaneId = plane.id) }
    }

    fun renameDepthPlane(planeId: String, newName: String) {
        val clean = newName.trim().take(32)
        if (clean.isEmpty()) return
        commitSceneChange("Rename depth plane") {
            copy(depthPlanes = depthPlanes.map { if (it.id == planeId) it.copy(name = clean) else it })
        }
    }

    fun deleteDepthPlane(planeId: String) {
        val planes = _uiState.value.scene.depthPlanes
        if (planes.size <= 1) {
            viewModelScope.launch { _events.emit(StudioEvent.Toast("At least one depth plane must remain.", isError = true)) }
            return
        }
        val fallback = planes.firstOrNull { it.id != planeId && it.category == DepthPlaneCategory.MIDGROUND }
            ?: planes.first { it.id != planeId }
        commitSceneChange("Delete depth plane") {
            copy(
                depthPlanes = depthPlanes.filterNot { it.id == planeId },
                layers = layers.map { if (it.planeId == planeId) it.copy(planeId = fallback.id) else it },
            )
        }
        _uiState.update { st ->
            if (st.selectedPlaneId == planeId) st.copy(selectedPlaneId = fallback.id) else st
        }
    }

    fun updateDepthPlaneLive(planeId: String, transform: DxrDepthPlane.() -> DxrDepthPlane) {
        if (pendingBeforeGesture == null) {
            pendingBeforeGesture = _uiState.value.scene
        }
        _uiState.update { state ->
            state.copy(
                scene = state.scene.copy(
                    depthPlanes = state.scene.depthPlanes.map { if (it.id == planeId) it.transform() else it },
                ),
            )
        }
    }

    fun togglePlaneVisibility(planeId: String) {
        commitSceneChange("Toggle plane visibility") {
            copy(depthPlanes = depthPlanes.map { if (it.id == planeId) it.copy(isVisible = !it.isVisible) else it })
        }
    }

    fun togglePlaneLock(planeId: String) {
        commitSceneChange("Toggle plane lock") {
            copy(depthPlanes = depthPlanes.map { if (it.id == planeId) it.copy(isLocked = !it.isLocked) else it })
        }
    }

    fun moveLayerToPlane(layerId: String, targetPlaneId: String) {
        if (_uiState.value.scene.depthPlanes.none { it.id == targetPlaneId }) return
        commitSceneChange("Move layer to depth plane") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(planeId = targetPlaneId) else it })
        }
    }

    fun assignLayerBlendMode(layerId: String, blendMode: DxrBlendMode) {
        commitSceneChange("Change blend mode") {
            copy(layers = layers.map { if (it.id == layerId) it.copy(blendMode = blendMode) else it })
        }
    }

    fun autoSeparateCharacterDepth() {
        val scene = _uiState.value.scene
        if (scene.layers.none { it.puppetPart != null }) {
            viewModelScope.launch { _events.emit(StudioEvent.Toast("No puppet parts found yet — assign parts or adjust Z depth manually.")) }
            return
        }
        commitSceneChange("Separate character depth") {
            copy(layers = DxrSceneEvaluator.suggestCharacterDepthSeparation(layers, depthPlanes))
        }
        viewModelScope.launch { _events.emit(StudioEvent.Toast("Separated puppet parts across foreground & midground depth offsets.")) }
    }

    // Camera live editing & presets
    fun updateCameraLive(transform: DxrCamera.() -> DxrCamera) {
        if (pendingBeforeGesture == null) {
            pendingBeforeGesture = _uiState.value.scene
        }
        _uiState.update { state ->
            state.copy(scene = state.scene.copy(camera = state.scene.camera.transform().sanitized()))
        }
    }

    fun cameraPanZoomLive(dx: Float, dy: Float, zoomFactor: Float) {
        updateCameraLive {
            copy(
                posX = posX + dx,
                posY = posY + dy,
                zoom = zoom * zoomFactor,
            )
        }
    }

    fun applyCameraPreset(preset: DxrCameraPreset) {
        commitSceneChange("Camera preset: ${preset.label}") {
            copy(camera = DxrCameraController.applyPreset(camera, preset))
        }
    }

    fun resetCamera() {
        commitSceneChange("Reset camera") { copy(camera = DxrCameraController.reset()) }
    }

    fun centerCameraScene() {
        commitSceneChange("Center scene") { copy(camera = DxrCameraController.centerScene(camera)) }
    }

    fun fitCameraScene() {
        val st = _uiState.value
        val project = st.activeProject ?: return
        val planeMap = st.scene.depthPlanes.associateBy { it.id }
        val objs = st.scene.layers.map { DxrSceneObject.fromLayer(it, planeMap[it.planeId]) }
        commitSceneChange("Fit scene to camera") {
            copy(camera = DxrCameraController.fitScene(camera, project.widthPx.toFloat(), project.heightPx.toFloat(), objs))
        }
    }

    // Camera Keyframes & Motion Presets
    fun setTimelineChannelMode(mode: TimelineChannelMode) {
        _uiState.update { it.copy(timelineChannelMode = mode) }
    }

    fun selectCameraProperty(property: CameraAnimatableProperty) {
        _uiState.update { it.copy(selectedCameraProperty = property) }
    }

    fun selectCameraKeyframe(keyframeId: String?) {
        val kf = _uiState.value.scene.cameraKeyframes.firstOrNull { it.id == keyframeId }
        _uiState.update {
            it.copy(
                selectedCameraKeyframeId = keyframeId,
                activeInterpolation = kf?.interpolation ?: it.activeInterpolation,
                selectedCameraProperty = kf?.property ?: it.selectedCameraProperty,
                timelineChannelMode = if (kf != null) TimelineChannelMode.CAMERA else it.timelineChannelMode,
            )
        }
        if (kf != null) seekToFrame(kf.frame)
    }

    fun insertCameraKeyframeAtCurrentFrame(property: CameraAnimatableProperty = _uiState.value.selectedCameraProperty) {
        val st = _uiState.value
        val frame = st.timeline.currentFrame
        val evalCam = DxrSceneEvaluator.evaluateCameraAtFrame(st.scene.camera, st.scene.cameraKeyframes, frame)
        val value = DxrCameraController.valueOfProperty(evalCam, property)
        val existing = st.scene.cameraKeyframes.firstOrNull { it.property == property && it.frame == frame }
        val kf = existing?.copy(value = value, interpolation = st.activeInterpolation)
            ?: CameraKeyframe(
                property = property,
                frame = frame,
                value = value,
                interpolation = st.activeInterpolation,
            )
        commitSceneChange("Insert camera keyframe") {
            val cleaned = cameraKeyframes.filterNot { it.id == existing?.id }
            copy(cameraKeyframes = (cleaned + kf).sortedBy { it.frame })
        }
        _uiState.update { it.copy(selectedCameraKeyframeId = kf.id) }
    }

    fun deleteSelectedCameraKeyframe() {
        val ckfId = _uiState.value.selectedCameraKeyframeId ?: return
        commitSceneChange("Delete camera keyframe") {
            copy(cameraKeyframes = cameraKeyframes.filterNot { it.id == ckfId })
        }
        _uiState.update { it.copy(selectedCameraKeyframeId = null) }
    }

    fun duplicateSelectedCameraKeyframeToCurrentFrame() {
        val st = _uiState.value
        val source = st.scene.cameraKeyframes.firstOrNull { it.id == st.selectedCameraKeyframeId } ?: return
        val targetFrame = st.timeline.currentFrame
        val copy = source.copy(id = UUID.randomUUID().toString(), frame = targetFrame)
        commitSceneChange("Duplicate camera keyframe") {
            val cleaned = cameraKeyframes.filterNot { it.property == source.property && it.frame == targetFrame }
            copy(cameraKeyframes = (cleaned + copy).sortedBy { it.frame })
        }
        _uiState.update { it.copy(selectedCameraKeyframeId = copy.id) }
    }

    fun applyCameraMotionPreset(preset: DxrCameraMotionPreset) {
        val st = _uiState.value
        val start = st.scene.playbackStartFrame
        val end = st.effectivePlaybackEndFrame.coerceAtLeast(start + 12)
        val generated = DxrCameraController.generateMotionPresetKeyframes(preset, st.scene.camera, start, end)
        commitSceneChange("Motion preset: ${preset.label}") {
            val propsReplaced = generated.map { it.property }.toSet()
            val preserved = cameraKeyframes.filterNot { it.property in propsReplaced }
            copy(cameraKeyframes = (preserved + generated).sortedBy { it.frame })
        }
        _uiState.update {
            it.copy(
                timelineChannelMode = TimelineChannelMode.CAMERA,
                selectedCameraKeyframeId = generated.firstOrNull()?.id,
            )
        }
        viewModelScope.launch {
            _events.emit(StudioEvent.Toast("Applied \"${preset.label}\" (${generated.size} editable camera keys)"))
        }
    }

    fun clearCameraKeyframes() {
        if (_uiState.value.scene.cameraKeyframes.isEmpty()) return
        commitSceneChange("Clear camera keyframes") { copy(cameraKeyframes = emptyList()) }
        _uiState.update { it.copy(selectedCameraKeyframeId = null) }
    }

    // -------------------------------------------------------------------------
    // Monotonic Frame-Rate-Aware Playback Engine
    // -------------------------------------------------------------------------
    fun toggleLoopPlayback() {
        commitSceneChange("Toggle loop") { copy(loopPlayback = !loopPlayback) }
    }

    fun setPlaybackRange(startFrame: Int, endFrame: Int) {
        val maxFrame = (_uiState.value.timeline.totalFrames - 1).coerceAtLeast(0)
        val s = startFrame.coerceIn(0, maxFrame)
        val e = endFrame.coerceIn(s, maxFrame)
        commitSceneChange("Set playback range") { copy(playbackStartFrame = s, playbackEndFrame = e) }
    }

    fun play() {
        if (_uiState.value.timeline.playbackState == PlaybackState.PLAYING) return
        val initialState = _uiState.value
        val fps = initialState.timeline.fps.coerceAtLeast(1)
        val startRange = initialState.scene.playbackStartFrame.coerceIn(0, (initialState.timeline.totalFrames - 1).coerceAtLeast(0))
        val endRange = initialState.effectivePlaybackEndFrame
        val originFrame = initialState.timeline.currentFrame.coerceIn(startRange, endRange)
        val startMs = TimelineMath.frameToMs(startRange, fps)
        val endMs = TimelineMath.frameToMs(endRange, fps).coerceAtLeast(startMs + 16L)
        val originMs = TimelineMath.frameToMs(originFrame, fps)

        audioClock.start(originMs, startMs, endMs, initialState.scene.loopPlayback)
        audioEngine.play(initialState.scene.audioScene, originMs)
        _uiState.update { it.copy(timeline = it.timeline.copy(playbackState = PlaybackState.PLAYING)) }
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                val st = _uiState.value
                if (st.timeline.playbackState != PlaybackState.PLAYING) break
                val liveFps = st.timeline.fps.coerceAtLeast(1)
                val authAudioMs = audioEngine.readAuthoritativeTimelineMs(st.scene.audioScene)
                val (curMs, reachedEnd) = audioClock.sampleTimelineMs(authAudioMs)
                audioEngine.updatePlaybackForTimeline(st.scene.audioScene, curMs)

                val nextFrame = audioClock.timelineMsToFrame(curMs, liveFps, startRange, endRange)
                if (reachedEnd) {
                    audioEngine.pauseAll()
                    _uiState.update {
                        it.copy(
                            timeline = it.timeline.copy(
                                currentFrame = endRange,
                                playbackState = PlaybackState.PAUSED,
                            ),
                        )
                    }
                    break
                }

                if (nextFrame != st.timeline.currentFrame) {
                    _uiState.update { it.copy(timeline = it.timeline.copy(currentFrame = nextFrame)) }
                }
                delay(8L)
            }
        }
    }

    fun pause() {
        playbackJob?.cancel()
        playbackJob = null
        val st = _uiState.value
        val curMs = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        audioClock.pause(curMs)
        audioEngine.pauseAll()
        _uiState.update { it.copy(timeline = it.timeline.copy(playbackState = PlaybackState.PAUSED)) }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        val st = _uiState.value
        val startFrame = st.scene.playbackStartFrame
        val resetMs = TimelineMath.frameToMs(startFrame, st.timeline.fps)
        audioClock.stop(resetMs)
        audioEngine.stopAll(st.scene.audioScene, resetMs)
        _uiState.update {
            it.copy(
                timeline = it.timeline.copy(
                    playbackState = PlaybackState.STOPPED,
                    currentFrame = TimelineMath.clampFrame(startFrame, it.timeline.totalFrames),
                ),
            )
        }
    }

    fun seekToFrame(frame: Int) {
        val st = _uiState.value
        val clamped = TimelineMath.clampFrame(frame, st.timeline.totalFrames)
        val ms = TimelineMath.frameToMs(clamped, st.timeline.fps)
        audioClock.seek(ms)
        audioEngine.seek(st.scene.audioScene, ms)
        _uiState.update { state ->
            state.copy(timeline = state.timeline.copy(currentFrame = clamped))
        }
    }

    fun setTimelineZoom(zoom: Float) {
        _uiState.update { state ->
            state.copy(timeline = state.timeline.copy(zoom = zoom.coerceIn(0.5f, 3.0f)))
        }
    }

    fun selectTrack(trackId: String) {
        _uiState.update { state ->
            state.copy(timeline = state.timeline.copy(selectedTrackId = trackId))
        }
    }

    // Character Studio (Phase 1 preserved)
    fun setCharacterTab(index: Int) {
        _uiState.update { it.copy(characterTabIndex = index) }
    }

    fun selectStyleFilter(style: CharacterStyle?) {
        _uiState.update { it.copy(selectedStyleFilter = style) }
    }

    fun selectTemplate(template: ReadymadeCharacterTemplate) {
        _uiState.update {
            it.copy(
                selectedTemplateId = template.id,
                customCharacter = it.customCharacter.copy(
                    name = template.name,
                    style = template.style,
                    bodyType = template.bodyType,
                    facialStructure = template.facialStructure,
                    hairStyle = template.hairStyle,
                    outfitStyle = template.outfitStyle,
                    outfitColorHex = template.primaryHex,
                    accentColorHex = template.accentHex,
                ),
            )
        }
    }

    fun updateCustomCharacter(transform: CustomCharacterSpec.() -> CustomCharacterSpec) {
        _uiState.update { it.copy(customCharacter = it.customCharacter.transform()) }
    }

    fun setAssetFilter(type: AssetType?) {
        _uiState.update { it.copy(selectedAssetFilter = type) }
    }

    // -------------------------------------------------------------------------
    // Phase 4: Real-Time 3D Engine, GLB/glTF Import, Rigging, Facial & Clips
    // -------------------------------------------------------------------------
    fun import3DModelFromSaf(uri: Uri) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            val result = Model3DImportEngine.importModelFromSaf(
                context = getApplication(),
                projectId = project.id,
                sourceUri = uri,
                existingAssets = assets.value,
            )
            result.onSuccess { imported ->
                if (!imported.isDuplicate) assetRepository.save(imported.asset)
                commitSceneChange("Import 3D model") {
                    copy(
                        scene3D = scene3D.copy(
                            objects = scene3D.objects + imported.sceneObject,
                            selectedObjectId = imported.sceneObject.id,
                        ),
                    )
                }
                val warnNote = if (imported.parsed.warnings.isNotEmpty()) " (${imported.parsed.warnings.size} warning(s))" else ""
                _events.emit(StudioEvent.Toast("Imported \"${imported.sceneObject.name}\"$warnNote"))
            }.onFailure { err ->
                _events.emit(StudioEvent.Toast(err.message ?: "3D model import failed", isError = true))
            }
        }
    }

    fun addStarterMannequin3D() {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            val result = Model3DImportEngine.ensureStarterMannequin(getApplication(), project.id)
            result.onSuccess { imported ->
                assetRepository.save(imported.asset)
                val offsetIndex = _uiState.value.scene.scene3D.objects.size
                val obj = imported.sceneObject.copy(
                    name = if (offsetIndex == 0) "DXR Mannequin" else "DXR Mannequin ${offsetIndex + 1}",
                    posX = if (offsetIndex == 0) 0f else (offsetIndex * 0.9f),
                )
                commitSceneChange("Add starter mannequin") {
                    copy(
                        scene3D = scene3D.copy(
                            objects = scene3D.objects + obj,
                            selectedObjectId = obj.id,
                        ),
                    )
                }
                _events.emit(StudioEvent.Toast("Added real GLB v2 \"${obj.name}\""))
            }.onFailure { err ->
                _events.emit(StudioEvent.Toast(err.message ?: "Failed to create starter mannequin", isError = true))
            }
        }
    }

    fun openReconstructedGlbInEditor(record: studio.dxr.animation.recon3d.ReconAssetRecord) {
        val glbPath = record.primaryGlbPath
        val glbFile = java.io.File(glbPath)
        if (!glbFile.exists() || glbFile.length() <= 0L) {
            viewModelScope.launch {
                _events.emit(StudioEvent.Toast("GLB file missing on disk. Rebuild first.", isError = true))
            }
            return
        }
        viewModelScope.launch {
            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { glbFile.readBytes() }
            val report = studio.dxr.animation.recon3d.GlbStructureValidator.validate(glbFile.name, bytes)
            if (!report.isValid) {
                _events.emit(StudioEvent.Toast("GLB validation failed: ${report.issues.firstOrNull()}", isError = true))
                return@launch
            }
            val asset = AssetReference(
                displayName = "${record.name}.glb",
                uriString = "file://${glbFile.absolutePath}",
                mimeType = "model/gltf-binary",
                assetType = AssetType.MODEL_3D,
                sizeBytes = glbFile.length(),
                localFilePath = glbFile.absolutePath,
            )
            assetRepository.save(asset)
            if (_uiState.value.activeProject == null) {
                createProject(
                    name = "${record.name} 3D Scene",
                    workspaceMode = WorkspaceMode.MODE_3D,
                    resolution = ResolutionPreset.HD_1080P,
                    frameRate = 30,
                    durationSeconds = 10,
                )
            }
            val offsetIdx = _uiState.value.scene.scene3D.objects.size
            val sceneObj = studio.dxr.animation.d3.Dxr3DSceneObject(
                id = "recon_${record.id.take(12)}_${offsetIdx}",
                name = record.name,
                assetId = asset.id,
                localFilePath = glbFile.absolutePath,
                vertexCount = record.vertexCount,
                posX = if (offsetIdx == 0) 0f else offsetIdx * 0.9f,
                isBuiltInMannequin = false,
                isVisible = true,
            )
            commitSceneChange("Add reconstructed 3D character") {
                copy(
                    scene3D = scene3D.copy(
                        objects = scene3D.objects + sceneObj,
                        selectedObjectId = sceneObj.id,
                    ),
                )
            }
            switchWorkspaceMode(WorkspaceMode.MODE_3D)
            navigateTo(StudioDestination.ANIMATION_EDITOR)
            _events.emit(StudioEvent.Toast("Loaded \"${record.name}\" into Filament 3D Editor"))
        }
    }

    fun select3DObject(objectId: String) {
        _uiState.update { st -> st.copy(scene = st.scene.copy(scene3D = st.scene.scene3D.copy(selectedObjectId = objectId))) }
    }

    fun duplicate3DObject(objectId: String) {
        val source = _uiState.value.scene.scene3D.objects.firstOrNull { it.id == objectId } ?: return
        val copy = source.copy(id = UUID.randomUUID().toString(), name = "${source.name} Copy", posX = source.posX + 0.65f)
        commitSceneChange("Duplicate 3D object") {
            copy(scene3D = scene3D.copy(objects = scene3D.objects + copy, selectedObjectId = copy.id))
        }
    }

    fun delete3DObject(objectId: String) {
        commitSceneChange("Delete 3D object") {
            val remaining = scene3D.objects.filterNot { it.id == objectId }
            copy(
                scene3D = scene3D.copy(
                    objects = remaining,
                    selectedObjectId = if (scene3D.selectedObjectId == objectId) remaining.firstOrNull()?.id else scene3D.selectedObjectId,
                ),
            )
        }
    }

    fun rename3DObject(objectId: String, newName: String) {
        commitSceneChange("Rename 3D object") {
            copy(scene3D = scene3D.copy(objects = scene3D.objects.map { if (it.id == objectId) it.copy(name = newName) else it }))
        }
    }

    fun toggle3DObjectVisibility(objectId: String) {
        commitSceneChange("Toggle 3D visibility") {
            copy(scene3D = scene3D.copy(objects = scene3D.objects.map { if (it.id == objectId) it.copy(isVisible = !it.isVisible) else it }))
        }
    }

    fun toggle3DObjectLock(objectId: String) {
        commitSceneChange("Toggle 3D lock") {
            copy(scene3D = scene3D.copy(objects = scene3D.objects.map { if (it.id == objectId) it.copy(isLocked = !it.isLocked) else it }))
        }
    }

    fun transform3DObject(objectId: String, transform: Dxr3DSceneObject.() -> Dxr3DSceneObject) {
        commitSceneChange("Transform 3D object") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { if (it.id == objectId && !it.isLocked) it.transform() else it },
                ),
            )
        }
    }

    fun select3DQualityPreset(preset: Dxr3DQualityPreset) {
        commitSceneChange("3D quality: ${preset.label}") {
            copy(scene3D = scene3D.copy(qualityPreset = preset))
        }
    }

    fun orbitPanZoom3DCamera(deltaYaw: Float, deltaPitch: Float, zoomFactor: Float, panX: Float, panY: Float) {
        _uiState.update { st ->
            val cam = st.scene.scene3D.camera
            val next = cam.copy(
                yawDeg = (cam.yawDeg + deltaYaw) % 360f,
                pitchDeg = (cam.pitchDeg + deltaPitch).coerceIn(-85f, 85f),
                distance = (cam.distance / zoomFactor.coerceAtLeast(0.1f)).coerceIn(0.4f, 25f),
                orthoHalfHeight = (cam.orthoHalfHeight / zoomFactor.coerceAtLeast(0.1f)).coerceIn(0.25f, 16f),
                targetX = cam.targetX + panX,
                targetY = (cam.targetY + panY).coerceIn(-2f, 5f),
            )
            st.copy(scene = st.scene.copy(scene3D = st.scene.scene3D.copy(camera = next)), isDirty = true)
        }
        scheduleAutoSave()
    }

    fun update3DCamera(transform: Dxr3DCamera.() -> Dxr3DCamera) {
        commitSceneChange("Update 3D camera") {
            copy(scene3D = scene3D.copy(camera = scene3D.camera.transform()))
        }
    }

    fun apply3DCameraPreset(preset: Dxr3DCameraPreset) {
        commitSceneChange("3D camera: ${preset.label}") {
            copy(scene3D = scene3D.copy(camera = scene3D.camera.withPreset(preset)))
        }
    }

    fun insert3DCameraKeyframe() {
        val st = _uiState.value
        val frame = st.timeline.currentFrame
        val cam = st.scene.scene3D.camera
        val interp = st.activeInterpolation
        val newKeys = Camera3DAnimChannel.entries.map { ch ->
            Camera3DKeyframe(channel = ch, frame = frame, value = Dxr3DAnimationEvaluator.valueOfCameraChannel(cam, ch), interpolation = interp)
        }
        commitSceneChange("Keyframe 3D camera") {
            val active = ensureActive3DClip()
            val cleaned = active.cameraKeyframes.filterNot { it.frame == frame }
            val updated = active.copy(cameraKeyframes = (cleaned + newKeys).sortedBy { it.frame })
            copy(scene3D = replaceOrAddClip(scene3D, updated))
        }
    }

    fun select3DBone(bone: HumanoidBone) {
        _uiState.update { st -> st.copy(scene = st.scene.copy(scene3D = st.scene.scene3D.copy(selectedBone = bone))) }
    }

    fun update3DBoneTransform(bone: HumanoidBone, transform: BoneTransform) {
        val targetId = _uiState.value.scene.scene3D.selectedObject?.id ?: return
        commitSceneChange("Pose ${bone.label}") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == targetId && !obj.isLocked) {
                            obj.copy(activeImportedClipIndex = null, skeletonPose = obj.skeletonPose.withBoneTransform(bone, transform))
                        } else obj
                    },
                ),
            )
        }
    }

    fun reset3DPose() {
        val targetId = _uiState.value.scene.scene3D.selectedObject?.id ?: return
        commitSceneChange("Reset 3D pose") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == targetId) obj.copy(activeImportedClipIndex = null, skeletonPose = obj.skeletonPose.reset()) else obj
                    },
                ),
            )
        }
    }

    fun toggle3DJointLimits(enabled: Boolean) {
        val targetId = _uiState.value.scene.scene3D.selectedObject?.id ?: return
        commitSceneChange("Toggle joint limits") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == targetId) obj.copy(skeletonPose = obj.skeletonPose.copy(enforceJointLimits = enabled)) else obj
                    },
                ),
            )
        }
    }

    fun insert3DBoneKeyframe() {
        val st = _uiState.value
        val bone = st.scene.scene3D.selectedBone
        val obj = st.scene.scene3D.selectedObject ?: return
        val frame = st.timeline.currentFrame
        val bt = obj.skeletonPose.transformFor(bone)
        val kf = BoneKeyframe(bone = bone, frame = frame, transform = bt, interpolation = st.activeInterpolation)
        commitSceneChange("Keyframe ${bone.label}") {
            val active = ensureActive3DClip()
            val cleaned = active.boneKeyframes.filterNot { it.bone == bone && it.frame == frame }
            val updated = active.copy(boneKeyframes = (cleaned + kf).sortedBy { it.frame })
            copy(scene3D = replaceOrAddClip(scene3D, updated))
        }
    }

    fun apply3DFacialPreset(preset: FacialPreset3D) {
        val targetId = _uiState.value.scene.scene3D.selectedObject?.id ?: return
        val weights = DxrFacialController.presetWeights(preset)
        commitSceneChange("Expression: ${preset.label}") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == targetId) obj.copy(facialState = obj.facialState.copy(weights = weights, activePreset = preset)) else obj
                    },
                ),
            )
        }
    }

    fun update3DFacialChannel(channel: FacialControlChannel, weight: Float) {
        val targetId = _uiState.value.scene.scene3D.selectedObject?.id ?: return
        commitSceneChange("Facial: ${channel.label}") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == targetId) obj.copy(facialState = obj.facialState.withWeight(channel, weight)) else obj
                    },
                ),
            )
        }
    }

    fun insert3DFacialKeyframe(channel: FacialControlChannel) {
        val st = _uiState.value
        val obj = st.scene.scene3D.selectedObject ?: return
        val frame = st.timeline.currentFrame
        val kf = FacialKeyframe(channel = channel, frame = frame, weight = obj.facialState.weightOf(channel), interpolation = st.activeInterpolation)
        commitSceneChange("Keyframe ${channel.label}") {
            val active = ensureActive3DClip()
            val cleaned = active.facialKeyframes.filterNot { it.channel == channel && it.frame == frame }
            val updated = active.copy(facialKeyframes = (cleaned + kf).sortedBy { it.frame })
            copy(scene3D = replaceOrAddClip(scene3D, updated))
        }
    }

    fun update3DMaterial(objectId: String, materialIndex: Int, transform: Dxr3DMaterialOverride.() -> Dxr3DMaterialOverride) {
        commitSceneChange("Edit PBR material") {
            copy(
                scene3D = scene3D.copy(
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == objectId) {
                            obj.copy(
                                materialOverrides = obj.materialOverrides.map { m ->
                                    if (m.materialIndex == materialIndex) m.transform() else m
                                },
                            )
                        } else obj
                    },
                ),
            )
        }
    }

    fun assign3DMaterialTextureFromSaf(objectId: String, materialIndex: Int, uri: Uri) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            Model3DImportEngine.copyTextureOverrideFromSaf(getApplication(), project.id, uri)
                .onSuccess { path ->
                    update3DMaterial(objectId, materialIndex) { copy(overrideBaseColorTexturePath = path) }
                    _events.emit(StudioEvent.Toast("Applied texture override"))
                }
                .onFailure { err ->
                    _events.emit(StudioEvent.Toast(err.message ?: "Texture load failed", isError = true))
                }
        }
    }

    fun add3DLight(type: Dxr3DLightType) {
        val light = Dxr3DLight(
            name = "${type.label} ${_uiState.value.scene.scene3D.lights.size + 1}",
            type = type,
            intensity = when (type) {
                Dxr3DLightType.DIRECTIONAL -> 80_000f
                Dxr3DLightType.SPOT -> 45_000f
                Dxr3DLightType.POINT -> 25_000f
            },
            castShadows = type == Dxr3DLightType.DIRECTIONAL,
        )
        commitSceneChange("Add ${type.label} light") {
            copy(scene3D = scene3D.copy(lights = scene3D.lights + light))
        }
    }

    fun update3DLight(lightId: String, transform: Dxr3DLight.() -> Dxr3DLight) {
        commitSceneChange("Update light") {
            copy(scene3D = scene3D.copy(lights = scene3D.lights.map { if (it.id == lightId) it.transform() else it }))
        }
    }

    fun delete3DLight(lightId: String) {
        commitSceneChange("Delete light") {
            copy(scene3D = scene3D.copy(lights = scene3D.lights.filterNot { it.id == lightId }))
        }
    }

    fun update3DEnvironment(transform: Dxr3DEnvironment.() -> Dxr3DEnvironment) {
        commitSceneChange("Update environment") {
            copy(scene3D = scene3D.copy(environment = scene3D.environment.transform()))
        }
    }

    fun apply3DPresetClip(preset: ClipPresetType) {
        val fps = _uiState.value.timeline.fps
        val clip = Dxr3DAnimationEvaluator.createPresetClip(preset, fps)
        commitSceneChange("Add clip: ${preset.label}") {
            copy(
                playbackEndFrame = maxOf(playbackEndFrame ?: clip.durationFrames, clip.durationFrames - 1),
                scene3D = scene3D.copy(
                    clips = scene3D.clips + clip,
                    activeClipId = clip.id,
                    objects = scene3D.objects.map { obj ->
                        if (obj.id == scene3D.selectedObject?.id) obj.copy(activeImportedClipIndex = null) else obj
                    },
                ),
            )
        }
        viewModelScope.launch {
            _events.emit(StudioEvent.Toast("Created editable \"${preset.label}\" clip (${clip.boneKeyframes.size + clip.facialKeyframes.size} keys)"))
        }
    }

    fun select3DClip(clipId: String) {
        _uiState.update { st -> st.copy(scene = st.scene.copy(scene3D = st.scene.scene3D.copy(activeClipId = clipId))) }
    }

    fun duplicate3DClip(clipId: String) {
        val source = _uiState.value.scene.scene3D.clips.firstOrNull { it.id == clipId } ?: return
        val copy = source.copy(id = UUID.randomUUID().toString(), name = "${source.name} Copy")
        commitSceneChange("Duplicate clip") {
            copy(scene3D = scene3D.copy(clips = scene3D.clips + copy, activeClipId = copy.id))
        }
    }

    fun delete3DClip(clipId: String) {
        commitSceneChange("Delete clip") {
            val remaining = scene3D.clips.filterNot { it.id == clipId }
            copy(scene3D = scene3D.copy(clips = remaining, activeClipId = if (scene3D.activeClipId == clipId) remaining.firstOrNull()?.id else scene3D.activeClipId))
        }
    }

    fun toggle3DTrackMute(clipId: String, trackId: String) {
        commitSceneChange("Toggle track mute") {
            copy(
                scene3D = scene3D.copy(
                    clips = scene3D.clips.map { clip ->
                        if (clip.id == clipId) {
                            clip.copy(tracks = clip.tracks.map { t -> if (t.id == trackId) t.copy(muted = !t.muted) else t })
                        } else clip
                    },
                ),
            )
        }
    }

    fun selectImportedClip3D(objectId: String, clipIndex: Int?) {
        commitSceneChange("Select imported glTF clip") {
            copy(scene3D = scene3D.copy(objects = scene3D.objects.map { if (it.id == objectId) it.copy(activeImportedClipIndex = clipIndex) else it }))
        }
    }

    private fun SceneData.ensureActive3DClip(): DxrAnimationClip =
        scene3D.activeClip ?: DxrAnimationClip(name = "Custom Clip", durationFrames = 60, fps = _uiState.value.timeline.fps)

    private fun replaceOrAddClip(scene3D: studio.dxr.animation.d3.Dxr3DScene, updated: DxrAnimationClip): studio.dxr.animation.d3.Dxr3DScene {
        val exists = scene3D.clips.any { it.id == updated.id }
        val nextClips = if (exists) scene3D.clips.map { if (it.id == updated.id) updated else it } else scene3D.clips + updated
        return scene3D.copy(clips = nextClips, activeClipId = updated.id)
    }

    // -------------------------------------------------------------------------
    // Phase 5: Audio Engine, Waveform, Lip-Sync, Expression, Eye & Beat Sync
    // -------------------------------------------------------------------------
    fun importAudioFromSaf(uri: Uri, role: studio.dxr.animation.audio.AudioTrackRole) {
        val project = _uiState.value.activeProject
        val trackId = when (role) {
            studio.dxr.animation.audio.AudioTrackRole.VOCAL -> studio.dxr.animation.audio.DxrAudioScene.VOCAL_TRACK_ID
            studio.dxr.animation.audio.AudioTrackRole.SFX, studio.dxr.animation.audio.AudioTrackRole.VOICEOVER -> studio.dxr.animation.audio.DxrAudioScene.SFX_TRACK_ID
            else -> studio.dxr.animation.audio.DxrAudioScene.MUSIC_TRACK_ID
        }
        _uiState.update { it.copy(isDecodingAudio = true) }
        viewModelScope.launch {
            val res = studio.dxr.animation.audio.AndroidAudioDecoder.importFromSaf(
                context = getApplication(),
                uri = uri,
                projectId = project?.id,
                role = role,
                trackId = trackId,
                sensitivity = _uiState.value.scene.audioScene.analysisSensitivity,
            )
            _uiState.update { it.copy(isDecodingAudio = false) }
            res.onSuccess { imported ->
                assetRepository.save(imported.asset)
                _uiState.update { st ->
                    st.copy(waveformsByAssetId = st.waveformsByAssetId + (imported.clip.assetId to imported.waveform))
                }
                commitSceneChange("Import audio: ${imported.clip.displayName}") {
                    val nextBeats = (audioScene.beatMarkers + imported.analysis.detectedBeats).sortedBy { it.timeMs }
                    copy(
                        audioScene = audioScene.copy(
                            clips = audioScene.clips + imported.clip,
                            selectedClipId = imported.clip.id,
                            analysisByAssetId = audioScene.analysisByAssetId + (imported.clip.assetId to imported.analysis),
                            beatMarkers = nextBeats,
                        ),
                    )
                }
                audioEngine.syncScene(_uiState.value.scene.audioScene)
                val msg = imported.warning ?: "Imported ${imported.clip.format.displayName} (${imported.analysis.detectedBeats.size} onsets detected)"
                _events.emit(StudioEvent.Toast(msg))
            }.onFailure { err ->
                _events.emit(StudioEvent.Toast("Audio import failed: ${err.message}", isError = true))
            }
        }
    }

    fun importPhonemeCsvFromSaf(uri: Uri) {
        viewModelScope.launch {
            val result = FileStorageManager.readUtf8Text(getApplication(), uri)
                .mapCatching { txt -> studio.dxr.animation.facial.PhonemeToVisemeMapper.parseCsvSegments(txt).getOrThrow() }
            result.onSuccess { segments ->
                commitSceneChange("Import phoneme timings") {
                    copy(facialTimeline = facialTimeline.copy(lipSyncMode = studio.dxr.animation.audio.LipSyncMode.PHONEME, phonemeSegments = segments))
                }
                _events.emit(StudioEvent.Toast("Imported ${segments.size} phoneme segments"))
            }.onFailure { err ->
                _events.emit(StudioEvent.Toast(err.message ?: "Invalid phoneme CSV file", isError = true))
            }
        }
    }

    fun selectAudioClip(clipId: String) {
        _uiState.update { st ->
            st.copy(scene = st.scene.copy(audioScene = st.scene.audioScene.copy(selectedClipId = clipId)))
        }
    }

    fun deleteAudioClip(clipId: String) {
        commitSceneChange("Delete audio clip") {
            val remaining = audioScene.clips.filterNot { it.id == clipId }
            copy(
                audioScene = audioScene.copy(
                    clips = remaining,
                    selectedClipId = if (audioScene.selectedClipId == clipId) remaining.firstOrNull()?.id else audioScene.selectedClipId,
                ),
            )
        }
        audioEngine.syncScene(_uiState.value.scene.audioScene)
    }

    fun updateAudioClip(clipId: String, transform: studio.dxr.animation.audio.AudioClip.() -> studio.dxr.animation.audio.AudioClip) {
        commitSceneChange("Update audio clip") {
            copy(audioScene = audioScene.copy(clips = audioScene.clips.map { if (it.id == clipId) it.transform() else it }))
        }
        audioEngine.applyVolumes(_uiState.value.scene.audioScene)
    }

    fun updateAudioTrack(trackId: String, transform: studio.dxr.animation.audio.AudioTrackConfig.() -> studio.dxr.animation.audio.AudioTrackConfig) {
        commitSceneChange("Update audio track") {
            copy(audioScene = audioScene.copy(tracks = audioScene.tracks.map { if (it.id == trackId) it.transform() else it }))
        }
        audioEngine.applyVolumes(_uiState.value.scene.audioScene)
    }

    fun setMasterVolume(volume: Float) {
        commitSceneChange("Set master volume") { copy(audioScene = audioScene.copy(masterVolume = volume.coerceIn(0f, 1.5f))) }
        audioEngine.applyVolumes(_uiState.value.scene.audioScene)
    }

    fun toggleMasterMute() {
        commitSceneChange("Toggle master mute") { copy(audioScene = audioScene.copy(masterMuted = !audioScene.masterMuted)) }
        audioEngine.applyVolumes(_uiState.value.scene.audioScene)
    }

    fun toggleAudioSync() {
        commitSceneChange("Toggle audio sync") { copy(audioScene = audioScene.copy(syncEnabled = !audioScene.syncEnabled)) }
    }

    fun setWaveformZoom(zoom: Float) {
        _uiState.update { st ->
            st.copy(scene = st.scene.copy(audioScene = st.scene.audioScene.copy(timelineWaveformZoom = zoom.coerceIn(0.4f, 4.0f))))
        }
    }

    fun setProjectFrameRate(fps: Int) {
        if (fps !in ProjectValidator.supportedFrameRates) return
        val project = _uiState.value.activeProject ?: return
        val totalFrames = TimelineMath.durationToTotalFrames(project.durationMs, fps)
        val curFrame = _uiState.value.timeline.currentFrame.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
        val updated = project.copy(frameRate = fps)
        viewModelScope.launch { projectRepository.save(updated) }
        _uiState.update { st ->
            st.copy(
                activeProject = updated,
                timeline = st.timeline.copy(fps = fps, totalFrames = totalFrames, currentFrame = curFrame),
            )
        }
    }

    fun toggleSingingMode(enabled: Boolean) {
        commitSceneChange("Toggle singing mode") { copy(audioScene = audioScene.copy(singingModeEnabled = enabled)) }
    }

    fun setSingingIntensity(value: Float) {
        commitSceneChange("Set singing intensity") { copy(audioScene = audioScene.copy(singingIntensity = value.coerceIn(0f, 1f))) }
    }

    fun setBeatDanceStrength(value: Float) {
        commitSceneChange("Set beat motion strength") { copy(audioScene = audioScene.copy(beatDanceStrength = value.coerceIn(0f, 1f))) }
    }

    fun selectLipSyncMode(mode: studio.dxr.animation.audio.LipSyncMode) {
        commitSceneChange("Lip-sync mode: ${mode.label}") { copy(facialTimeline = facialTimeline.copy(lipSyncMode = mode)) }
    }

    fun selectViseme(viseme: studio.dxr.animation.facial.DxrViseme) {
        _uiState.update { st ->
            st.copy(scene = st.scene.copy(facialTimeline = st.scene.facialTimeline.copy(activeViseme = viseme)))
        }
    }

    fun insertVisemeKeyframe(viseme: studio.dxr.animation.facial.DxrViseme) {
        val rawFrame = _uiState.value.timeline.currentFrame
        val frame = if (_uiState.value.scene.audioScene.snapToBeats) {
            studio.dxr.animation.audio.AudioWaveformAnalyzer.snapFrameToNearestBeat(rawFrame, _uiState.value.timeline.fps, _uiState.value.scene.audioScene.beatMarkers)
        } else rawFrame
        commitSceneChange("Set viseme key") {
            val cleaned = facialTimeline.visemeKeyframes.filterNot { it.frame == frame }
            val next = cleaned + studio.dxr.animation.facial.VisemeKeyframe(
                frame = frame,
                viseme = viseme,
                transitionFrames = facialTimeline.defaultTransitionFrames,
                interpolation = _uiState.value.activeInterpolation,
            )
            copy(facialTimeline = facialTimeline.copy(activeViseme = viseme, visemeKeyframes = next.sortedBy { it.frame }))
        }
    }

    fun deleteVisemeKeyframe(id: String) {
        commitSceneChange("Delete viseme key") {
            copy(facialTimeline = facialTimeline.copy(visemeKeyframes = facialTimeline.visemeKeyframes.filterNot { it.id == id }))
        }
    }

    fun updateAmplitudeConfig(transform: studio.dxr.animation.audio.AmplitudeLipSyncConfig.() -> studio.dxr.animation.audio.AmplitudeLipSyncConfig) {
        commitSceneChange("Update amplitude lip-sync") {
            copy(facialTimeline = facialTimeline.copy(amplitudeConfig = facialTimeline.amplitudeConfig.transform()))
        }
    }

    fun setFacialTransitionFrames(frames: Int) {
        commitSceneChange("Set facial transition") {
            copy(facialTimeline = facialTimeline.copy(defaultTransitionFrames = frames.coerceIn(1, 12)))
        }
    }

    fun setFacialSmoothing(value: Float) {
        commitSceneChange("Set facial smoothing") {
            copy(facialTimeline = facialTimeline.copy(smoothing = value.coerceIn(0f, 0.92f)))
        }
    }

    fun addPhonemeSegment(phoneme: String, startMs: Long, endMs: Long) {
        val seg = studio.dxr.animation.facial.PhonemeSegment(
            phoneme = phoneme.uppercase(),
            startMs = startMs.coerceAtLeast(0L),
            endMs = endMs.coerceAtLeast(startMs + 80L),
            userEdited = true,
        )
        commitSceneChange("Add phoneme segment") {
            copy(facialTimeline = facialTimeline.copy(phonemeSegments = (facialTimeline.phonemeSegments + seg).sortedBy { it.startMs }))
        }
    }

    fun updatePhonemeViseme(segmentId: String, viseme: studio.dxr.animation.facial.DxrViseme) {
        commitSceneChange("Update phoneme viseme") {
            copy(
                facialTimeline = facialTimeline.copy(
                    phonemeSegments = facialTimeline.phonemeSegments.map {
                        if (it.id == segmentId) it.copy(mappedViseme = viseme, userEdited = true) else it
                    },
                ),
            )
        }
    }

    fun deletePhonemeSegment(segmentId: String) {
        commitSceneChange("Delete phoneme segment") {
            copy(facialTimeline = facialTimeline.copy(phonemeSegments = facialTimeline.phonemeSegments.filterNot { it.id == segmentId }))
        }
    }

    fun bakePhonemesToVisemes() {
        val st = _uiState.value
        val baked = studio.dxr.animation.facial.PhonemeToVisemeMapper.convertSegmentsToVisemeKeyframes(
            segments = st.scene.facialTimeline.phonemeSegments,
            fps = st.timeline.fps,
            transitionFrames = st.scene.facialTimeline.defaultTransitionFrames,
        )
        if (baked.isEmpty()) {
            viewModelScope.launch { _events.emit(StudioEvent.Toast("No phoneme segments to bake", isError = true)) }
            return
        }
        commitSceneChange("Bake phonemes to visemes") {
            copy(facialTimeline = facialTimeline.copy(visemeKeyframes = baked))
        }
        viewModelScope.launch { _events.emit(StudioEvent.Toast("Generated ${baked.size} editable viseme keys")) }
    }

    fun selectUnifiedExpression(expr: studio.dxr.animation.facial.UnifiedExpression) {
        commitSceneChange("Expression: ${expr.label}") {
            copy(facialTimeline = facialTimeline.copy(activeExpression = expr))
        }
    }

    fun setUnifiedExpressionIntensity(value: Float) {
        commitSceneChange("Expression intensity") {
            copy(facialTimeline = facialTimeline.copy(activeExpressionIntensity = value.coerceIn(0f, 1f)))
        }
    }

    fun insertExpressionKeyframe(expr: studio.dxr.animation.facial.UnifiedExpression) {
        val frame = _uiState.value.timeline.currentFrame
        commitSceneChange("Add expression key") {
            val cleaned = facialTimeline.expressionKeyframes.filterNot { it.frame == frame }
            val next = cleaned + studio.dxr.animation.facial.ExpressionKeyframe(
                frame = frame,
                expression = expr,
                intensity = facialTimeline.activeExpressionIntensity,
                transitionFrames = facialTimeline.defaultTransitionFrames.coerceAtLeast(2),
                interpolation = _uiState.value.activeInterpolation,
            )
            copy(facialTimeline = facialTimeline.copy(activeExpression = expr, expressionKeyframes = next.sortedBy { it.frame }))
        }
    }

    fun deleteExpressionKeyframe(id: String) {
        commitSceneChange("Delete expression key") {
            copy(facialTimeline = facialTimeline.copy(expressionKeyframes = facialTimeline.expressionKeyframes.filterNot { it.id == id }))
        }
    }

    fun setEyeGaze(lookX: Float, lookY: Float, focusDepth: Float) {
        _uiState.update { st ->
            st.copy(
                scene = st.scene.copy(
                    facialTimeline = st.scene.facialTimeline.copy(
                        eyeLookX = lookX.coerceIn(-1f, 1f),
                        eyeLookY = lookY.coerceIn(-1f, 1f),
                        eyeFocusDepth = focusDepth.coerceIn(0.2f, 5f),
                    ),
                ),
            )
        }
    }

    fun triggerManualBlink(doubleBlink: Boolean) {
        val f = _uiState.value.timeline.currentFrame
        val keys = mutableListOf(
            studio.dxr.animation.facial.EyeKeyframe(frame = f, lookX = _uiState.value.scene.facialTimeline.eyeLookX, lookY = _uiState.value.scene.facialTimeline.eyeLookY, blinkLeft = 0f, blinkRight = 0f),
            studio.dxr.animation.facial.EyeKeyframe(frame = f + 2, lookX = _uiState.value.scene.facialTimeline.eyeLookX, lookY = _uiState.value.scene.facialTimeline.eyeLookY, blinkLeft = 1f, blinkRight = 1f),
            studio.dxr.animation.facial.EyeKeyframe(frame = f + 4, lookX = _uiState.value.scene.facialTimeline.eyeLookX, lookY = _uiState.value.scene.facialTimeline.eyeLookY, blinkLeft = 0f, blinkRight = 0f),
        )
        if (doubleBlink) {
            keys += studio.dxr.animation.facial.EyeKeyframe(frame = f + 7, blinkLeft = 1f, blinkRight = 1f)
            keys += studio.dxr.animation.facial.EyeKeyframe(frame = f + 9, blinkLeft = 0f, blinkRight = 0f)
        }
        commitSceneChange(if (doubleBlink) "Add double blink" else "Add blink") {
            copy(facialTimeline = facialTimeline.copy(eyeKeyframes = (facialTimeline.eyeKeyframes + keys).sortedBy { it.frame }))
        }
    }

    fun insertEyeKeyframe() {
        val f = _uiState.value.timeline.currentFrame
        val ft = _uiState.value.scene.facialTimeline
        commitSceneChange("Add eye gaze key") {
            val cleaned = facialTimeline.eyeKeyframes.filterNot { it.frame == f }
            copy(
                facialTimeline = facialTimeline.copy(
                    eyeKeyframes = (cleaned + studio.dxr.animation.facial.EyeKeyframe(frame = f, lookX = ft.eyeLookX, lookY = ft.eyeLookY, focusDepth = ft.eyeFocusDepth)).sortedBy { it.frame },
                ),
            )
        }
    }

    fun updateAutoBlinkConfig(transform: studio.dxr.animation.facial.AutoBlinkConfig.() -> studio.dxr.animation.facial.AutoBlinkConfig) {
        commitSceneChange("Update auto-blink") {
            copy(facialTimeline = facialTimeline.copy(autoBlink = facialTimeline.autoBlink.transform()))
        }
    }

    fun analyzeActiveAudio(sensitivity: Float) {
        val st = _uiState.value
        val clip = st.scene.audioScene.selectedClip
        val wf = clip?.let { st.waveformsByAssetId[it.assetId] }
        if (clip == null || wf == null) {
            commitSceneChange("Set analysis sensitivity") {
                copy(audioScene = audioScene.copy(analysisSensitivity = sensitivity.coerceIn(0.1f, 0.95f)))
            }
            return
        }
        val analysis = studio.dxr.animation.audio.AudioWaveformAnalyzer.analyzeWaveform(wf, sensitivity = sensitivity.coerceIn(0.1f, 0.95f))
        commitSceneChange("Analyze audio onsets") {
            val manualBeats = audioScene.beatMarkers.filter { it.isManual }
            val merged = (manualBeats + analysis.detectedBeats).sortedBy { it.timeMs }
            copy(
                audioScene = audioScene.copy(
                    analysisSensitivity = sensitivity.coerceIn(0.1f, 0.95f),
                    analysisByAssetId = audioScene.analysisByAssetId + (clip.assetId to analysis),
                    beatMarkers = merged,
                ),
            )
        }
        viewModelScope.launch {
            _events.emit(StudioEvent.Toast("Detected ${analysis.detectedBeats.size} onsets • BPM est. ${analysis.estimatedBpm?.toInt() ?: "N/A"}"))
        }
    }

    fun addManualBeatMarker() {
        val st = _uiState.value
        val ms = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        val beat = studio.dxr.animation.audio.AudioBeatMarker(timeMs = ms, strength = 1.0f, label = "Manual", isManual = true)
        commitSceneChange("Add manual beat") {
            copy(audioScene = audioScene.copy(beatMarkers = (audioScene.beatMarkers + beat).sortedBy { it.timeMs }))
        }
    }

    fun deleteBeatMarker(id: String) {
        commitSceneChange("Delete beat marker") {
            copy(audioScene = audioScene.copy(beatMarkers = audioScene.beatMarkers.filterNot { it.id == id }))
        }
    }

    fun clearAllBeats() {
        commitSceneChange("Clear beat markers") {
            copy(audioScene = audioScene.copy(beatMarkers = emptyList()))
        }
    }

    fun toggleSnapToBeats(enabled: Boolean) {
        commitSceneChange("Toggle snap to beats") { copy(audioScene = audioScene.copy(snapToBeats = enabled)) }
    }

    fun updateBeatRule(ruleId: String, transform: studio.dxr.animation.audio.BeatTriggerRule.() -> studio.dxr.animation.audio.BeatTriggerRule) {
        commitSceneChange("Update beat rule") {
            copy(audioScene = audioScene.copy(beatTriggerRules = audioScene.beatTriggerRules.map { if (it.id == ruleId) it.transform() else it }))
        }
    }

    fun generateBeatKeyframes() {
        val st = _uiState.value
        val beats = st.scene.audioScene.beatMarkers
        if (beats.isEmpty()) {
            viewModelScope.launch { _events.emit(StudioEvent.Toast("Add or detect beat markers first", isError = true)) }
            return
        }
        val targetLayerId = st.selectedLayerId ?: st.scene.layers.firstOrNull { it.puppetPart == PuppetPartType.HEAD || it.puppetPart == PuppetPartType.ROOT }?.id
        val generated = studio.dxr.animation.audio.AudioWaveformAnalyzer.generateBeatKeyframes(
            beats = beats,
            rules = st.scene.audioScene.beatTriggerRules,
            fps = st.timeline.fps,
            targetLayerId = targetLayerId,
            baseCameraZoom = st.scene.camera.zoom,
        )
        commitSceneChange("Generate beat keyframes") {
            val nextClip = if (generated.boneKeyframes.isNotEmpty()) {
                val base = ensureActive3DClip()
                base.copy(boneKeyframes = (base.boneKeyframes + generated.boneKeyframes).sortedBy { it.frame })
            } else null
            copy(
                keyframes = (keyframes + generated.propertyKeyframes).sortedBy { it.frame },
                cameraKeyframes = (cameraKeyframes + generated.cameraKeyframes).sortedBy { it.frame },
                scene3D = if (nextClip != null) replaceOrAddClip(scene3D, nextClip) else scene3D,
            )
        }
        val total = generated.propertyKeyframes.size + generated.cameraKeyframes.size + generated.boneKeyframes.size
        viewModelScope.launch { _events.emit(StudioEvent.Toast("Generated $total editable beat keyframes")) }
    }

    // =========================================================================
    // Phase 6 — Unified Video Composition, Lyrics, Transitions, FX & MP4 Export
    // =========================================================================

    fun openExportManager() {
        val st = _uiState.value
        val project = st.activeProject ?: return
        val synced = studio.dxr.animation.video.CompositionTimelineOps.syncDefaultsFromScene(st.scene, project.durationMs)
        _uiState.update {
            it.copy(
                showExportManager = true,
                scene = it.scene.copy(composition = synced),
            )
        }
    }

    fun closeExportManager() {
        _uiState.update { it.copy(showExportManager = false) }
    }

    fun updateExportSettings(settings: studio.dxr.animation.video.DxrExportSettings) {
        commitSceneChange("Update export settings") { copy(exportSettings = settings) }
    }

    fun setExportDestinationUri(uri: Uri) {
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val info = FileStorageManager.inspectDocument(getApplication(), uri)
        commitSceneChange("Set export destination") {
            copy(
                exportSettings = exportSettings.copy(
                    outputUriString = uri.toString(),
                    outputFileName = info.displayName.removeSuffix(".mp4").ifBlank { exportSettings.outputFileName },
                ),
            )
        }
    }

    fun setPreviewQuality(mode: studio.dxr.animation.video.PreviewQualityMode) {
        commitSceneChange("Set preview quality") {
            copy(exportSettings = exportSettings.copy(previewQuality = mode))
        }
    }

    fun addCompositionClip(trackId: String, name: String) {
        val st = _uiState.value
        val startMs = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        val track = st.scene.composition.tracks.firstOrNull { it.id == trackId } ?: return
        val clip = studio.dxr.animation.video.DxrCompositionClip(
            trackId = trackId,
            name = name,
            startMs = startMs,
            durationMs = 4_000L,
            workspaceModeHint = when (track.type) {
                studio.dxr.animation.video.CompositionTrackType.SCENE_3D -> "3D"
                studio.dxr.animation.video.CompositionTrackType.SCENE_2_5D -> "2.5D"
                else -> "2D"
            },
        )
        commitSceneChange("Add composition clip") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.addClip(composition, trackId, clip))
        }
    }

    fun removeCompositionClip(clipId: String) {
        commitSceneChange("Remove composition clip") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.removeClip(composition, clipId))
        }
    }

    fun moveCompositionClip(clipId: String, newStartMs: Long) {
        commitSceneChange("Move composition clip") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.moveClip(composition, clipId, newStartMs))
        }
    }

    fun trimCompositionClip(clipId: String, trimStartMs: Long, trimEndMs: Long) {
        commitSceneChange("Trim composition clip") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.trimClip(composition, clipId, trimStartMs, trimEndMs))
        }
    }

    fun splitCompositionClipAtPlayhead(clipId: String) {
        val st = _uiState.value
        val ms = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        commitSceneChange("Split composition clip") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.splitClip(composition, clipId, ms))
        }
    }

    fun duplicateCompositionClip(clipId: String) {
        commitSceneChange("Duplicate composition clip") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.duplicateClip(composition, clipId))
        }
    }

    fun updateCompositionClipSpeed(clipId: String, speed: Float) {
        commitSceneChange("Update clip speed") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.updateClipSpeed(composition, clipId, speed))
        }
    }

    fun reorderCompositionTrack(trackId: String, delta: Int) {
        commitSceneChange("Reorder track") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.reorderTrack(composition, trackId, delta))
        }
    }

    fun toggleCompositionTrackMute(trackId: String) {
        commitSceneChange("Toggle track mute") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.updateTrack(composition, trackId) { it.copy(isMuted = !it.isMuted) })
        }
    }

    fun toggleCompositionTrackVisible(trackId: String) {
        commitSceneChange("Toggle track visibility") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.updateTrack(composition, trackId) { it.copy(isVisible = !it.isVisible) })
        }
    }

    fun toggleCompositionTrackLock(trackId: String) {
        commitSceneChange("Toggle track lock") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.updateTrack(composition, trackId) { it.copy(isLocked = !it.isLocked) })
        }
    }

    fun updateCompositionTrackVolume(trackId: String, volume: Float) {
        commitSceneChange("Update track volume") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.updateTrack(composition, trackId) { it.copy(volume = volume.coerceIn(0f, 1.5f)) })
        }
    }

    fun updateCompositionTrackOpacity(trackId: String, opacity: Float) {
        commitSceneChange("Update track opacity") {
            copy(composition = studio.dxr.animation.video.CompositionTimelineOps.updateTrack(composition, trackId) { it.copy(opacity = opacity.coerceIn(0f, 1f)) })
        }
    }

    fun addLyricCue(text: String) {
        val st = _uiState.value
        val startMs = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        val cue = studio.dxr.animation.video.DxrLyricCue(text = text, startMs = startMs, endMs = startMs + 3_000L)
        commitSceneChange("Add lyric cue") {
            copy(composition = composition.copy(lyrics = (composition.lyrics + cue).sortedBy { it.startMs }))
        }
    }

    fun updateLyricCue(cue: studio.dxr.animation.video.DxrLyricCue) {
        commitSceneChange("Update lyric cue") {
            copy(composition = composition.copy(lyrics = composition.lyrics.map { if (it.id == cue.id) cue else it }.sortedBy { it.startMs }))
        }
    }

    fun deleteLyricCue(id: String) {
        commitSceneChange("Delete lyric cue") {
            copy(composition = composition.copy(lyrics = composition.lyrics.filterNot { it.id == id }))
        }
    }

    fun addTransition(type: studio.dxr.animation.video.DxrTransitionType) {
        val st = _uiState.value
        val startMs = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        val tr = studio.dxr.animation.video.DxrTransitionSpec(type = type, startMs = startMs, durationMs = 600L)
        commitSceneChange("Add transition") {
            copy(composition = composition.copy(transitions = (composition.transitions + tr).sortedBy { it.startMs }))
        }
    }

    fun updateTransition(spec: studio.dxr.animation.video.DxrTransitionSpec) {
        commitSceneChange("Update transition") {
            copy(composition = composition.copy(transitions = composition.transitions.map { if (it.id == spec.id) spec else it }))
        }
    }

    fun deleteTransition(id: String) {
        commitSceneChange("Delete transition") {
            copy(composition = composition.copy(transitions = composition.transitions.filterNot { it.id == id }))
        }
    }

    fun addEffect(type: studio.dxr.animation.video.DxrEffectType) {
        commitSceneChange("Add effect") {
            val nextIdx = (composition.globalEffects.maxOfOrNull { it.orderIndex } ?: -1) + 1
            val fx = studio.dxr.animation.video.DxrEffectSpec(type = type, orderIndex = nextIdx)
            copy(composition = composition.copy(globalEffects = composition.globalEffects + fx))
        }
    }

    fun updateEffect(spec: studio.dxr.animation.video.DxrEffectSpec) {
        commitSceneChange("Update effect") {
            copy(composition = composition.copy(globalEffects = composition.globalEffects.map { if (it.id == spec.id) spec else it }))
        }
    }

    fun deleteEffect(id: String) {
        commitSceneChange("Delete effect") {
            copy(composition = composition.copy(globalEffects = composition.globalEffects.filterNot { it.id == id }))
        }
    }

    fun reorderEffect(id: String, delta: Int) {
        commitSceneChange("Reorder effect") {
            val sorted = composition.globalEffects.sortedBy { it.orderIndex }.toMutableList()
            val idx = sorted.indexOfFirst { it.id == id }
            if (idx < 0) return@commitSceneChange this
            val target = (idx + delta).coerceIn(0, sorted.lastIndex)
            if (idx == target) return@commitSceneChange this
            val item = sorted.removeAt(idx)
            sorted.add(target, item)
            copy(composition = composition.copy(globalEffects = sorted.mapIndexed { i, e -> e.copy(orderIndex = i) }))
        }
    }

    fun insertEffectKeyframe(id: String) {
        val st = _uiState.value
        val ms = TimelineMath.frameToMs(st.timeline.currentFrame, st.timeline.fps)
        commitSceneChange("Insert effect keyframe") {
            copy(
                composition = composition.copy(
                    globalEffects = composition.globalEffects.map { fx ->
                        if (fx.id != id) fx else {
                            val kf = studio.dxr.animation.video.DxrEffectKeyframe(timeMs = ms, value = fx.intensity)
                            fx.copy(keyframes = (fx.keyframes.filterNot { it.timeMs == ms } + kf).sortedBy { it.timeMs })
                        }
                    },
                ),
            )
        }
    }

    fun startMp4Export() {
        val st = _uiState.value
        val project = st.activeProject ?: return
        if (exportController.isExporting) return
        val syncedComp = studio.dxr.animation.video.CompositionTimelineOps.syncDefaultsFromScene(st.scene, project.durationMs)
        val settings = st.scene.exportSettings
        val videoProject = studio.dxr.animation.video.DxrVideoProject(
            projectId = project.id,
            title = project.name,
            widthPx = project.widthPx,
            heightPx = project.heightPx,
            fps = settings.fps,
            composition = syncedComp,
            exportSettings = settings,
        )
        val destUri = settings.outputUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val appCtx = getApplication<Application>()

        if (settings.useBackgroundService) {
            studio.dxr.animation.video.DxrExportForegroundService.onCancelRequested = { cancelMp4Export() }
            studio.dxr.animation.video.DxrExportForegroundService.start(appCtx, "Exporting ${project.name}")
        }

        exportJob = viewModelScope.launch {
            val result = exportController.exportToMp4(
                project = videoProject,
                scene = st.scene.copy(composition = syncedComp),
                workspaceMode = project.workspaceMode,
                waveformsByAssetId = st.waveformsByAssetId,
                loadedBitmaps = st.loadedBitmaps,
                destinationUri = destUri,
                strict3D = true,
                onProgress = { progress ->
                    if (settings.useBackgroundService) {
                        val pct = (progress.progress * 100f).toInt()
                        studio.dxr.animation.video.DxrExportForegroundService.updateProgress(
                            appCtx,
                            "Exporting ${project.name}",
                            "${progress.status.label} (${progress.renderedFrames}/${progress.frameCount})",
                            pct,
                        )
                    }
                },
            )
            if (settings.useBackgroundService) {
                studio.dxr.animation.video.DxrExportForegroundService.finish(
                    appCtx,
                    "DXR Export ${result.status.label}",
                    result.outputFileName ?: result.errorMessage ?: result.status.label,
                )
            }
            val msg = when (result.status) {
                studio.dxr.animation.video.ExportStatus.SUCCEEDED -> "Exported ${result.outputFileName} (${result.fileSizeBytes / 1024} KB)"
                studio.dxr.animation.video.ExportStatus.CANCELLED -> "Export cancelled"
                else -> "Export failed: ${result.errorMessage}"
            }
            _events.emit(StudioEvent.Toast(msg, isError = result.status == studio.dxr.animation.video.ExportStatus.FAILED))
        }
    }

    fun cancelMp4Export() {
        exportController.cancelExport()
    }

    override fun onCleared() {
        playbackJob?.cancel()
        autoSaveJob?.cancel()
        exportJob?.cancel()
        exportController.cancelExport()
        humanToCharController.release()
        recon3DController.release()
        audioEngine.release()
        super.onCleared()
    }
}
