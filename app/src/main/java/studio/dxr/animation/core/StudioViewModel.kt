package studio.dxr.animation.core

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import studio.dxr.animation.animation.EditorTool
import studio.dxr.animation.animation.Keyframe
import studio.dxr.animation.animation.PlaybackState
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.animation.TimelineState
import studio.dxr.animation.animation.TrackType
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.FacialExpression
import studio.dxr.animation.character.ReadymadeCharacterTemplate
import studio.dxr.animation.data.AssetRepository
import studio.dxr.animation.data.ProjectRepository

sealed interface StudioEvent {
    data class Toast(val message: String, val isError: Boolean = false) : StudioEvent
}

data class StudioUiState(
    val destination: StudioDestination = StudioDestination.HOME,
    val activeProject: DxrProject? = null,
    val showNewProjectDialog: Boolean = false,
    val selectedTool: EditorTool = EditorTool.SELECT,
    val selectedRigPart: CharacterRigPart = CharacterRigPart.HEAD,
    val selectedExpression: FacialExpression = FacialExpression.NEUTRAL,
    val showGrid: Boolean = true,
    val showDarkBackdrop: Boolean = true,
    val viewportZoom: Float = 1.0f,
    val showRigPanel: Boolean = true,
    val timeline: TimelineState = TimelineState(
        selectedTrackId = TimelineState.defaultTracks().firstOrNull()?.id,
    ),
    val characterTabIndex: Int = 0, // 0 = Readymade, 1 = Custom, 2 = Human-to-Character
    val selectedTemplateId: String? = null,
    val selectedStyleFilter: CharacterStyle? = null,
    val customCharacter: CustomCharacterSpec = CustomCharacterSpec(),
    val selectedAssetFilter: AssetType? = null,
)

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

    private var playbackJob: Job? = null

    fun navigateTo(destination: StudioDestination) {
        _uiState.update { it.copy(destination = destination) }
    }

    fun setNewProjectDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showNewProjectDialog = visible) }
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
            workspaceMode = workspaceMode,
            widthPx = resolution.width,
            heightPx = resolution.height,
            frameRate = frameRate,
            durationMs = (durationSeconds.coerceIn(1, 3600) * 1000L),
        )
        when (val validation = ProjectValidator.validateProject(project)) {
            is ValidationResult.Invalid -> {
                viewModelScope.launch { _events.emit(StudioEvent.Toast(validation.reason, isError = true)) }
                return
            }
            ValidationResult.Valid -> Unit
        }
        viewModelScope.launch {
            projectRepository.save(project)
            openProject(project)
            _uiState.update { it.copy(showNewProjectDialog = false) }
            _events.emit(StudioEvent.Toast("Created \"${project.name}\""))
        }
    }

    fun openProject(project: DxrProject) {
        stopPlayback()
        val totalFrames = TimelineMath.durationToTotalFrames(project.durationMs, project.frameRate)
        val defaultTracks = TimelineState.defaultTracks()
        _uiState.update {
            it.copy(
                activeProject = project,
                destination = StudioDestination.ANIMATION_EDITOR,
                viewportZoom = 1.0f,
                timeline = TimelineState(
                    fps = project.frameRate,
                    totalFrames = totalFrames,
                    currentFrame = 0,
                    playbackState = PlaybackState.STOPPED,
                    zoom = 1.0f,
                    selectedTrackId = defaultTracks.firstOrNull()?.id,
                    tracks = defaultTracks,
                ),
            )
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            projectRepository.deleteById(projectId)
            _uiState.update { state ->
                if (state.activeProject?.id == projectId) {
                    stopPlayback()
                    state.copy(activeProject = null)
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
                projectRepository.save(imported)
                openProject(imported)
                _events.emit(StudioEvent.Toast("Opened \"${imported.name}\""))
            }.onFailure {
                _events.emit(StudioEvent.Toast("Invalid DXR project JSON file", isError = true))
            }
        }
    }

    fun exportProjectJsonToSaf(project: DxrProject, uri: Uri) {
        viewModelScope.launch {
            val json = ProjectSerializer.toJson(project)
            FileStorageManager.writeUtf8Text(getApplication(), uri, json)
                .onSuccess { _events.emit(StudioEvent.Toast("Exported project metadata JSON")) }
                .onFailure { _events.emit(StudioEvent.Toast("Failed to write JSON file", isError = true)) }
        }
    }

    fun switchWorkspaceMode(mode: WorkspaceMode) {
        val current = _uiState.value.activeProject ?: return
        if (current.workspaceMode == mode) return
        viewModelScope.launch {
            val updated = projectRepository.updateWorkspaceMode(current, mode)
            _uiState.update { it.copy(activeProject = updated) }
        }
    }

    // Editor tools & viewport state
    fun selectTool(tool: EditorTool) {
        _uiState.update { it.copy(selectedTool = tool) }
    }

    fun selectRigPart(part: CharacterRigPart) {
        _uiState.update { it.copy(selectedRigPart = part) }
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

    fun adjustZoom(delta: Float) {
        _uiState.update { it.copy(viewportZoom = (it.viewportZoom + delta).coerceIn(0.4f, 3.0f)) }
    }

    fun resetZoom() {
        _uiState.update { it.copy(viewportZoom = 1.0f) }
    }

    fun toggleRigPanel() {
        _uiState.update { it.copy(showRigPanel = !it.showRigPanel) }
    }

    // Timeline playback & keyframe state
    fun play() {
        if (_uiState.value.timeline.playbackState == PlaybackState.PLAYING) return
        _uiState.update { it.copy(timeline = it.timeline.copy(playbackState = PlaybackState.PLAYING)) }
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            while (isActive) {
                val tl = _uiState.value.timeline
                val frameDelayMs = (1000L / tl.fps.coerceAtLeast(1)).coerceAtLeast(16L)
                delay(frameDelayMs)
                _uiState.update { state ->
                    val current = state.timeline
                    if (current.playbackState != PlaybackState.PLAYING) return@update state
                    val next = if (current.currentFrame + 1 >= current.totalFrames) 0 else current.currentFrame + 1
                    state.copy(timeline = current.copy(currentFrame = next))
                }
            }
        }
    }

    fun pause() {
        playbackJob?.cancel()
        playbackJob = null
        _uiState.update { it.copy(timeline = it.timeline.copy(playbackState = PlaybackState.PAUSED)) }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _uiState.update {
            it.copy(
                timeline = it.timeline.copy(
                    playbackState = PlaybackState.STOPPED,
                    currentFrame = 0,
                ),
            )
        }
    }

    fun seekToFrame(frame: Int) {
        _uiState.update { state ->
            val clamped = TimelineMath.clampFrame(frame, state.timeline.totalFrames)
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

    fun toggleKeyframeAtCurrentFrame() {
        _uiState.update { state ->
            val tl = state.timeline
            val targetTrackId = tl.selectedTrackId ?: tl.tracks.firstOrNull()?.id ?: return@update state
            val updatedTracks = tl.tracks.map { track ->
                if (track.id != targetTrackId) return@map track
                val existing = track.keyframes.find { it.frame == tl.currentFrame }
                val nextKeys = if (existing != null) {
                    track.keyframes.filterNot { it.id == existing.id }
                } else {
                    (track.keyframes + Keyframe(frame = tl.currentFrame, label = "F${tl.currentFrame}")).sortedBy { it.frame }
                }
                track.copy(keyframes = nextKeys)
            }
            state.copy(timeline = tl.copy(tracks = updatedTracks))
        }
    }

    // Character Studio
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

    // Asset Library (SAF metadata persistence — never stores large blobs in Room)
    fun setAssetFilter(type: AssetType?) {
        _uiState.update { it.copy(selectedAssetFilter = type) }
    }

    fun importAssetFromSaf(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            FileStorageManager.tryTakePersistableReadPermission(ctx, uri)
            val info = FileStorageManager.inspectDocument(ctx, uri)
            val type = ProjectValidator.classifyAssetType(info.mimeType, info.displayName)
            val asset = AssetReference(
                projectId = _uiState.value.activeProject?.id,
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
            assetRepository.deleteById(assetId)
            _events.emit(StudioEvent.Toast("Asset reference removed"))
        }
    }

    override fun onCleared() {
        playbackJob?.cancel()
        super.onCleared()
    }
}
