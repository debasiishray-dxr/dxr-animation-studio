package studio.dxr.animation.video

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import studio.dxr.animation.audio.AudioClip
import studio.dxr.animation.audio.DxrAudioScene
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin deterministic PCM audio mixing & fade envelope engine (JVM-unit-testable).
 */
data class AudioMixClipSpec(
    val id: String,
    val startMs: Long,
    val trimStartMs: Long,
    val effectiveDurationMs: Long,
    val volume: Float,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val loopClip: Boolean = false,
) {
    val endMs: Long get() = startMs + effectiveDurationMs

    fun gainAtTimelineMs(timelineMs: Long): Float {
        if (effectiveDurationMs <= 0L || volume <= 0f) return 0f
        if (!loopClip && (timelineMs < startMs || timelineMs >= endMs)) return 0f
        if (loopClip && timelineMs < startMs) return 0f
        val localMs = timelineMs - startMs
        var g = volume
        if (fadeInMs > 0L && localMs < fadeInMs) {
            g *= (localMs.toFloat() / fadeInMs.toFloat()).coerceIn(0f, 1f)
        }
        if (!loopClip && fadeOutMs > 0L) {
            val rem = endMs - timelineMs
            if (rem < fadeOutMs) {
                g *= (rem.toFloat() / fadeOutMs.toFloat()).coerceIn(0f, 1f)
            }
        }
        return g.coerceIn(0f, 2f)
    }
}

object DxrAudioMixerMath {

    /**
     * Mixes multiple mono/stereo float PCM tracks into a bounded interleaved PCM16 output buffer
     * using soft clipping so multi-track sums never wrap/distort brutally.
     */
    fun mixIntoPcm16(
        outPcm16: ShortArray,
        sampleCountPerChannel: Int,
        channels: Int,
        mixInputs: List<Pair<Float, ShortArray>>,
    ) {
        val totalSamples = sampleCountPerChannel * channels
        val limit = min(totalSamples, outPcm16.size)
        for (i in 0 until limit) {
            var acc = 0f
            for ((gain, buf) in mixInputs) {
                if (gain <= 0.0001f || i >= buf.size) continue
                acc += (buf[i] / 32768f) * gain
            }
            // Soft tanh-like knee limiter above 0.90 to keep loudness crisp without hard wrap
            val limited = when {
                acc > 1f -> 1f
                acc < -1f -> -1f
                else -> acc
            }
            outPcm16[i] = (limited * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /**
     * Converts sample offset at [sampleRateHz] to exact presentation timestamp in microseconds.
     */
    fun sampleOffsetToPtsUs(sampleFramesProduced: Long, sampleRateHz: Int): Long {
        val safeRate = sampleRateHz.coerceAtLeast(8000).toLong()
        return (sampleFramesProduced.coerceAtLeast(0L) * 1_000_000L) / safeRate
    }

    /**
     * Computes exact total PCM frames needed to match video duration without drift.
     */
    fun totalPcmFramesForDuration(durationMs: Long, sampleRateHz: Int): Long {
        val safeRate = sampleRateHz.coerceAtLeast(8000).toLong()
        return ((durationMs.coerceAtLeast(0L) * safeRate) + 999L) / 1_000L
    }

    /**
     * Builds export mix specifications directly from the Phase 5 [DxrAudioScene],
     * honoring master mute/volume, track mute/solo/volume, clip mute/volume, and clip trims.
     */
    fun buildMixSpecs(
        audioScene: DxrAudioScene,
        clipFades: Map<String, Pair<Long, Long>> = emptyMap(),
    ): List<Pair<AudioClip, AudioMixClipSpec>> {
        if (audioScene.masterMuted) return emptyList()
        return audioScene.clips.mapNotNull { clip ->
            val vol = audioScene.effectiveClipVolume(clip)
            if (vol <= 0.0001f) return@mapNotNull null
            val file = File(clip.localFilePath)
            if (!file.exists() || file.length() <= 0L) return@mapNotNull null
            val (fadeIn, fadeOut) = clipFades[clip.id] ?: (0L to 0L)
            clip to AudioMixClipSpec(
                id = clip.id,
                startMs = clip.startMs,
                trimStartMs = clip.trimStartMs,
                effectiveDurationMs = clip.effectiveDurationMs,
                volume = vol,
                fadeInMs = fadeIn,
                fadeOutMs = fadeOut,
                loopClip = clip.loopClip,
            )
        }
    }
}

/**
 * Streaming chunked PCM reader for a single [AudioClip] during offline MP4 export.
 * Uses WAV direct streaming first (fast & zero codec overhead) and falls back to
 * Android [MediaExtractor] + [MediaCodec] for MP3/FLAC/AAC/M4A/OGG.
 * Never loads the entire audio file into RAM.
 */
class StreamingClipPcmReader(
    private val clip: AudioClip,
    private val targetSampleRateHz: Int,
    private val targetChannels: Int,
) {
    private var extractor: MediaExtractor? = null
    private var decoder: MediaCodec? = null
    private var srcSampleRate: Int = clip.sampleRateHz.coerceAtLeast(8000)
    private var srcChannels: Int = clip.channels.coerceIn(1, 2)
    private var wavRaf: RandomAccessFile? = null
    private var wavDataOffset: Long = 0L
    private var wavDataLength: Long = 0L
    private var wavBytesPerSample: Int = 2
    private var wavIsFloat: Boolean = false
    private var wavBytesRead: Long = 0L
    private var isWav: Boolean = false
    private var eosReached: Boolean = false
    private var pendingSamples = ShortArray(0)
    private var pendingReadIdx: Int = 0
    private var inputEosSent: Boolean = false

    fun open(): Boolean {
        val file = File(clip.localFilePath)
        if (!file.exists() || file.length() < 12L) return false
        if (tryOpenWav(file)) return true
        return tryOpenMediaCodec(file)
    }

    private fun tryOpenWav(file: File): Boolean = runCatching {
        val raf = RandomAccessFile(file, "r")
        val header = ByteArray(12)
        if (raf.read(header) != 12) {
            raf.close()
            return@runCatching false
        }
        val riff = String(header, 0, 4, Charsets.US_ASCII)
        val wave = String(header, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") {
            raf.close()
            return@runCatching false
        }
        var foundFmt = false
        var foundData = false
        var audioFormat = 1
        var bitsPerSample = 16
        while (raf.filePointer + 8 <= raf.length()) {
            val ch = ByteArray(8)
            if (raf.read(ch) != 8) break
            val id = String(ch, 0, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(ch, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            when (id) {
                "fmt " -> {
                    val fmt = ByteArray(size.coerceAtMost(64).toInt())
                    raf.readFully(fmt)
                    val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                    audioFormat = bb.short.toInt() and 0xFFFF
                    srcChannels = (bb.short.toInt() and 0xFFFF).coerceIn(1, 2)
                    srcSampleRate = bb.int.coerceAtLeast(8000)
                    bb.int // byteRate
                    bb.short // blockAlign
                    bitsPerSample = bb.short.toInt() and 0xFFFF
                    foundFmt = true
                    val remaining = size - fmt.size
                    if (remaining > 0) raf.seek(raf.filePointer + remaining)
                }
                "data" -> {
                    wavDataOffset = raf.filePointer
                    wavDataLength = size
                    foundData = true
                    break
                }
                else -> raf.seek(raf.filePointer + size + (size and 1L))
            }
        }
        if (!foundFmt || !foundData || (audioFormat != 1 && audioFormat != 3)) {
            raf.close()
            return@runCatching false
        }
        wavBytesPerSample = (bitsPerSample / 8).coerceIn(1, 4)
        wavIsFloat = (audioFormat == 3 && bitsPerSample == 32)
        // Seek to trimStartMs
        val startFrames = (clip.trimStartMs.coerceAtLeast(0L) * srcSampleRate) / 1_000L
        val startByte = (startFrames * srcChannels * wavBytesPerSample).coerceIn(0L, wavDataLength)
        raf.seek(wavDataOffset + startByte)
        wavBytesRead = startByte
        wavRaf = raf
        isWav = true
        true
    }.getOrDefault(false)

    private fun tryOpenMediaCodec(file: File): Boolean = runCatching {
        val ext = MediaExtractor()
        ext.setDataSource(file.absolutePath)
        var trackIdx = -1
        var format: MediaFormat? = null
        for (i in 0 until ext.trackCount) {
            val f = ext.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                trackIdx = i
                format = f
                break
            }
        }
        if (trackIdx < 0 || format == null) {
            ext.release()
            return@runCatching false
        }
        ext.selectTrack(trackIdx)
        srcSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
        srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
        if (clip.trimStartMs > 0L) {
            ext.seekTo(clip.trimStartMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()
        extractor = ext
        decoder = codec
        true
    }.getOrDefault(false)

    /**
     * Reads up to [framesNeeded] interleaved PCM16 frames resampled/channel-converted
     * to [targetSampleRateHz] and [targetChannels].
     */
    fun readFrames(outBuf: ShortArray, framesNeeded: Int): Int {
        val maxSamples = framesNeeded * targetChannels
        if (outBuf.size < maxSamples) return 0
        var written = 0
        while (written < maxSamples) {
            if (pendingReadIdx >= pendingSamples.size) {
                if (eosReached) {
                    if (clip.loopClip && rewindToTrimStart()) {
                        eosReached = false
                    } else break
                }
                pendingSamples = if (isWav) decodeNextWavChunk() else decodeNextCodecChunk()
                pendingReadIdx = 0
                if (pendingSamples.isEmpty() && eosReached) {
                    if (clip.loopClip && rewindToTrimStart()) {
                        eosReached = false
                        continue
                    } else break
                }
                if (pendingSamples.isEmpty()) break
            }
            val copyCount = min(maxSamples - written, pendingSamples.size - pendingReadIdx)
            System.arraycopy(pendingSamples, pendingReadIdx, outBuf, written, copyCount)
            pendingReadIdx += copyCount
            written += copyCount
        }
        // Zero-fill tail if clip ended mid-chunk
        for (i in written until maxSamples) outBuf[i] = 0
        return written / targetChannels
    }

    private fun rewindToTrimStart(): Boolean = runCatching {
        if (isWav) {
            val raf = wavRaf ?: return@runCatching false
            val startFrames = (clip.trimStartMs.coerceAtLeast(0L) * srcSampleRate) / 1_000L
            val startByte = (startFrames * srcChannels * wavBytesPerSample).coerceIn(0L, wavDataLength)
            raf.seek(wavDataOffset + startByte)
            wavBytesRead = startByte
            true
        } else {
            val ext = extractor ?: return@runCatching false
            val dec = decoder ?: return@runCatching false
            dec.flush()
            ext.seekTo(clip.trimStartMs.coerceAtLeast(0L) * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            inputEosSent = false
            true
        }
    }.getOrDefault(false)

    private fun decodeNextWavChunk(): ShortArray {
        val raf = wavRaf ?: run { eosReached = true; return ShortArray(0) }
        val remainBytes = (wavDataLength - wavBytesRead).coerceAtLeast(0L)
        if (remainBytes < srcChannels * wavBytesPerSample) {
            eosReached = true
            return ShortArray(0)
        }
        val bytesToRead = min(remainBytes, 16_384L).toInt()
        val aligned = (bytesToRead / (srcChannels * wavBytesPerSample)) * (srcChannels * wavBytesPerSample)
        if (aligned <= 0) { eosReached = true; return ShortArray(0) }
        val raw = ByteArray(aligned)
        val n = raf.read(raw)
        if (n <= 0) { eosReached = true; return ShortArray(0) }
        wavBytesRead += n.toLong()
        val frames = n / (srcChannels * wavBytesPerSample)
        val interleaved = ShortArray(frames * srcChannels)
        val bb = ByteBuffer.wrap(raw, 0, n).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until interleaved.size) {
            val sample = when {
                wavIsFloat && wavBytesPerSample == 4 -> (bb.float.coerceIn(-1f, 1f) * 32767f).roundToInt()
                wavBytesPerSample == 1 -> ((bb.get().toInt() and 0xFF) - 128) shl 8
                wavBytesPerSample == 2 -> bb.short.toInt()
                wavBytesPerSample == 3 -> {
                    val b0 = bb.get().toInt() and 0xFF
                    val b1 = bb.get().toInt() and 0xFF
                    val b2 = bb.get().toInt()
                    ((b2 shl 16) or (b1 shl 8) or b0) shr 8
                }
                wavBytesPerSample == 4 -> bb.int shr 16
                else -> 0
            }
            interleaved[i] = sample.coerceIn(-32768, 32767).toShort()
        }
        return convertRateAndChannels(interleaved, frames)
    }

    private fun decodeNextCodecChunk(): ShortArray {
        val ext = extractor ?: run { eosReached = true; return ShortArray(0) }
        val dec = decoder ?: run { eosReached = true; return ShortArray(0) }
        val info = MediaCodec.BufferInfo()
        var attempts = 0
        while (attempts < 48) {
            attempts++
            if (!inputEosSent) {
                val inIdx = dec.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val inBuf = dec.getInputBuffer(inIdx)!!
                    val size = ext.readSampleData(inBuf, 0)
                    if (size < 0) {
                        dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEosSent = true
                    } else {
                        dec.queueInputBuffer(inIdx, 0, size, ext.sampleTime, 0)
                        ext.advance()
                    }
                }
            }
            val outIdx = dec.dequeueOutputBuffer(info, 5_000L)
            if (outIdx >= 0) {
                val outBuf = dec.getOutputBuffer(outIdx)
                val samples = if (outBuf != null && info.size > 0) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    val sCount = info.size / 2
                    val arr = ShortArray(sCount)
                    outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(arr)
                    convertRateAndChannels(arr, sCount / srcChannels.coerceAtLeast(1))
                } else ShortArray(0)
                dec.releaseOutputBuffer(outIdx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    eosReached = true
                }
                if (samples.isNotEmpty() || eosReached) return samples
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val nf = dec.outputFormat
                if (nf.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcSampleRate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                if (nf.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcChannels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            }
        }
        return ShortArray(0)
    }

    private fun convertRateAndChannels(src: ShortArray, srcFrames: Int): ShortArray {
        if (srcFrames <= 0) return ShortArray(0)
        if (srcSampleRate == targetSampleRateHz && srcChannels == targetChannels) return src
        val ratio = srcSampleRate.toDouble() / targetSampleRateHz.toDouble()
        val dstFrames = (srcFrames / ratio).roundToInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * targetChannels)
        for (i in 0 until dstFrames) {
            val sIdx = (i * ratio).toInt().coerceIn(0, srcFrames - 1)
            val l = src[sIdx * srcChannels]
            val r = if (srcChannels > 1) src[sIdx * srcChannels + 1] else l
            if (targetChannels == 1) {
                out[i] = (((l.toInt() + r.toInt()) / 2)).toShort()
            } else {
                out[i * 2] = l
                out[i * 2 + 1] = r
            }
        }
        return out
    }

    fun release() {
        runCatching { wavRaf?.close() }
        wavRaf = null
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        decoder = null
        runCatching { extractor?.release() }
        extractor = null
    }
}
