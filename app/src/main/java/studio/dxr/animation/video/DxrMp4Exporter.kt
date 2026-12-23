package studio.dxr.animation.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.audio.AudioClip
import studio.dxr.animation.audio.WaveformData
import studio.dxr.animation.core.WorkspaceMode
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

sealed interface ExportValidationResult {
    data class Valid(val warnings: List<String> = emptyList(), val encoderName: String? = null) : ExportValidationResult
    data class Invalid(val reason: String) : ExportValidationResult
}

object EncoderCapabilityValidator {

    val supportedFps = listOf(24, 25, 30, 60)

    /**
     * Checks whether the current Android device exposes a real H.264 encoder supporting
     * the requested width, height, frame rate, and bitrate.
     */
    fun validate(settings: DxrExportSettings, durationMs: Long): ExportValidationResult {
        if (durationMs < 200L) return ExportValidationResult.Invalid("Composition duration must be at least 0.2 seconds.")
        if (settings.fps !in supportedFps) {
            return ExportValidationResult.Invalid("Unsupported export FPS: ${settings.fps}. Choose 24, 25, 30, or 60.")
        }
        val w = ensureEven(settings.resolution.widthPx)
        val h = ensureEven(settings.resolution.heightPx)
        val bitrate = settings.resolvedVideoBitrateBps()
        val warnings = mutableListOf<String>()

        if (settings.resolution == ExportResolutionPreset.P2160) {
            warnings.add("4K export requires high memory and hardware H.264 Level 5.1+; may fail on lower-RAM devices.")
        } else if (settings.resolution == ExportResolutionPreset.P1440) {
            warnings.add("1440p export depends on device hardware encoder limits.")
        }

        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.getOrNull()
        if (list == null || list.isEmpty()) {
            return ExportValidationResult.Invalid("Android MediaCodecList returned no encoders on this runtime.")
        }

        var foundAvcName: String? = null
        var supportsExactSize = false
        for (info in list) {
            if (!info.isEncoder) continue
            if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) continue
            foundAvcName = foundAvcName ?: info.name
            val caps = runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull() ?: continue
            val vCaps = caps.videoCapabilities ?: continue
            if (vCaps.isSizeSupported(w, h)) {
                val fpsOk = runCatching { vCaps.areSizeAndRateSupported(w, h, settings.fps.toDouble()) }.getOrDefault(true)
                if (fpsOk) {
                    supportsExactSize = true
                    foundAvcName = info.name
                    if (!vCaps.bitrateRange.contains(bitrate)) {
                        warnings.add("Requested bitrate ${bitrate / 1000} kbps is outside ${info.name} range ${vCaps.bitrateRange}; clamping may occur.")
                    }
                    break
                }
            }
        }

        if (foundAvcName == null) {
            return ExportValidationResult.Invalid("No H.264 (video/avc) hardware or software encoder found on this device.")
        }
        if (!supportsExactSize) {
            return ExportValidationResult.Invalid("Encoder $foundAvcName does not support ${w}×${h} @ ${settings.fps} FPS on this device. Choose a lower resolution or FPS.")
        }

        if (settings.includeAudio) {
            val hasAac = list.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true) }
            }
            if (!hasAac) {
                return ExportValidationResult.Invalid("No AAC (audio/mp4a-latm) encoder available. Disable audio or test on a device with AAC support.")
            }
        }

        return ExportValidationResult.Valid(warnings = warnings, encoderName = foundAvcName)
    }

    fun isResolutionSupported(preset: ExportResolutionPreset, fps: Int): Boolean {
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.getOrNull() ?: return false
        val w = ensureEven(preset.widthPx)
        val h = ensureEven(preset.heightPx)
        return list.any { info ->
            if (!info.isEncoder) return@any false
            if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) return@any false
            val vCaps = runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities }.getOrNull()
                ?: return@any false
            vCaps.isSizeSupported(w, h) && runCatching { vCaps.areSizeAndRateSupported(w, h, fps.toDouble()) }.getOrDefault(true)
        }
    }

    fun ensureEven(value: Int): Int = if (value % 2 == 0) value else value - 1
}

/**
 * Persists last export job status across restarts and cleans up orphaned temp MP4 files.
 */
object ExportJobStore {
    private const val PREFS = "dxr_export_job_prefs"
    private const val KEY_STATUS = "last_status"
    private const val KEY_MESSAGE = "last_message"
    private const val KEY_PATH = "last_path"
    private const val KEY_URI = "last_uri"
    private const val KEY_SIZE = "last_size"
    private const val KEY_FRAMES = "last_frames"
    private const val KEY_DURATION = "last_duration"

    fun save(context: Context, result: DxrExportResult) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_STATUS, result.status.name)
            .putString(KEY_MESSAGE, result.errorMessage)
            .putString(KEY_PATH, result.outputFilePath)
            .putString(KEY_URI, result.outputUriString)
            .putLong(KEY_SIZE, result.fileSizeBytes)
            .putInt(KEY_FRAMES, result.frameCount)
            .putLong(KEY_DURATION, result.durationMs)
            .apply()
    }

    fun loadLast(context: Context): DxrExportResult? {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val statusName = sp.getString(KEY_STATUS, null) ?: return null
        val status = runCatching { ExportStatus.valueOf(statusName) }.getOrDefault(ExportStatus.IDLE)
        return DxrExportResult(
            status = status,
            errorMessage = sp.getString(KEY_MESSAGE, null),
            outputFilePath = sp.getString(KEY_PATH, null),
            outputUriString = sp.getString(KEY_URI, null),
            fileSizeBytes = sp.getLong(KEY_SIZE, 0L),
            frameCount = sp.getInt(KEY_FRAMES, 0),
            durationMs = sp.getLong(KEY_DURATION, 0L),
        )
    }

    fun cleanupStaleTempFiles(context: Context) {
        val dir = File(context.cacheDir, "dxr_exports")
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp.mp4") || file.name.startsWith("partial_")) {
                runCatching { file.delete() }
            }
        }
    }
}

/**
 * Coordinates single-flight offline MP4 rendering, H.264 video encoding, AAC audio mixing/encoding,
 * MediaMuxer container creation, cancellation, temp-file cleanup, SAF export copy, and verification.
 */
class DxrExportController(
    private val context: Context,
    private val frameRenderer: CompositionFrameBackend = DxrUnifiedFrameRenderer(
        offscreen3DProvider = studio.dxr.animation.d3.DxrOffscreenRenderer(),
    ),
) {
    private val _state = MutableStateFlow(ExportJobStore.loadLast(context) ?: DxrExportResult())
    val state: StateFlow<DxrExportResult> = _state.asStateFlow()

    private val runningFlag = AtomicBoolean(false)
    private val cancelFlag = AtomicBoolean(false)

    val isExporting: Boolean get() = runningFlag.get()

    fun cancelExport() {
        cancelFlag.set(true)
    }

    fun clearResult() {
        if (!runningFlag.get()) {
            _state.value = DxrExportResult()
        }
    }

    suspend fun exportToMp4(
        project: DxrVideoProject,
        scene: SceneData,
        workspaceMode: WorkspaceMode,
        waveformsByAssetId: Map<String, WaveformData>,
        loadedBitmaps: Map<String, Bitmap>,
        destinationUri: Uri? = null,
        strict3D: Boolean = true,
        onProgress: (DxrExportResult) -> Unit = {},
    ): DxrExportResult = withContext(Dispatchers.IO) {
        if (!runningFlag.compareAndSet(false, true)) {
            return@withContext DxrExportResult(
                status = ExportStatus.FAILED,
                errorMessage = "Another export is already in progress.",
            )
        }
        cancelFlag.set(false)

        val settings = project.exportSettings
        val width = EncoderCapabilityValidator.ensureEven(settings.resolution.widthPx)
        val height = EncoderCapabilityValidator.ensureEven(settings.resolution.heightPx)
        val durationMs = CompositionTimelineOps.computeEffectiveDurationMs(project.composition, project.composition.durationMs)
        val sequence = DxrRenderSequence(totalDurationMs = durationMs, fps = settings.fps)
        val startedAt = System.currentTimeMillis()
        val jobId = UUID.randomUUID().toString()
        val fileName = settings.sanitizedMp4FileName()
        val exportDir = File(context.cacheDir, "dxr_exports").apply { mkdirs() }
        val tempFile = File(exportDir, "partial_${jobId}.tmp.mp4")
        val finalLocalDir = File(context.filesDir, "dxr_videos").apply { mkdirs() }
        val finalLocalFile = uniqueFile(finalLocalDir, fileName)

        fun emit(next: DxrExportResult) {
            _state.value = next
            onProgress(next)
        }

        var videoEncoder: MediaCodec? = null
        var audioEncoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var frameBitmap: Bitmap? = null
        val audioReaders = mutableListOf<Pair<AudioMixClipSpec, StreamingClipPcmReader>>()

        try {
            emit(
                DxrExportResult(
                    jobId = jobId,
                    status = ExportStatus.VALIDATING,
                    outputFileName = fileName,
                    durationMs = durationMs,
                    frameCount = sequence.frameCount,
                    widthPx = width,
                    heightPx = height,
                    fps = settings.fps,
                    startedAtMs = startedAt,
                ),
            )

            val validation = EncoderCapabilityValidator.validate(settings, durationMs)
            val warnings = mutableListOf<String>()
            var resolvedEncoderName: String? = null
            when (validation) {
                is ExportValidationResult.Invalid -> {
                    val fail = DxrExportResult(
                        jobId = jobId,
                        status = ExportStatus.FAILED,
                        outputFileName = fileName,
                        durationMs = durationMs,
                        frameCount = sequence.frameCount,
                        widthPx = width,
                        heightPx = height,
                        fps = settings.fps,
                        errorMessage = validation.reason,
                        renderBackendName = frameRenderer.backendName,
                        startedAtMs = startedAt,
                        completedAtMs = System.currentTimeMillis(),
                    )
                    ExportJobStore.save(context, fail)
                    emit(fail)
                    return@withContext fail
                }
                is ExportValidationResult.Valid -> {
                    warnings.addAll(validation.warnings)
                    resolvedEncoderName = validation.encoderName
                }
            }

            // Prepare optional audio mix readers
            val clipFades = project.composition.tracks
                .flatMap { it.clips }
                .associate { it.id to (it.fadeInMs to it.fadeOutMs) }
            val activeAudioSpecs = if (settings.includeAudio) {
                DxrAudioMixerMath.buildMixSpecs(scene.audioScene, clipFades)
            } else emptyList()

            val willEncodeAudio = settings.includeAudio && activeAudioSpecs.isNotEmpty()
            if (settings.includeAudio && activeAudioSpecs.isEmpty()) {
                warnings.add("No audible audio clips found; exporting video-only MP4.")
            }

            if (willEncodeAudio) {
                emit(_state.value.copy(status = ExportStatus.PREPARING_AUDIO, warnings = warnings))
                for ((clip, spec) in activeAudioSpecs) {
                    val reader = StreamingClipPcmReader(clip, settings.audioSampleRateHz, settings.audioChannels)
                    if (reader.open()) {
                        audioReaders.add(spec to reader)
                    } else {
                        reader.release()
                        warnings.add("Could not open audio clip \"${clip.displayName}\" for export mixing.")
                    }
                }
            }
            val encodeAudioTrack = audioReaders.isNotEmpty()

            // Configure H.264 Video Encoder using flexible YUV ByteBuffer path (broad compatibility across HW & SW codecs)
            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, settings.resolvedVideoBitrateBps())
                setInteger(MediaFormat.KEY_FRAME_RATE, settings.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoEncoder.start()

            // Configure AAC Audio Encoder if needed
            if (encodeAudioTrack) {
                val audioFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    settings.audioSampleRateHz,
                    settings.audioChannels,
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, settings.audioBitrateBps)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                }
                audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                audioEncoder.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                audioEncoder.start()
            }

            val activeMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            var videoTrackIdx = -1
            var audioTrackIdx = -1
            var pendingVideoFormat: MediaFormat? = null
            var pendingAudioFormat: MediaFormat? = null

            fun maybeStartMuxer() {
                if (muxerStarted) return
                val vf = pendingVideoFormat ?: return
                val af = pendingAudioFormat
                if (encodeAudioTrack && af == null) return
                videoTrackIdx = activeMuxer.addTrack(vf)
                if (encodeAudioTrack && af != null) audioTrackIdx = activeMuxer.addTrack(af)
                activeMuxer.start()
                muxerStarted = true
            }

            // Bounded reusable frame buffer & pixel conversion arrays
            frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val argbPixels = IntArray(width * height)
            val yuvSize = width * height + (width * height) / 2
            val yuvScratch = ByteArray(yuvSize)
            val videoBufInfo = MediaCodec.BufferInfo()
            val audioBufInfo = MediaCodec.BufferInfo()
            val pendingVideoSamples = ArrayDeque<Pair<ByteArray, MediaCodec.BufferInfo>>()
            val pendingAudioSamples = ArrayDeque<Pair<ByteArray, MediaCodec.BufferInfo>>()

            val activeVideoEncoder = videoEncoder
            fun drainVideo(endOfStream: Boolean) {
                while (true) {
                    val idx = activeVideoEncoder.dequeueOutputBuffer(videoBufInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return else break
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            pendingVideoFormat = activeVideoEncoder.outputFormat
                            maybeStartMuxer()
                        }
                        idx >= 0 -> {
                            val outBuf = activeVideoEncoder.getOutputBuffer(idx)
                            if (outBuf != null && videoBufInfo.size > 0 && (videoBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                outBuf.position(videoBufInfo.offset)
                                outBuf.limit(videoBufInfo.offset + videoBufInfo.size)
                                val copy = ByteArray(videoBufInfo.size)
                                outBuf.get(copy)
                                val infoCopy = MediaCodec.BufferInfo().apply {
                                    set(0, copy.size, videoBufInfo.presentationTimeUs, videoBufInfo.flags)
                                }
                                if (muxerStarted && videoTrackIdx >= 0) {
                                    activeMuxer.writeSampleData(videoTrackIdx, ByteBuffer.wrap(copy), infoCopy)
                                } else {
                                    pendingVideoSamples.addLast(copy to infoCopy)
                                }
                            }
                            activeVideoEncoder.releaseOutputBuffer(idx, false)
                            if ((videoBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                        }
                    }
                }
            }

            fun drainAudio(endOfStream: Boolean) {
                val enc = audioEncoder ?: return
                while (true) {
                    val idx = enc.dequeueOutputBuffer(audioBufInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return else break
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            pendingAudioFormat = enc.outputFormat
                            maybeStartMuxer()
                        }
                        idx >= 0 -> {
                            val outBuf = enc.getOutputBuffer(idx)
                            if (outBuf != null && audioBufInfo.size > 0 && (audioBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                outBuf.position(audioBufInfo.offset)
                                outBuf.limit(audioBufInfo.offset + audioBufInfo.size)
                                val copy = ByteArray(audioBufInfo.size)
                                outBuf.get(copy)
                                val infoCopy = MediaCodec.BufferInfo().apply {
                                    set(0, copy.size, audioBufInfo.presentationTimeUs, audioBufInfo.flags)
                                }
                                if (muxerStarted && audioTrackIdx >= 0) {
                                    activeMuxer.writeSampleData(audioTrackIdx, ByteBuffer.wrap(copy), infoCopy)
                                } else {
                                    pendingAudioSamples.addLast(copy to infoCopy)
                                }
                            }
                            enc.releaseOutputBuffer(idx, false)
                            if ((audioBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                        }
                    }
                }
            }

            fun flushPendingSamplesIfReady() {
                if (!muxerStarted) return
                while (pendingVideoSamples.isNotEmpty() && videoTrackIdx >= 0) {
                    val (bytes, info) = pendingVideoSamples.removeFirst()
                    activeMuxer.writeSampleData(videoTrackIdx, ByteBuffer.wrap(bytes), info)
                }
                while (pendingAudioSamples.isNotEmpty() && audioTrackIdx >= 0) {
                    val (bytes, info) = pendingAudioSamples.removeFirst()
                    activeMuxer.writeSampleData(audioTrackIdx, ByteBuffer.wrap(bytes), info)
                }
            }

            // Interleaved deterministic frame + audio encoding loop (bounded backpressure!)
            val totalAudioFrames = DxrAudioMixerMath.totalPcmFramesForDuration(durationMs, settings.audioSampleRateHz)
            var producedAudioFrames = 0L
            val audioChunkFrames = 1024
            val clipReadBufs = audioReaders.map { ShortArray(audioChunkFrames * settings.audioChannels) }
            val mixedChunk = ShortArray(audioChunkFrames * settings.audioChannels)

            emit(
                _state.value.copy(
                    status = ExportStatus.RENDERING,
                    encoderName = resolvedEncoderName,
                    renderBackendName = frameRenderer.backendName,
                    warnings = warnings,
                ),
            )
            val renderLoopStartMs = System.currentTimeMillis()

            for (frameIdx in 0 until sequence.frameCount) {
                coroutineContext.ensureActive()
                if (cancelFlag.get()) {
                    throw InterruptedException("Export cancelled by user")
                }

                val ptsUs = sequence.frameTimestampUs(frameIdx)
                val tsMs = ptsUs / 1_000L

                when (
                    val outcome = frameRenderer.renderFrameInto(
                        targetBitmap = frameBitmap,
                        project = project,
                        scene = scene,
                        workspaceMode = workspaceMode,
                        waveformsByAssetId = waveformsByAssetId,
                        loadedBitmaps = loadedBitmaps,
                        frameIndex = frameIdx,
                        timestampMs = tsMs,
                        strict3D = strict3D,
                    )
                ) {
                    is FrameRenderOutcome.Error -> error(outcome.message)
                    is FrameRenderOutcome.Success -> outcome.warnings.forEach { w -> if (w !in warnings) warnings.add(w) }
                }

                // Convert ARGB -> YUV420 planar/semi-planar and feed video encoder
                frameBitmap.getPixels(argbPixels, 0, width, 0, 0, width, height)
                val inIdx = videoEncoder.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf = videoEncoder.getInputBuffer(inIdx)!!
                    val img = runCatching { videoEncoder.getInputImage(inIdx) }.getOrNull()
                    if (img != null) {
                        writeArgbToImage(argbPixels, width, height, img)
                        videoEncoder.queueInputBuffer(inIdx, 0, yuvSize, ptsUs, 0)
                    } else {
                        argbToNv12(argbPixels, width, height, yuvScratch)
                        inBuf.clear()
                        val copyLen = minOf(inBuf.capacity(), yuvScratch.size)
                        inBuf.put(yuvScratch, 0, copyLen)
                        videoEncoder.queueInputBuffer(inIdx, 0, copyLen, ptsUs, 0)
                    }
                }
                drainVideo(endOfStream = false)

                // Interleave audio chunks up to current video timestamp so muxer stays tightly A/V synced
                if (encodeAudioTrack && audioEncoder != null) {
                    val targetAudioByFrame = ((ptsUs + sequence.frameDurationUs) * settings.audioSampleRateHz.toLong()) / 1_000_000L
                    while (producedAudioFrames < minOf(targetAudioByFrame, totalAudioFrames)) {
                        val framesThisChunk = minOf(audioChunkFrames.toLong(), totalAudioFrames - producedAudioFrames).toInt()
                        val chunkStartMs = (producedAudioFrames * 1_000L) / settings.audioSampleRateHz.toLong()
                        val mixInputs = audioReaders.mapIndexed { rIdx, (spec, reader) ->
                            val gain = spec.gainAtTimelineMs(chunkStartMs)
                            if (gain > 0.0001f) {
                                reader.readFrames(clipReadBufs[rIdx], framesThisChunk)
                            }
                            gain to clipReadBufs[rIdx]
                        }
                        DxrAudioMixerMath.mixIntoPcm16(mixedChunk, framesThisChunk, settings.audioChannels, mixInputs)
                        val aInIdx = audioEncoder.dequeueInputBuffer(10_000L)
                        if (aInIdx >= 0) {
                            val aBuf = audioEncoder.getInputBuffer(aInIdx)!!
                            aBuf.clear()
                            val bytesNeeded = framesThisChunk * settings.audioChannels * 2
                            aBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(mixedChunk, 0, framesThisChunk * settings.audioChannels)
                            val audioPtsUs = DxrAudioMixerMath.sampleOffsetToPtsUs(producedAudioFrames, settings.audioSampleRateHz)
                            audioEncoder.queueInputBuffer(aInIdx, 0, bytesNeeded, audioPtsUs, 0)
                            producedAudioFrames += framesThisChunk.toLong()
                        }
                        drainAudio(endOfStream = false)
                    }
                }

                flushPendingSamplesIfReady()

                if (frameIdx % 4 == 0 || frameIdx == sequence.frameCount - 1) {
                    val doneFrames = frameIdx + 1
                    val elapsedRenderMs = (System.currentTimeMillis() - renderLoopStartMs).coerceAtLeast(1L)
                    val remainingFrames = (sequence.frameCount - doneFrames).coerceAtLeast(0)
                    val etaMs = estimateRemainingMs(elapsedRenderMs, doneFrames, remainingFrames)
                    emit(
                        _state.value.copy(
                            status = ExportStatus.RENDERING,
                            renderedFrames = doneFrames,
                            estimatedRemainingMs = etaMs,
                            encoderName = resolvedEncoderName,
                            renderBackendName = frameRenderer.backendName,
                            warnings = warnings,
                        ),
                    )
                }
            }

            // Signal EOS for video and audio
            emit(_state.value.copy(status = ExportStatus.MUXING, renderedFrames = sequence.frameCount))
            val vEosIdx = videoEncoder.dequeueInputBuffer(10_000L)
            if (vEosIdx >= 0) {
                videoEncoder.queueInputBuffer(vEosIdx, 0, 0, sequence.frameTimestampUs(sequence.frameCount - 1) + sequence.frameDurationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            drainVideo(endOfStream = true)

            if (encodeAudioTrack && audioEncoder != null) {
                val aEosIdx = audioEncoder.dequeueInputBuffer(10_000L)
                if (aEosIdx >= 0) {
                    val endAudioPts = DxrAudioMixerMath.sampleOffsetToPtsUs(producedAudioFrames, settings.audioSampleRateHz)
                    audioEncoder.queueInputBuffer(aEosIdx, 0, 0, endAudioPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                drainAudio(endOfStream = true)
            }
            flushPendingSamplesIfReady()

            if (!muxerStarted) {
                error("MediaMuxer did not receive valid encoder output format.")
            }

            muxer.stop()
            muxer.release()
            muxer = null
            muxerStarted = false

            // Finalize into app-private output file (and copy to SAF destination URI if selected)
            if (!tempFile.exists() || tempFile.length() == 0L) {
                error("Generated MP4 file is empty or missing.")
            }
            tempFile.copyTo(finalLocalFile, overwrite = true)

            var finalUriString: String? = null
            if (destinationUri != null) {
                context.contentResolver.openOutputStream(destinationUri, "w")?.use { out ->
                    FileInputStream(finalLocalFile).use { input -> input.copyTo(out) }
                } ?: error("Failed to write to selected SAF destination URI.")
                finalUriString = destinationUri.toString()
            }

            // Reopen & verify generated MP4 container, streams, dimensions, duration & sample readability
            emit(_state.value.copy(status = ExportStatus.VERIFYING, estimatedRemainingMs = 0L))
            val verification = verifyExportedMp4(
                file = finalLocalFile,
                expectAudio = encodeAudioTrack,
                expectedWidthPx = width,
                expectedHeightPx = height,
                expectedDurationMs = durationMs,
            )
            if (!verification.reopenable || !verification.hasVideo) {
                error("Output verification failed: ${verification.error ?: "invalid MP4 container"}")
            }
            if (verification.durationMs > 0L && abs(verification.durationMs - durationMs) > 1_200L) {
                warnings.add("Container duration (${verification.durationMs}ms) differs from composition (${durationMs}ms) by >1.2s.")
            }

            val done = DxrExportResult(
                jobId = jobId,
                status = ExportStatus.SUCCEEDED,
                outputUriString = finalUriString,
                outputFilePath = finalLocalFile.absolutePath,
                outputFileName = finalLocalFile.name,
                fileSizeBytes = finalLocalFile.length(),
                durationMs = verification.durationMs.takeIf { it > 0L } ?: durationMs,
                frameCount = sequence.frameCount,
                renderedFrames = sequence.frameCount,
                hasVideoTrack = verification.hasVideo,
                hasAudioTrack = verification.hasAudio,
                videoMime = verification.videoMime,
                audioMime = verification.audioMime,
                widthPx = verification.widthPx.takeIf { it > 0 } ?: width,
                heightPx = verification.heightPx.takeIf { it > 0 } ?: height,
                fps = verification.fps.takeIf { it > 0 } ?: settings.fps,
                verifiedReopenable = true,
                warnings = warnings,
                encoderName = resolvedEncoderName,
                renderBackendName = frameRenderer.backendName,
                startedAtMs = startedAt,
                completedAtMs = System.currentTimeMillis(),
                estimatedRemainingMs = 0L,
            )
            ExportJobStore.save(context, done)
            emit(done)
            done
        } catch (t: Throwable) {
            val cancelled = t is InterruptedException || cancelFlag.get()
            runCatching { if (finalLocalFile.exists() && finalLocalFile.length() == 0L) finalLocalFile.delete() }
            val result = DxrExportResult(
                jobId = jobId,
                status = if (cancelled) ExportStatus.CANCELLED else ExportStatus.FAILED,
                outputFileName = fileName,
                durationMs = durationMs,
                frameCount = sequence.frameCount,
                renderedFrames = _state.value.renderedFrames,
                widthPx = width,
                heightPx = height,
                fps = settings.fps,
                errorMessage = if (cancelled) "Export cancelled and temporary files cleaned up." else (t.message ?: t::class.simpleName ?: "Export failed"),
                startedAtMs = startedAt,
                completedAtMs = System.currentTimeMillis(),
            )
            ExportJobStore.save(context, result)
            emit(result)
            result
        } finally {
            audioReaders.forEach { it.second.release() }
            runCatching { videoEncoder?.stop() }
            runCatching { videoEncoder?.release() }
            runCatching { audioEncoder?.stop() }
            runCatching { audioEncoder?.release() }
            val cleanupMuxer = muxer
            if (cleanupMuxer != null) {
                if (muxerStarted) runCatching { cleanupMuxer.stop() }
                runCatching { cleanupMuxer.release() }
            }
            frameBitmap?.takeIf { !it.isRecycled }?.recycle()
            runCatching { frameRenderer.release() }
            runCatching { if (tempFile.exists()) tempFile.delete() }
            runningFlag.set(false)
        }
    }

    private fun uniqueFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val stem = desiredName.removeSuffix(".mp4")
        var idx = 1
        while (candidate.exists() && idx < 999) {
            candidate = File(dir, "${stem}_$idx.mp4")
            idx++
        }
        return candidate
    }

    companion object {
        data class Mp4Verification(
            val reopenable: Boolean,
            val hasVideo: Boolean,
            val hasAudio: Boolean,
            val videoMime: String? = null,
            val audioMime: String? = null,
            val widthPx: Int = 0,
            val heightPx: Int = 0,
            val fps: Int = 0,
            val readableVideoSamples: Int = 0,
            val durationMs: Long = 0L,
            val error: String? = null,
        )

        /**
         * Pure deterministic ETA helper computed strictly from measured elapsed render work.
         */
        fun estimateRemainingMs(elapsedMs: Long, completedFrames: Int, remainingFrames: Int): Long {
            if (completedFrames <= 0 || remainingFrames <= 0 || elapsedMs <= 0L) return 0L
            val perFrameMs = elapsedMs.toDouble() / completedFrames.toDouble()
            return (perFrameMs * remainingFrames.toDouble()).toLong().coerceAtLeast(0L)
        }

        fun verifyExportedMp4(
            file: File,
            expectAudio: Boolean,
            expectedWidthPx: Int = 0,
            expectedHeightPx: Int = 0,
            expectedDurationMs: Long = 0L,
        ): Mp4Verification {
            if (!file.exists() || file.length() <= 0L) {
                return Mp4Verification(false, false, false, error = "File missing or 0 bytes")
            }
            val extractor = MediaExtractor()
            return try {
                extractor.setDataSource(file.absolutePath)
                var videoTrackIdx = -1
                var videoMime: String? = null
                var audioMime: String? = null
                var vidW = 0
                var vidH = 0
                var vidFps = 0
                var maxDurUs = 0L
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && videoTrackIdx < 0) {
                        videoTrackIdx = i
                        videoMime = mime
                        if (fmt.containsKey(MediaFormat.KEY_WIDTH)) vidW = fmt.getInteger(MediaFormat.KEY_WIDTH)
                        if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) vidH = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            vidFps = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE) }
                                .getOrElse { runCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrDefault(0) }
                        }
                    }
                    if (mime.startsWith("audio/")) audioMime = mime
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        maxDurUs = maxOf(maxDurUs, fmt.getLong(MediaFormat.KEY_DURATION))
                    }
                }
                var readableSamples = 0
                if (videoTrackIdx >= 0) {
                    extractor.selectTrack(videoTrackIdx)
                    val sampleBuf = ByteBuffer.allocateDirect(64 * 1024)
                    val n = extractor.readSampleData(sampleBuf, 0)
                    if (n > 0) readableSamples = 1
                }
                if (maxDurUs <= 0L) {
                    val mmr = MediaMetadataRetriever()
                    runCatching {
                        mmr.setDataSource(file.absolutePath)
                        val d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        maxDurUs = d * 1_000L
                    }
                    runCatching { mmr.release() }
                }
                val okAudio = !expectAudio || audioMime != null
                val okSize = expectedWidthPx <= 0 || expectedHeightPx <= 0 || (vidW == expectedWidthPx && vidH == expectedHeightPx)
                val durMs = maxDurUs / 1_000L
                val okDur = expectedDurationMs <= 0L || durMs == 0L || abs(durMs - expectedDurationMs) <= 2_000L
                Mp4Verification(
                    reopenable = videoMime != null && okAudio && readableSamples > 0 && okSize && okDur,
                    hasVideo = videoMime != null,
                    hasAudio = audioMime != null,
                    videoMime = videoMime,
                    audioMime = audioMime,
                    widthPx = vidW,
                    heightPx = vidH,
                    fps = vidFps,
                    readableVideoSamples = readableSamples,
                    durationMs = durMs,
                    error = when {
                        videoMime == null -> "No video track found in MP4."
                        !okAudio -> "Expected audio track missing in MP4."
                        readableSamples <= 0 -> "Video track contains no readable samples."
                        !okSize -> "Output dimensions (${vidW}×${vidH}) do not match expected (${expectedWidthPx}×${expectedHeightPx})."
                        !okDur -> "Output duration (${durMs}ms) deviates from expected (${expectedDurationMs}ms)."
                        else -> null
                    },
                )
            } catch (t: Throwable) {
                Mp4Verification(false, false, false, error = t.message ?: "MediaExtractor could not reopen MP4")
            } finally {
                runCatching { extractor.release() }
            }
        }

        private fun writeArgbToImage(pixels: IntArray, width: Int, height: Int, image: android.media.Image) {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            val yBuf = yPlane.buffer
            val uBuf = uPlane.buffer
            val vBuf = vPlane.buffer
            val yStride = yPlane.rowStride
            val uStride = uPlane.rowStride
            val vStride = vPlane.rowStride
            val uPixStride = uPlane.pixelStride
            val vPixStride = vPlane.pixelStride

            for (j in 0 until height) {
                for (i in 0 until width) {
                    val c = pixels[j * width + i]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                    yBuf.put(j * yStride + i, y.coerceIn(0, 255).toByte())
                    if (j % 2 == 0 && i % 2 == 0) {
                        val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                        val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                        val uPos = (j / 2) * uStride + (i / 2) * uPixStride
                        val vPos = (j / 2) * vStride + (i / 2) * vPixStride
                        if (uPos < uBuf.capacity()) uBuf.put(uPos, u.coerceIn(0, 255).toByte())
                        if (vPos < vBuf.capacity()) vBuf.put(vPos, v.coerceIn(0, 255).toByte())
                    }
                }
            }
        }

        private fun argbToNv12(pixels: IntArray, width: Int, height: Int, out: ByteArray) {
            var yIdx = 0
            var uvIdx = width * height
            for (j in 0 until height) {
                for (i in 0 until width) {
                    val c = pixels[j * width + i]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                    out[yIdx++] = y.coerceIn(0, 255).toByte()
                    if (j % 2 == 0 && i % 2 == 0 && uvIdx + 1 < out.size) {
                        val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                        val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                        out[uvIdx++] = u.coerceIn(0, 255).toByte()
                        out[uvIdx++] = v.coerceIn(0, 255).toByte()
                    }
                }
            }
        }
    }
}
