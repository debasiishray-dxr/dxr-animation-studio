package studio.dxr.animation.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.dxr.animation.animation.SupportedAudioFormat
import studio.dxr.animation.core.AssetReference
import studio.dxr.animation.core.AssetType
import studio.dxr.animation.core.FileStorageManager
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

data class AudioImportResult(
    val asset: AssetReference,
    val clip: AudioClip,
    val waveform: WaveformData,
    val analysis: AudioAnalysisResult,
    val warning: String? = null,
)

/**
 * Handles SAF audio import, managed app-private storage, SHA-256 deduplication, metadata extraction,
 * and streaming chunked decoding via Android [MediaExtractor] + [MediaCodec] (with pure-Kotlin WAV
 * streaming fallback so WAV files always analyze reliably even without codec acceleration).
 *
 * Never loads complete large audio files into memory.
 */
object AndroidAudioDecoder {

    private const val MAX_AUDIO_FILE_BYTES = 150L * 1024L * 1024L // 150 MB safety cap
    private const val COPY_BUFFER_BYTES = 32_768
    private const val CODEC_TIMEOUT_US = 10_000L

    data class AudioMetadata(
        val durationMs: Long,
        val sampleRateHz: Int,
        val channels: Int,
        val mimeType: String,
    )

    fun getAudioDir(context: Context): File =
        File(context.filesDir, "dxr_audio").apply { mkdirs() }

    fun getWaveformDir(context: Context): File =
        File(context.filesDir, "dxr_waveforms").apply { mkdirs() }

    /**
     * Imports a user-selected SAF audio document, stores a deduplicated copy inside app-private
     * storage, extracts metadata, generates a cached waveform, and runs onset/beat analysis off
     * the main thread.
     */
    suspend fun importFromSaf(
        context: Context,
        uri: Uri,
        projectId: String?,
        role: AudioTrackRole,
        trackId: String,
        sensitivity: Float = 0.55f,
    ): Result<AudioImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            FileStorageManager.tryTakePersistableReadPermission(context, uri)
            val info = FileStorageManager.inspectDocument(context, uri)
            if (info.sizeBytes > MAX_AUDIO_FILE_BYTES) {
                error("Audio file exceeds the 150 MB limit (${info.sizeBytes / (1024 * 1024)} MB).")
            }

            val format = SupportedAudioFormat.fromMimeOrName(info.mimeType, info.displayName)
            val ext = format.extension
            val tempFile = File(getAudioDir(context), "tmp_${UUID.randomUUID()}.$ext")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L

            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(COPY_BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > MAX_AUDIO_FILE_BYTES) {
                                error("Audio file exceeds the 150 MB limit.")
                            }
                            digest.update(buf, 0, read)
                            output.write(buf, 0, read)
                        }
                    }
                } ?: error("Unable to open audio stream from SAF.")

                if (totalBytes <= 0L) error("Selected audio file is empty.")
            } catch (t: Throwable) {
                tempFile.delete()
                throw t
            }

            val hashHex = digest.digest().joinToString("") { "%02x".format(it) }
            val managedFile = File(getAudioDir(context), "${hashHex.take(24)}.$ext")
            if (managedFile.exists() && managedFile.length() == totalBytes) {
                tempFile.delete()
            } else {
                if (managedFile.exists()) managedFile.delete()
                if (!tempFile.renameTo(managedFile)) {
                    tempFile.copyTo(managedFile, overwrite = true)
                    tempFile.delete()
                }
            }

            val metadata = extractMetadata(managedFile, format)
            val assetId = UUID.randomUUID().toString()
            var warning: String? = null

            val waveform = decodeWaveformStreaming(assetId, managedFile, format, metadata)
                .getOrElse { err ->
                    warning = "Waveform decode warning: ${err.message ?: "decoder unavailable"}"
                    WaveformData(
                        assetId = assetId,
                        sampleRateHz = metadata.sampleRateHz,
                        channels = metadata.channels,
                        durationMs = metadata.durationMs,
                    )
                }

            val cacheFile = File(getWaveformDir(context), "${hashHex.take(24)}.wave.json")
            val cachePath = WaveformCacheStore.save(cacheFile, waveform).getOrNull()

            val analysis = AudioWaveformAnalyzer.analyzeWaveform(waveform, sensitivity = sensitivity)
            val effectiveDuration = maxOf(metadata.durationMs, waveform.durationMs)

            val asset = AssetReference(
                id = assetId,
                projectId = projectId,
                displayName = info.displayName,
                uriString = uri.toString(),
                mimeType = metadata.mimeType.ifBlank { format.mimeType },
                assetType = AssetType.AUDIO,
                sizeBytes = totalBytes,
                localFilePath = managedFile.absolutePath,
                contentHash = hashHex,
            )

            val clip = AudioClip(
                assetId = assetId,
                displayName = info.displayName,
                localFilePath = managedFile.absolutePath,
                format = format,
                role = role,
                trackId = trackId,
                startMs = 0L,
                trimStartMs = 0L,
                trimEndMs = 0L,
                durationMs = effectiveDuration,
                sampleRateHz = metadata.sampleRateHz,
                channels = metadata.channels,
                waveformCachePath = cachePath,
            )

            AudioImportResult(
                asset = asset,
                clip = clip,
                waveform = waveform,
                analysis = analysis,
                warning = warning,
            )
        }
    }

    /**
     * Generates a real, cached 44.1kHz stereo/mono procedural preview WAV (e.g., for testing or
     * empty-project audio audition) only when explicitly invoked by the user.
     */
    suspend fun loadOrDecodeWaveform(clip: AudioClip): Result<WaveformData> = withContext(Dispatchers.IO) {
        WaveformCacheStore.load(clip.waveformCachePath)?.let { return@withContext Result.success(it) }
        val file = File(clip.localFilePath)
        if (!file.exists()) return@withContext Result.failure(IllegalStateException("Audio file missing: ${clip.displayName}"))
        val meta = extractMetadata(file, clip.format)
        decodeWaveformStreaming(clip.assetId, file, clip.format, meta)
    }

    private fun extractMetadata(file: File, fallbackFormat: SupportedAudioFormat): AudioMetadata {
        if (fallbackFormat == SupportedAudioFormat.WAV) {
            AudioWaveformAnalyzer.parseWavHeader(file)?.let { hdr ->
                return AudioMetadata(
                    durationMs = hdr.durationMs,
                    sampleRateHz = hdr.sampleRateHz,
                    channels = hdr.channels,
                    mimeType = fallbackFormat.mimeType,
                )
            }
        }
        var durationMs = 0L
        var sampleRate = 44100
        var channels = 2
        var mime = fallbackFormat.mimeType

        runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(file.absolutePath)
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.let { mime = it }
            } finally {
                mmr.release()
            }
        }
        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val trackMime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (trackMime.startsWith("audio/")) {
                        mime = trackMime
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                        }
                        break
                    }
                }
            } finally {
                extractor.release()
            }
        }
        return AudioMetadata(durationMs, sampleRate.coerceAtLeast(8000), channels.coerceAtLeast(1), mime)
    }

    private fun decodeWaveformStreaming(
        assetId: String,
        file: File,
        format: SupportedAudioFormat,
        metadata: AudioMetadata,
    ): Result<WaveformData> {
        if (format == SupportedAudioFormat.WAV) {
            val wavResult = AudioWaveformAnalyzer.analyzeWavFile(assetId, file)
            if (wavResult.isSuccess) return wavResult
        }
        return decodeWithMediaCodec(assetId, file, metadata)
    }

    /**
     * Streams compressed audio (MP3, AAC, M4A, FLAC, OGG) through [MediaExtractor] + [MediaCodec]
     * one buffer at a time, aggregating into waveform peak/RMS buckets immediately.
     */
    private fun decodeWithMediaCodec(
        assetId: String,
        file: File,
        metadata: AudioMetadata,
    ): Result<WaveformData> = runCatching {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            require(audioTrackIndex >= 0 && trackFormat != null) { "No decodable audio track found." }
            extractor.selectTrack(audioTrackIndex)

            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: error("Missing audio MIME type")
            val sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else metadata.sampleRateHz
            val channels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else metadata.channels

            val accumulator = AudioWaveformAnalyzer.StreamingAccumulator(
                assetId = assetId,
                sampleRateHz = sampleRate.coerceAtLeast(8000),
                channels = channels.coerceAtLeast(1),
            )

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var scratchBytes = ByteArray(16_384)
            var outputChannels = channels.coerceAtLeast(1)

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)
                when {
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                if (scratchBytes.size < info.size) scratchBytes = ByteArray(info.size)
                                outBuf.get(scratchBytes, 0, info.size)
                                accumulator.pushPcm16Interleaved(scratchBytes, info.size, outputChannels)
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outputChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                }
            }

            accumulator.finish(explicitDurationMs = metadata.durationMs)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
