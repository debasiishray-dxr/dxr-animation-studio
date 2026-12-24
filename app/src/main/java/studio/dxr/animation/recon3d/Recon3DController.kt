package studio.dxr.animation.recon3d

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import studio.dxr.animation.character.HairStyle
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.data.AssetRepository
import studio.dxr.animation.human2char.CharacterDraft
import studio.dxr.animation.human2char.CharacterExportValidator
import studio.dxr.animation.human2char.HumanPhotoRepository
import java.io.File
import java.util.UUID

/**
 * Orchestrates the Phase 8.2 AI-assisted Human-to-3D reconstruction workflow.
 * Supports importing source views from Photo Picker/SAF OR directly from a Phase 8.1 draft,
 * background execution with cancellation, honest provenance/warnings, LOD selection,
 * validated GLB export, and Room metadata persistence.
 *
 * PRIVACY: Local-only by default. Photos are never uploaded unless the user explicitly
 * selects External GPU Service, enters an HTTPS URL, and enables the consent toggle.
 */
class Recon3DController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val reconRepository: Recon3DRepository,
    private val assetRepository: AssetRepository,
    private val onToast: suspend (message: String, isError: Boolean) -> Unit,
    private val photoRepository: HumanPhotoRepository = HumanPhotoRepository(context),
    private val localProvider: ReconstructionProvider = LocalSilhouetteReconstructionProvider(),
    private val externalProvider: ReconstructionProvider = ExternalGpuReconstructionProvider(),
) {
    private val _state = MutableStateFlow(ReconUiState())
    val state: StateFlow<ReconUiState> = _state.asStateFlow()

    private var activeJob: Job? = null

    private val reconRootDir: File
        get() = File(context.filesDir, "dxr_recon3d").apply { mkdirs() }

    private val exportRootDir: File
        get() = File(context.filesDir, "dxr_recon_exports").apply { mkdirs() }

    init {
        scope.launch {
            reconRepository.records.collect { list ->
                _state.update { it.copy(savedRecords = list) }
            }
        }
    }

    fun setStep(step: ReconStep) {
        _state.update { it.copy(activeStep = step) }
    }

    fun setCharacterName(name: String) {
        _state.update { it.copy(characterName = name) }
    }

    fun setMode(mode: ReconstructionMode) {
        _state.update { it.copy(settings = it.settings.copy(mode = mode)) }
    }

    fun setProviderType(type: ReconProviderType) {
        val nextModel = if (type == ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY) {
            ImageTo3DModelRegistry.LOCAL_SILHOUETTE_LOFTER.id
        } else {
            ImageTo3DModelRegistry.TRIPOSR.id
        }
        _state.update {
            it.copy(
                settings = it.settings.copy(
                    providerType = type,
                    selectedModelId = nextModel,
                ),
            )
        }
    }

    fun selectModel(modelId: String) {
        _state.update { it.copy(settings = it.settings.copy(selectedModelId = modelId)) }
    }

    fun selectStylePreset(preset: ReconStylePreset) {
        _state.update { st ->
            st.copy(
                settings = st.settings.copy(
                    stylePreset = preset,
                    appearance = st.settings.appearance.copy(accentHex = preset.defaultAccentHex),
                ),
            )
        }
    }

    fun selectPolygonBudget(budget: PolygonBudget) {
        _state.update { it.copy(settings = it.settings.copy(polygonBudget = budget)) }
    }

    fun toggleGenerateLods(enabled: Boolean) {
        _state.update { it.copy(settings = it.settings.copy(generateLods = enabled)) }
    }

    fun updateExternalEndpoint(url: String) {
        _state.update { it.copy(settings = it.settings.copy(externalEndpointHttpsUrl = url)) }
    }

    fun setExternalConsent(granted: Boolean) {
        _state.update { it.copy(settings = it.settings.copy(externalUserConsentGranted = granted)) }
    }

    fun updateAppearance(transform: ReconAppearanceOverrides.() -> ReconAppearanceOverrides) {
        _state.update { st ->
            st.copy(settings = st.settings.copy(appearance = st.settings.appearance.transform()))
        }
    }

    fun selectHairStyle(hairStyle: HairStyle) {
        updateAppearance { copy(hairStyle = hairStyle) }
    }

    fun setCameraAngle(angle: ReconCameraAngle) {
        _state.update { it.copy(selectedCameraAngle = angle) }
    }

    fun setLightingPreset(preset: ReconLightingPreset) {
        _state.update { it.copy(lightingPreset = preset) }
    }

    fun toggleWireframeOverlay() {
        _state.update { it.copy(showWireframeOverlay = !it.showWireframeOverlay) }
    }

    fun toggleTransparentPreviewBg() {
        _state.update { it.copy(transparentPreviewBg = !it.transparentPreviewBg) }
    }

    fun selectLodLevel(level: Int) {
        _state.update { it.copy(selectedLodLevel = level) }
    }

    fun importViewPhoto(role: ReconViewRole, uri: Uri) {
        val id = "${_state.value.activeRecordId}_${role.name.lowercase()}"
        scope.launch {
            photoRepository.importPhoto(id, uri)
                .onSuccess { imported ->
                    val view = ReconSourceView(
                        role = role,
                        photoPath = imported.localFilePath,
                        widthPx = imported.widthPx,
                        heightPx = imported.heightPx,
                        subjectHeightFraction = 0.85f,
                    )
                    _state.update { st ->
                        st.copy(
                            sourceViews = st.sourceViews + (role to view),
                            errorMessage = null,
                            lastStatusMessage = "${role.label} view imported locally.",
                        )
                    }
                    onToast("${role.label} photo imported", false)
                }
                .onFailure { err ->
                    val msg = err.message ?: "Unable to import ${role.label} photo."
                    _state.update { it.copy(errorMessage = msg) }
                    onToast(msg, true)
                }
        }
    }

    fun removeViewPhoto(role: ReconViewRole) {
        _state.update { st ->
            st.copy(sourceViews = st.sourceViews - role)
        }
    }

    /**
     * Bridges Phase 8.1 directly into Phase 8.2 by importing the draft's preprocessed photo,
     * multiclass segmentation mask, pose availability, and extracted skin/hair/clothing colors.
     */
    fun loadFromPhase81Draft(draft: CharacterDraft) {
        val srcPath = draft.croppedPhotoPath ?: draft.sourcePhotoPath ?: return
        val frontView = ReconSourceView(
            role = ReconViewRole.FRONT,
            photoPath = srcPath,
            maskPngPath = draft.maskPngPath,
            hasSegmentation = draft.maskPngPath != null,
            hasPose = draft.poseLandmarks.isNotEmpty(),
            subjectHeightFraction = 0.85f,
        )
        val appearance = ReconAppearanceOverrides(
            skinToneHex = draft.appearance.skinColorHex ?: draft.spec.skinToneHex,
            hairColorHex = draft.appearance.hairColorHex ?: draft.spec.hairColorHex,
            outfitPrimaryHex = draft.appearance.clothingPaletteHex.firstOrNull() ?: draft.spec.outfitColorHex,
            outfitSecondaryHex = draft.appearance.clothingPaletteHex.getOrNull(1) ?: 0xFF262A3CL,
            accentHex = draft.spec.accentColorHex,
            hairStyle = draft.spec.hairStyle,
        )
        _state.update { st ->
            st.copy(
                activeStep = ReconStep.SOURCES,
                characterName = draft.name,
                linkedDraftId = draft.id,
                sourceViews = st.sourceViews + (ReconViewRole.FRONT to frontView),
                settings = st.settings.copy(appearance = appearance),
                lastStatusMessage = "Loaded front photo, mask & palette from Phase 8.1 draft \"${draft.name}\".",
            )
        }
    }

    fun startReconstruction() {
        val st = _state.value
        val alignment = MultiViewInputValidator.evaluate(st.settings.mode, st.sourceViews)
        if (!alignment.ready) {
            _state.update { it.copy(errorMessage = alignment.warnings.firstOrNull() ?: "Front photo required.") }
            return
        }
        cancelReconstruction()

        val recordId = st.activeRecordId
        val outDir = File(reconRootDir, sanitizeId(recordId)).apply { mkdirs() }
        val provider = if (st.settings.providerType == ReconProviderType.LOCAL_SILHOUETTE_GEOMETRY) {
            localProvider
        } else {
            externalProvider
        }

        _state.update {
            it.copy(
                activeStep = ReconStep.RUN,
                isReconstructing = true,
                errorMessage = null,
                progress = ReconProgress(0.05f, "Starting", "Preparing reconstruction inputs..."),
                lastStatusMessage = null,
            )
        }

        activeJob = scope.launch {
            try {
                val res = provider.reconstruct(
                    recordId = recordId,
                    characterName = st.characterName,
                    views = st.sourceViews,
                    settings = st.settings,
                    outputDir = outDir,
                    linkedDraftId = st.linkedDraftId,
                    onProgress = { p ->
                        _state.update { cur -> cur.copy(progress = p) }
                    },
                ).getOrThrow()

                _state.update {
                    it.copy(
                        isReconstructing = false,
                        activeRecord = res.record,
                        previewEdges = res.wireframeEdges,
                        selectedLodLevel = 0,
                        errorMessage = null,
                        lastStatusMessage = "Reconstructed ${res.record.triangleCount} triangles (${res.record.geometrySourceLabel}).",
                    )
                }
                onToast("3D character asset built & GLB validated", false)
            } catch (ce: CancellationException) {
                _state.update {
                    it.copy(
                        isReconstructing = false,
                        progress = null,
                        errorMessage = "Reconstruction cancelled.",
                    )
                }
                throw ce
            } catch (oom: OutOfMemoryError) {
                _state.update {
                    it.copy(
                        isReconstructing = false,
                        progress = null,
                        errorMessage = "Low memory during reconstruction. Try the 'Mobile Lite' polygon budget.",
                    )
                }
                onToast("Out of memory — switch to Mobile Lite budget", true)
            } catch (t: Throwable) {
                val msg = t.message ?: "Reconstruction failed."
                _state.update {
                    it.copy(
                        isReconstructing = false,
                        progress = null,
                        errorMessage = msg,
                    )
                }
                onToast(msg, true)
            }
        }
    }

    fun cancelReconstruction() {
        activeJob?.cancel()
        activeJob = null
        _state.update {
            if (it.isReconstructing) {
                it.copy(isReconstructing = false, progress = null, errorMessage = "Reconstruction cancelled.")
            } else it
        }
    }

    fun saveActiveRecord() {
        val rec = _state.value.activeRecord ?: run {
            scope.launch { onToast("Run reconstruction first before saving", true) }
            return
        }
        _state.update { it.copy(isSaving = true) }
        scope.launch {
            runCatching { reconRepository.save(rec) }
                .onSuccess { saved ->
                    _state.update {
                        it.copy(
                            isSaving = false,
                            activeRecord = saved,
                            lastStatusMessage = "Saved \"${saved.name}\" to DXR Character Library.",
                        )
                    }
                    onToast("Saved 3D character \"${saved.name}\"", false)
                }
                .onFailure { err ->
                    _state.update { it.copy(isSaving = false, errorMessage = err.message) }
                    onToast(err.message ?: "Failed to save reconstruction", true)
                }
        }
    }

    fun reopenRecord(record: ReconAssetRecord) {
        cancelReconstruction()
        scope.launch(Dispatchers.IO) {
            val loadedEdges = runCatching {
                val recDir = File(reconRootDir, sanitizeId(record.id))
                if (File(record.primaryGlbPath).exists()) {
                    // Re-extract clean silhouette preview edges deterministically from settings
                    val mesh = SilhouetteMeshReconstructor.buildCharacterMesh(
                        frontWidths = null,
                        sideDepths = null,
                        settings = record.settings,
                    )
                    MeshOperations.extractWireframeEdges(mesh)
                } else FloatArray(0)
            }.getOrDefault(FloatArray(0))

            _state.update {
                it.copy(
                    activeStep = ReconStep.PREVIEW,
                    activeRecordId = record.id,
                    characterName = record.name,
                    settings = record.settings,
                    sourceViews = record.sourceViews.associateBy { v -> v.role },
                    activeRecord = record,
                    previewEdges = loadedEdges,
                    selectedLodLevel = 0,
                    errorMessage = null,
                    linkedDraftId = record.linkedDraftId,
                    lastStatusMessage = "Reopened \"${record.name}\".",
                )
            }
        }
    }

    fun deleteRecord(record: ReconAssetRecord) {
        scope.launch {
            runCatching {
                reconRepository.deleteById(record.id)
                File(reconRootDir, sanitizeId(record.id)).deleteRecursively()
                record.sourceViews.forEach { v ->
                    photoRepository.deleteDraftFiles("${record.id}_${v.role.name.lowercase()}")
                }
            }.onSuccess {
                _state.update { st ->
                    if (st.activeRecordId == record.id) {
                        st.copy(
                            activeRecordId = UUID.randomUUID().toString(),
                            activeRecord = null,
                            previewEdges = null,
                            lastStatusMessage = "Deleted \"${record.name}\" and its app-private files.",
                        )
                    } else {
                        st.copy(lastStatusMessage = "Deleted \"${record.name}\".")
                    }
                }
                onToast("Deleted \"${record.name}\"", false)
            }.onFailure { err ->
                onToast(err.message ?: "Failed to delete reconstruction", true)
            }
        }
    }

    fun exportValidatedGlb() {
        val st = _state.value
        val rec = st.activeRecord ?: return
        val selectedLod = rec.lods.firstOrNull { it.level == st.selectedLodLevel } ?: rec.lods.firstOrNull()
        val srcPath = selectedLod?.glbPath ?: rec.primaryGlbPath
        _state.update { it.copy(isExporting = true) }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val src = File(srcPath)
                if (!src.exists() || src.length() <= 0L) error("GLB file missing on disk.")
                val bytes = src.readBytes()
                val report = GlbStructureValidator.validate(src.name, bytes)
                if (!report.isValid) error("GLB validation failed: ${report.issues.joinToString("; ")}")
                val outName = "${CharacterExportValidator.sanitizeFileName(rec.name)}_lod${st.selectedLodLevel}.glb"
                val dest = File(exportRootDir, outName)
                dest.writeBytes(bytes)
                val exportEntry = ReconExportRecord(
                    exportedAtEpochMs = System.currentTimeMillis(),
                    filePath = dest.absolutePath,
                    format = "GLB v2",
                    sizeBytes = dest.length(),
                    validated = true,
                )
                val updated = rec.copy(
                    exportHistory = rec.exportHistory + exportEntry,
                    glbValidation = report,
                    modifiedAtEpochMs = System.currentTimeMillis(),
                )
                reconRepository.save(updated)
                assetRepository.save(
                    AssetReference(
                        displayName = outName,
                        uriString = "file://${dest.absolutePath}",
                        mimeType = "model/gltf-binary",
                        assetType = AssetType.MODEL_3D,
                        sizeBytes = dest.length(),
                        localFilePath = dest.absolutePath,
                    ),
                )
                updated to dest
            }.onSuccess { (updated, dest) ->
                _state.update {
                    it.copy(
                        isExporting = false,
                        activeRecord = updated,
                        lastStatusMessage = "Exported & validated ${dest.name} (${dest.length() / 1024} KB) to exports & Asset Library.",
                    )
                }
                onToast("Exported validated GLB (${dest.length() / 1024} KB)", false)
            }.onFailure { err ->
                val msg = err.message ?: "GLB export failed."
                _state.update { it.copy(isExporting = false, errorMessage = msg) }
                onToast(msg, true)
            }
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifEmpty { "recon" }

    fun release() {
        cancelReconstruction()
    }
}
