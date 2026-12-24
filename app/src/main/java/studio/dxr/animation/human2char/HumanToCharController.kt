package studio.dxr.animation.human2char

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
import studio.dxr.animation.character.CharacterRigPart
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.HumanToCharStage
import studio.dxr.animation.character.RigBoneTransform
import studio.dxr.animation.data.AssetRepository
import java.io.File
import java.util.UUID

/**
 * Orchestrates the Phase 8.1 on-device Human-to-Character workflow independently
 * of the 2,500-line StudioViewModel to keep architecture modular and maintainable.
 *
 * PRIVACY: All processing stays 100% local on-device. URIs, photo paths, and personal
 * filenames are never logged or uploaded.
 */
class HumanToCharController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val draftRepository: CharacterDraftRepository,
    private val assetRepository: AssetRepository,
    private val onToast: suspend (message: String, isError: Boolean) -> Unit,
    private val photoRepository: HumanPhotoRepository = HumanPhotoRepository(context),
    private val preprocessor: ImagePreprocessingEngine = ImagePreprocessingEngine(),
    private val segmenter: OnDeviceSegmentationEngine = MediaPipeImageSegmenterEngine(context),
    private val poseEstimator: OnDevicePoseEstimationEngine = MediaPipePoseLandmarkerEngine(context),
    private val appearanceAnalyzer: AppearanceAnalysisEngine = MaskBasedAppearanceAnalyzer(),
    private val draftGenerator: CharacterDraftGenerator = CharacterDraftGenerator(),
    private val exporter: CharacterAssetExporter = CharacterAssetExporter(context),
) {
    private val _state = MutableStateFlow(HumanToCharUiState())
    val state: StateFlow<HumanToCharUiState> = _state.asStateFlow()

    private var analysisJob: Job? = null
    private var lastPreprocessed: PreprocessedPhoto? = null

    init {
        refreshModelHealth()
        scope.launch {
            draftRepository.drafts.collect { list ->
                _state.update { it.copy(savedDrafts = list) }
                val keepIds = list.map { it.id }.toMutableSet()
                keepIds.add(_state.value.selectedDraftId)
                launch(Dispatchers.IO) {
                    photoRepository.cleanupOrphanTempFiles(keepIds)
                }
            }
        }
    }

    fun refreshModelHealth() {
        val segHealth = segmenter.checkAvailability()
        val poseHealth = poseEstimator.checkAvailability()
        _state.update { it.copy(segmenterHealth = segHealth, poseHealth = poseHealth) }
    }

    fun setStep(step: HumanToCharStep) {
        _state.update { it.copy(activeStep = step) }
    }

    fun importPhoto(uri: Uri) {
        if (_state.value.isAnalyzing) cancelAnalysis()
        val draftId = _state.value.selectedDraftId
        scope.launch {
            val result = photoRepository.importPhoto(draftId, uri)
            result.onSuccess { imported ->
                lastPreprocessed = null
                val defaultCrop = ImagePreprocessingMath.computeAspectPresetCrop(
                    imageWidth = imported.widthPx,
                    imageHeight = imported.heightPx,
                    preset = CropPreset.FULL,
                )
                _state.update {
                    it.copy(
                        importedPhotoPath = imported.localFilePath,
                        importedPhotoWidth = imported.widthPx,
                        importedPhotoHeight = imported.heightPx,
                        cropPreset = CropPreset.FULL,
                        cropRect = defaultCrop,
                        analysisError = null,
                        isModelUnavailableError = false,
                        segmentationResult = null,
                        poseResult = null,
                        extractedAppearance = null,
                        stageConfidences = emptyMap(),
                        draft = null,
                        lastExportMessage = null,
                    )
                }
                onToast("Photo imported locally for on-device analysis", false)
            }.onFailure { err ->
                val message = err.message ?: "Unable to import selected photo."
                _state.update { it.copy(analysisError = message, isModelUnavailableError = false) }
                onToast(message, true)
            }
        }
    }

    fun removePhoto() {
        cancelAnalysis()
        val draftId = _state.value.selectedDraftId
        lastPreprocessed = null
        scope.launch(Dispatchers.IO) {
            // Only remove files if this draft has not already been saved to the library
            val saved = draftRepository.getById(draftId) != null
            if (!saved) {
                photoRepository.deleteDraftFiles(draftId)
            }
        }
        val nextId = UUID.randomUUID().toString()
        _state.update {
            HumanToCharUiState(
                activeStep = HumanToCharStep.IMPORT,
                selectedDraftId = nextId,
                segmenterHealth = it.segmenterHealth,
                poseHealth = it.poseHealth,
                savedDrafts = it.savedDrafts,
                normalizeLighting = it.normalizeLighting,
            )
        }
    }

    fun selectCropPreset(preset: CropPreset) {
        val st = _state.value
        val nextRect = ImagePreprocessingMath.computeAspectPresetCrop(
            imageWidth = st.importedPhotoWidth,
            imageHeight = st.importedPhotoHeight,
            preset = preset,
        )
        _state.update { it.copy(cropPreset = preset, cropRect = nextRect) }
    }

    fun updateCropRect(rect: CropRectNormalized) {
        _state.update { it.copy(cropRect = rect.normalized()) }
    }

    fun toggleNormalizeLighting(enabled: Boolean) {
        _state.update { it.copy(normalizeLighting = enabled) }
    }

    fun startAnalysis() {
        val st = _state.value
        val sourcePath = st.importedPhotoPath
        if (sourcePath.isNullOrBlank()) {
            _state.update { it.copy(analysisError = "Please import a photograph first.") }
            return
        }
        cancelAnalysis()
        refreshModelHealth()

        val draftId = st.selectedDraftId
        val draftDir = photoRepository.getDraftDirectory(draftId)
        val workingFile = File(draftDir, "working.png")
        val cropRect = st.cropRect
        val normalizeLighting = st.normalizeLighting
        val currentName = st.draftSpec.name
        val currentStyle = st.draftSpec.style

        _state.update {
            it.copy(
                activeStep = HumanToCharStep.ANALYZE,
                isAnalyzing = true,
                analysisError = null,
                isModelUnavailableError = false,
                progress = PipelineProgress(HumanToCharStage.PREPROCESSING, 0.04f, "Preparing photo..."),
                stageConfidences = emptyMap(),
                lastExportMessage = null,
            )
        }

        analysisJob = scope.launch {
            try {
                // Stage 1: Preprocessing
                val pre = preprocessor.preprocessPhoto(
                    sourceFilePath = sourcePath,
                    outputFile = workingFile,
                    cropRect = cropRect,
                    normalizeLighting = normalizeLighting,
                    onProgress = { frac, msg ->
                        _state.update {
                            it.copy(
                                progress = PipelineProgress(
                                    stage = HumanToCharStage.PREPROCESSING,
                                    fraction = (frac * 0.18f).coerceIn(0f, 1f),
                                    statusText = msg,
                                ),
                            )
                        }
                    },
                ).getOrThrow()
                lastPreprocessed = pre

                // Stage 2: On-device Human Segmentation
                val seg = segmenter.segmentPhoto(
                    photo = pre,
                    outputDir = draftDir,
                    onProgress = { frac, msg ->
                        _state.update {
                            it.copy(
                                progress = PipelineProgress(
                                    stage = HumanToCharStage.SEGMENTATION,
                                    fraction = (0.18f + frac * 0.30f).coerceIn(0f, 1f),
                                    statusText = msg,
                                ),
                            )
                        }
                    },
                ).getOrThrow()

                _state.update {
                    it.copy(
                        segmentationResult = seg,
                        stageConfidences = it.stageConfidences + (HumanToCharStage.SEGMENTATION to seg.overallForegroundConfidence),
                    )
                }

                // Stage 3: On-device Pose Estimation
                val pose = poseEstimator.estimatePhotoPose(
                    photo = pre,
                    onProgress = { frac, msg ->
                        _state.update {
                            it.copy(
                                progress = PipelineProgress(
                                    stage = HumanToCharStage.POSE_ESTIMATION,
                                    fraction = (0.48f + frac * 0.24f).coerceIn(0f, 1f),
                                    statusText = msg,
                                ),
                            )
                        }
                    },
                ).getOrThrow()

                _state.update {
                    it.copy(
                        poseResult = pose,
                        stageConfidences = it.stageConfidences + (HumanToCharStage.POSE_ESTIMATION to pose.overallConfidence),
                    )
                }

                // Stage 4: Measurable Appearance Extraction
                _state.update {
                    it.copy(
                        progress = PipelineProgress(
                            stage = HumanToCharStage.APPEARANCE_EXTRACTION,
                            fraction = 0.76f,
                            statusText = "Sampling skin, hair, clothing palette & proportions...",
                        ),
                    )
                }
                val appearance = appearanceAnalyzer.analyzeAppearance(pre, seg, pose).getOrThrow()
                val appearanceConf = listOf(
                    appearance.skinConfidence,
                    appearance.hairConfidence,
                    appearance.clothingConfidence,
                ).filter { it > 0f }.let { list ->
                    if (list.isNotEmpty()) list.average().toFloat() else 0f
                }

                _state.update {
                    it.copy(
                        extractedAppearance = appearance,
                        stageConfidences = it.stageConfidences + (HumanToCharStage.APPEARANCE_EXTRACTION to appearanceConf),
                    )
                }

                // Stage 5: Character Draft Generation
                val draft = draftGenerator.generateDraft(
                    draftId = draftId,
                    name = currentName,
                    style = currentStyle,
                    sourcePhotoPath = sourcePath,
                    preprocessed = pre,
                    segmentation = seg,
                    pose = pose,
                    appearance = appearance,
                    outputDir = draftDir,
                    onProgress = { frac, msg ->
                        _state.update {
                            it.copy(
                                progress = PipelineProgress(
                                    stage = HumanToCharStage.CHARACTER_GENERATION,
                                    fraction = (0.80f + frac * 0.20f).coerceIn(0f, 1f),
                                    statusText = msg,
                                ),
                            )
                        }
                    },
                ).getOrThrow()

                _state.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = PipelineProgress(
                            stage = HumanToCharStage.CHARACTER_GENERATION,
                            fraction = 1f,
                            statusText = "Analysis complete — ${draft.representationType.label}",
                        ),
                        draft = draft,
                        draftSpec = draft.spec,
                        jointTransforms = draft.jointTransforms,
                        stageConfidences = it.stageConfidences + (HumanToCharStage.CHARACTER_GENERATION to seg.overallForegroundConfidence),
                    )
                }
                onToast("On-device character draft generated", false)
            } catch (ce: CancellationException) {
                _state.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        analysisError = "Analysis cancelled.",
                        isModelUnavailableError = false,
                    )
                }
                throw ce
            } catch (mu: ModelUnavailableException) {
                refreshModelHealth()
                _state.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        analysisError = mu.message ?: "Required on-device AI model is unavailable.",
                        isModelUnavailableError = true,
                    )
                }
                onToast("On-device AI model unavailable on this runtime", true)
            } catch (t: Throwable) {
                val msg = t.message ?: "On-device analysis failed. Please try another image."
                _state.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        analysisError = msg,
                        isModelUnavailableError = false,
                    )
                }
                onToast(msg, true)
            }
        }
    }

    fun cancelAnalysis() {
        analysisJob?.cancel()
        analysisJob = null
        _state.update {
            if (it.isAnalyzing) {
                it.copy(
                    isAnalyzing = false,
                    progress = null,
                    analysisError = "Analysis cancelled.",
                )
            } else {
                it
            }
        }
    }

    fun updateDraftSpec(transform: CustomCharacterSpec.() -> CustomCharacterSpec) {
        _state.update { st ->
            val updatedSpec = st.draftSpec.transform()
            val updatedDraft = st.draft?.copy(
                name = updatedSpec.name.trim().ifEmpty { "Photo Character" },
                spec = updatedSpec,
                modifiedAtEpochMs = System.currentTimeMillis(),
            )
            st.copy(draftSpec = updatedSpec, draft = updatedDraft)
        }
    }

    fun selectJointPart(part: CharacterRigPart) {
        _state.update { it.copy(selectedJointPart = part) }
    }

    fun updateJointRotation(part: CharacterRigPart, rotationDeg: Float) {
        val clamped = rotationDeg.coerceIn(-60f, 60f)
        _state.update { st ->
            val existing = st.jointTransforms[part.name] ?: RigBoneTransform(part)
            val nextMap = st.jointTransforms + (part.name to existing.copy(rotationDeg = clamped))
            st.copy(
                jointTransforms = nextMap,
                draft = st.draft?.copy(jointTransforms = nextMap, modifiedAtEpochMs = System.currentTimeMillis()),
            )
        }
    }

    fun resetJoints() {
        _state.update { st ->
            st.copy(
                jointTransforms = emptyMap(),
                draft = st.draft?.copy(jointTransforms = emptyMap(), modifiedAtEpochMs = System.currentTimeMillis()),
            )
        }
    }

    fun toggleSkeletonOverlay() {
        _state.update { it.copy(showSkeletonOverlay = !it.showSkeletonOverlay) }
    }

    fun toggleReferenceUnderlay() {
        _state.update { it.copy(showReferenceUnderlay = !it.showReferenceUnderlay) }
    }

    fun setCompareMode(mode: PreviewCompareMode) {
        _state.update { it.copy(compareMode = mode) }
    }

    fun generateGlbMannequinPreview() {
        val draft = _state.value.draft ?: run {
            scope.launch { onToast("Analyze a photo before generating a 3D mannequin preview", true) }
            return
        }
        val draftDir = photoRepository.getDraftDirectory(draft.id)
        _state.update { it.copy(isGeneratingGlbPreview = true, lastExportMessage = null) }
        scope.launch {
            draftGenerator.generateMannequinPreviewGlb(draft, draftDir)
                .onSuccess { glbFile ->
                    val updated = draft.copy(
                        glbPreviewPath = glbFile.absolutePath,
                        isReconstructed3DMesh = false,
                        modifiedAtEpochMs = System.currentTimeMillis(),
                    )
                    _state.update {
                        it.copy(
                            isGeneratingGlbPreview = false,
                            draft = updated,
                            lastExportMessage = "Mannequin preview GLB ready (${glbFile.length() / 1024} KB). Stylized parametric rig — not a reconstructed human mesh.",
                        )
                    }
                    onToast("Stylized 3D mannequin preview GLB generated", false)
                }
                .onFailure { err ->
                    val msg = err.message ?: "Failed to generate GLB mannequin preview."
                    _state.update { it.copy(isGeneratingGlbPreview = false, lastExportMessage = msg) }
                    onToast(msg, true)
                }
        }
    }

    fun saveDraft() {
        val st = _state.value
        val baseDraft = st.draft ?: run {
            scope.launch { onToast("Generate a character draft first before saving", true) }
            return
        }
        val toSave = baseDraft.copy(
            name = st.draftSpec.name.trim().ifEmpty { baseDraft.name },
            spec = st.draftSpec,
            jointTransforms = st.jointTransforms,
        )
        _state.update { it.copy(isSaving = true) }
        scope.launch {
            runCatching { draftRepository.save(toSave) }
                .onSuccess { saved ->
                    _state.update {
                        it.copy(
                            isSaving = false,
                            draft = saved,
                            lastExportMessage = "Saved \"${saved.name}\" to DXR Character Library.",
                        )
                    }
                    onToast("Saved character draft \"${saved.name}\"", false)
                }
                .onFailure { err ->
                    val msg = err.message ?: "Unable to save character draft."
                    _state.update { it.copy(isSaving = false, lastExportMessage = msg) }
                    onToast(msg, true)
                }
        }
    }

    fun reopenDraft(draft: CharacterDraft) {
        cancelAnalysis()
        _state.update {
            it.copy(
                activeStep = HumanToCharStep.PREVIEW,
                selectedDraftId = draft.id,
                importedPhotoPath = draft.sourcePhotoPath,
                extractedAppearance = draft.appearance,
                draft = draft,
                draftSpec = draft.spec,
                jointTransforms = draft.jointTransforms,
                analysisError = null,
                isModelUnavailableError = false,
                lastExportMessage = "Loaded saved draft \"${draft.name}\".",
            )
        }
    }

    fun deleteDraft(draft: CharacterDraft) {
        scope.launch {
            runCatching {
                draftRepository.deleteById(draft.id)
                photoRepository.deleteDraftFiles(draft.id)
            }.onSuccess {
                _state.update { st ->
                    if (st.selectedDraftId == draft.id) {
                        st.copy(
                            selectedDraftId = UUID.randomUUID().toString(),
                            draft = null,
                            importedPhotoPath = null,
                            segmentationResult = null,
                            poseResult = null,
                            extractedAppearance = null,
                            lastExportMessage = "Deleted \"${draft.name}\" and its local temporary files.",
                        )
                    } else {
                        st.copy(lastExportMessage = "Deleted \"${draft.name}\".")
                    }
                }
                onToast("Deleted draft \"${draft.name}\"", false)
            }.onFailure { err ->
                onToast(err.message ?: "Failed to delete draft", true)
            }
        }
    }

    fun exportDraftBundle() {
        val st = _state.value
        val draft = st.draft?.copy(
            name = st.draftSpec.name.trim().ifEmpty { st.draft.name },
            spec = st.draftSpec,
            jointTransforms = st.jointTransforms,
        ) ?: run {
            scope.launch { onToast("Generate or load a character draft before exporting", true) }
            return
        }
        _state.update { it.copy(isExporting = true) }
        scope.launch {
            exporter.exportDraftBundle(draft)
                .onSuccess { res ->
                    val updated = draft.copy(exportedPackagePath = res.zipFilePath)
                    _state.update {
                        it.copy(
                            isExporting = false,
                            draft = updated,
                            lastExportMessage = "Exported package (${res.sizeBytes / 1024} KB, ${res.includedFiles.size} files): ${File(res.zipFilePath).name}",
                        )
                    }
                    onToast("Exported character bundle (${res.sizeBytes / 1024} KB)", false)
                }
                .onFailure { err ->
                    val msg = err.message ?: "Character export failed."
                    _state.update { it.copy(isExporting = false, lastExportMessage = msg) }
                    onToast(msg, true)
                }
        }
    }

    fun registerDraftInAssetLibrary() {
        val draft = _state.value.draft ?: run {
            scope.launch { onToast("Generate or load a character draft first", true) }
            return
        }
        scope.launch {
            runCatching { exporter.registerAssetsInLibrary(draft, assetRepository) }
                .onSuccess { count ->
                    val msg = if (count > 0) {
                        "Added $count asset(s) from \"${draft.name}\" to DXR Asset Library."
                    } else {
                        "No exported image/GLB files found on disk to register."
                    }
                    _state.update { it.copy(lastExportMessage = msg) }
                    onToast(msg, count == 0)
                }
                .onFailure { err ->
                    onToast(err.message ?: "Unable to add assets to library", true)
                }
        }
    }

    fun release() {
        cancelAnalysis()
        segmenter.release()
        poseEstimator.release()
    }
}
