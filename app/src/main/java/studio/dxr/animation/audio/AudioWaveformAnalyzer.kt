package studio.dxr.animation.audio

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import studio.dxr.animation.animation.AnimatableProperty
import studio.dxr.animation.animation.CameraAnimatableProperty
import studio.dxr.animation.animation.CameraKeyframe
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.PropertyKeyframe
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.d3.BoneKeyframe
import studio.dxr.animation.d3.BoneTransform
import studio.dxr.animation.d3.HumanoidBone
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Streaming waveform, RMS, silence, peak, and onset/beat analyzer (pure Kotlin — zero Android deps).
 * Processes audio in bounded chunks so large files are never loaded wholly into memory.
 */
object AudioWaveformAnalyzer {

    const val DEFAULT_BUCKET_MS = 20f
    private const val STREAM_CHUNK_BYTES = 16_384

    data class WavHeader(
        val audioFormat: Int, // 1 = PCM, 3 = IEEE Float
        val channels: Int,
        val sampleRateHz: Int,
        val bitsPerSample: Int,
        val dataOffsetBytes: Long,
        val dataSizeBytes: Long,
    ) {
        val bytesPerSample: Int get() = (bitsPerSample / 8).coerceAtLeast(1)
        val frameStrideBytes: Int get() = bytesPerSample * channels.coerceAtLeast(1)
        val durationMs: Long
            get() {
                if (sampleRateHz <= 0 || frameStrideBytes <= 0) return 0L
                val totalFrames = dataSizeBytes / frameStrideBytes
                return (totalFrames * 1000L) / sampleRateHz
            }
    }

    /**
     * Parses a RIFF/WAVE header cleanly, skipping metadata chunks (JUNK, LIST, id3, fact, etc.).
     */
    fun parseWavHeader(file: File): WavHeader? =
        FileInputStream(file).use { parseWavHeader(BufferedInputStream(it)) }

    fun parseWavHeader(stream: InputStream): WavHeader? {
        val riff = ByteArray(12)
        if (readFully(stream, riff) < 12) return null
        if (String(riff, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(riff, 8, 4, Charsets.US_ASCII) != "WAVE") return null

        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var offset = 12L

        val header = ByteArray(8)
        while (readFully(stream, header) == 8) {
            val chunkId = String(header, 0, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(header, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            offset += 8L

            when (chunkId) {
                "fmt " -> {
                    val fmtLen = chunkSize.toInt().coerceAtLeast(16).coerceAtMost(1024)
                    val fmtBytes = ByteArray(fmtLen)
                    val got = readFully(stream, fmtBytes)
                    if (got < 16) return null
                    val bb = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                    audioFormat = bb.short.toInt() and 0xFFFF
                    channels = bb.short.toInt() and 0xFFFF
                    sampleRate = bb.int
                    bb.int // byteRate
                    bb.short // blockAlign
                    bitsPerSample = bb.short.toInt() and 0xFFFF
                    offset += got
                    val remaining = chunkSize - got
                    if (remaining > 0) skipFully(stream, remaining).also { offset += it }
                }
                "data" -> {
                    if (audioFormat == 0 || channels <= 0 || sampleRate <= 0 || bitsPerSample <= 0) return null
                    return WavHeader(
                        audioFormat = audioFormat,
                        channels = channels,
                        sampleRateHz = sampleRate,
                        bitsPerSample = bitsPerSample,
                        dataOffsetBytes = offset,
                        dataSizeBytes = chunkSize,
                    )
                }
                else -> {
                    val padded = chunkSize + (chunkSize and 1L)
                    offset += skipFully(stream, padded)
                }
            }
        }
        return null
    }

    /**
     * Streaming accumulator that down-mixes incoming mono/interleaved PCM samples into bounded
     * waveform peak & RMS buckets without holding the raw audio signal in memory.
     */
    class StreamingAccumulator(
        private val assetId: String,
        val sampleRateHz: Int,
        val channels: Int,
        private val bucketDurationMs: Float = DEFAULT_BUCKET_MS,
    ) {
        private val samplesPerBucket: Int = ((sampleRateHz * bucketDurationMs) / 1000f).roundToInt().coerceAtLeast(1)
        private val peaks = ArrayList<Float>(1024)
        private val rmsList = ArrayList<Float>(1024)

        private var bucketPeak = 0f
        private var bucketSumSq = 0.0
        private var bucketCount = 0
        private var totalFrames = 0L
        private var globalMaxPeak = 0f

        fun pushMonoSamples(samples: FloatArray, count: Int = samples.size) {
            val safeCount = count.coerceIn(0, samples.size)
            for (i in 0 until safeCount) {
                val s = samples[i].coerceIn(-1f, 1f)
                val a = abs(s)
                if (a > bucketPeak) bucketPeak = a
                bucketSumSq += (s * s).toDouble()
                bucketCount++
                totalFrames++

                if (bucketCount >= samplesPerBucket) {
                    flushBucket()
                }
            }
        }

        fun pushPcm16Interleaved(bytes: ByteArray, length: Int, ch: Int = channels) {
            val safeCh = ch.coerceAtLeast(1)
            val frameBytes = 2 * safeCh
            val frames = length / frameBytes
            val bb = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.LITTLE_ENDIAN)
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until safeCh) {
                    sum += bb.getShort(f * frameBytes + c * 2) / 32768f
                }
                val mono = (sum / safeCh).coerceIn(-1f, 1f)
                val a = abs(mono)
                if (a > bucketPeak) bucketPeak = a
                bucketSumSq += (mono * mono).toDouble()
                bucketCount++
                totalFrames++
                if (bucketCount >= samplesPerBucket) flushBucket()
            }
        }

        private fun flushBucket() {
            if (bucketCount <= 0) return
            val rms = sqrt(bucketSumSq / bucketCount).toFloat().coerceIn(0f, 1f)
            peaks.add(bucketPeak)
            rmsList.add(rms)
            if (bucketPeak > globalMaxPeak) globalMaxPeak = bucketPeak
            bucketPeak = 0f
            bucketSumSq = 0.0
            bucketCount = 0
        }

        fun finish(explicitDurationMs: Long = 0L): WaveformData {
            if (bucketCount > 0) flushBucket()
            val computedMs = if (sampleRateHz > 0) (totalFrames * 1000L) / sampleRateHz else 0L
            return WaveformData(
                assetId = assetId,
                sampleRateHz = sampleRateHz,
                channels = channels,
                durationMs = if (explicitDurationMs > 0L) explicitDurationMs else computedMs,
                bucketDurationMs = bucketDurationMs,
                peaks = peaks.toList(),
                rms = rmsList.toList(),
                maxPeak = globalMaxPeak,
            )
        }
    }

    /**
     * Streams a WAV file off disk in bounded chunks to generate [WaveformData].
     */
    fun analyzeWavFile(
        assetId: String,
        file: File,
        bucketDurationMs: Float = DEFAULT_BUCKET_MS,
    ): Result<WaveformData> = runCatching {
        val header = parseWavHeader(file) ?: error("Invalid or unsupported WAV file header.")
        val acc = StreamingAccumulator(
            assetId = assetId,
            sampleRateHz = header.sampleRateHz,
            channels = header.channels,
            bucketDurationMs = bucketDurationMs,
        )
        FileInputStream(file).use { fis ->
            skipFully(fis, header.dataOffsetBytes)
            var remaining = header.dataSizeBytes
            val stride = header.frameStrideBytes
            val alignedChunk = ((STREAM_CHUNK_BYTES / stride).coerceAtLeast(1)) * stride
            val buffer = ByteArray(alignedChunk)
            val monoBatch = FloatArray(alignedChunk / stride)

            while (remaining > 0) {
                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                val read = fis.read(buffer, 0, toRead)
                if (read <= 0) break
                val frames = read / stride
                decodeInterleavedToMono(buffer, frames, header, monoBatch)
                acc.pushMonoSamples(monoBatch, frames)
                remaining -= read
            }
        }
        acc.finish(explicitDurationMs = header.durationMs)
    }

    private fun decodeInterleavedToMono(src: ByteArray, frames: Int, header: WavHeader, outMono: FloatArray) {
        val ch = header.channels.coerceAtLeast(1)
        val bps = header.bytesPerSample
        val bb = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            var sum = 0f
            val frameBase = f * header.frameStrideBytes
            for (c in 0 until ch) {
                val pos = frameBase + c * bps
                val sample = when {
                    header.audioFormat == 3 && header.bitsPerSample == 32 -> bb.getFloat(pos)
                    header.audioFormat == 1 && header.bitsPerSample == 16 -> bb.getShort(pos) / 32768f
                    header.audioFormat == 1 && header.bitsPerSample == 8 -> ((src[pos].toInt() and 0xFF) - 128) / 128f
                    header.audioFormat == 1 && header.bitsPerSample == 24 -> {
                        val b0 = src[pos].toInt() and 0xFF
                        val b1 = src[pos + 1].toInt() and 0xFF
                        val b2 = src[pos + 2].toInt() // signed MSB
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v / 8_388_608f
                    }
                    header.audioFormat == 1 && header.bitsPerSample == 32 -> bb.getInt(pos) / 2_147_483_648f
                    else -> 0f
                }
                sum += sample
            }
            outMono[f] = (sum / ch).coerceIn(-1f, 1f)
        }
    }

    /**
     * Generates deterministic PCM mono waveform directly (used by unit tests & procedural fixtures).
     */
    fun analyzeMonoSamples(
        assetId: String,
        samples: FloatArray,
        sampleRateHz: Int,
        bucketDurationMs: Float = DEFAULT_BUCKET_MS,
    ): WaveformData {
        val acc = StreamingAccumulator(assetId, sampleRateHz, channels = 1, bucketDurationMs = bucketDurationMs)
        acc.pushMonoSamples(samples, samples.size)
        return acc.finish()
    }

    /**
     * Runs RMS stats, silence detection, peak detection, and **positive energy-flux onset detection**
     * with adaptive local mean + stddev thresholding and minimum inter-onset refractory spacing.
     * Also estimates BPM via inter-onset-interval (IOI) histogram clustering.
     *
     * Does NOT label every amplitude peak as a musical beat.
     */
    fun analyzeWaveform(
        waveform: WaveformData,
        sensitivity: Float = 0.55f,
        silenceThreshold: Float = 0.025f,
        minSilenceMs: Long = 220L,
        minBeatIntervalMs: Long = 240L, // caps at ~250 BPM max to avoid double-triggers
    ): AudioAnalysisResult {
        val rms = waveform.rms
        val peaks = waveform.peaks
        val bucketMs = waveform.bucketDurationMs.coerceAtLeast(1f)
        if (rms.isEmpty()) {
            return AudioAnalysisResult(assetId = waveform.assetId, sensitivity = sensitivity)
        }

        val rmsMax = rms.maxOrNull() ?: 0f
        val rmsMean = rms.average().toFloat()

        // 1. Silence detection
        val silences = mutableListOf<SilenceRange>()
        var silStartIdx = -1
        for (i in rms.indices) {
            if (rms[i] < silenceThreshold) {
                if (silStartIdx < 0) silStartIdx = i
            } else if (silStartIdx >= 0) {
                val sMs = (silStartIdx * bucketMs).toLong()
                val eMs = (i * bucketMs).toLong()
                if (eMs - sMs >= minSilenceMs) silences.add(SilenceRange(sMs, eMs))
                silStartIdx = -1
            }
        }
        if (silStartIdx >= 0) {
            val sMs = (silStartIdx * bucketMs).toLong()
            val eMs = (rms.size * bucketMs).toLong()
            if (eMs - sMs >= minSilenceMs) silences.add(SilenceRange(sMs, eMs))
        }

        // 2. Amplitude peak detection (distinct from onset/beat detection)
        val peakThreshold = max(silenceThreshold * 2.5f, rmsMax * (0.72f - sensitivity.coerceIn(0f, 1f) * 0.3f))
        val peakTimes = mutableListOf<Long>()
        var lastPeakMs = -minBeatIntervalMs
        for (i in 1 until peaks.lastIndex) {
            val p = peaks[i]
            val tMs = (i * bucketMs).toLong()
            if (p >= peakThreshold && p >= peaks[i - 1] && p >= peaks[i + 1] && (tMs - lastPeakMs) >= minBeatIntervalMs) {
                peakTimes.add(tMs)
                lastPeakMs = tMs
            }
        }

        // 3. Half-wave rectified energy-derivative (novelty / onset flux function)
        val flux = FloatArray(rms.size)
        for (i in 1 until rms.size) {
            val diff = rms[i] - rms[i - 1]
            flux[i] = if (diff > 0f) diff else 0f
        }

        // 4. Adaptive local threshold over sliding window (~400ms each side)
        val halfWin = (400f / bucketMs).roundToInt().coerceIn(4, 30)
        // Higher sensitivity -> lower sigma multiplier
        val sigmaMul = 1.95f - sensitivity.coerceIn(0f, 1f) * 1.15f
        val globalFluxFloor = max(0.012f, (flux.maxOrNull() ?: 0f) * (0.28f - sensitivity.coerceIn(0f, 1f) * 0.14f))

        val onsetTimes = mutableListOf<Long>()
        val beatMarkers = mutableListOf<AudioBeatMarker>()
        var lastOnsetMs = -minBeatIntervalMs

        for (i in 1 until flux.lastIndex) {
            val f = flux[i]
            if (f < globalFluxFloor) continue
            // Local maximum in flux
            if (f < flux[i - 1] || f < flux[i + 1]) continue

            val wStart = (i - halfWin).coerceAtLeast(0)
            val wEnd = (i + halfWin).coerceAtMost(flux.lastIndex)
            var sum = 0.0
            val count = (wEnd - wStart + 1).coerceAtLeast(1)
            for (k in wStart..wEnd) sum += flux[k]
            val mean = (sum / count).toFloat()
            var varSum = 0.0
            for (k in wStart..wEnd) {
                val d = flux[k] - mean
                varSum += d * d
            }
            val std = sqrt(varSum / count).toFloat()
            val adaptiveThresh = max(globalFluxFloor, mean + sigmaMul * std)
            val tMs = (i * bucketMs).toLong()

            if (f >= adaptiveThresh && (tMs - lastOnsetMs) >= minBeatIntervalMs) {
                val normStrength = (f / (flux.maxOrNull()?.coerceAtLeast(0.001f) ?: 1f)).coerceIn(0.15f, 1.0f)
                onsetTimes.add(tMs)
                beatMarkers.add(
                    AudioBeatMarker(
                        timeMs = tMs,
                        strength = normStrength,
                        label = "Onset ${beatMarkers.size + 1}",
                        isManual = false,
                    ),
                )
                lastOnsetMs = tMs
            }
        }

        val estimatedBpm = estimateBpmFromOnsets(onsetTimes)

        return AudioAnalysisResult(
            assetId = waveform.assetId,
            analyzedAtEpochMs = System.currentTimeMillis(),
            sensitivity = sensitivity,
            peakTimesMs = peakTimes,
            onsetTimesMs = onsetTimes,
            silenceRanges = silences,
            estimatedBpm = estimatedBpm,
            detectedBeats = beatMarkers,
            rmsMax = rmsMax,
            rmsMean = rmsMean,
        )
    }

    private fun estimateBpmFromOnsets(onsetsMs: List<Long>): Float? {
        if (onsetsMs.size < 3) return null
        val histogram = mutableMapOf<Int, Int>() // quantized BPM bin (2 BPM resolution) -> count
        for (i in 0 until onsetsMs.lastIndex) {
            val delta = onsetsMs[i + 1] - onsetsMs[i]
            if (delta in 240L..1500L) {
                var bpm = 60_000f / delta.toFloat()
                while (bpm < 70f) bpm *= 2f
                while (bpm > 180f) bpm /= 2f
                val bin = (bpm / 2f).roundToInt() * 2
                histogram[bin] = (histogram[bin] ?: 0) + 1
            }
        }
        val best = histogram.maxByOrNull { it.value } ?: return null
        return if (best.value >= 2) best.key.toFloat() else null
    }

    /**
     * Evaluates continuous mouth opening `[minMouthOpen..maxMouthOpen]` driven solely by RMS audio
     * amplitude with threshold gating, sensitivity gain, and exponential attack/release smoothing.
     *
     * Explicitly amplitude-driven — NOT phoneme recognition.
     */
    fun computeAmplitudeMouthOpenAtMs(
        waveform: WaveformData?,
        timeMs: Long,
        config: AmplitudeLipSyncConfig,
    ): Float {
        if (waveform == null || waveform.rms.isEmpty()) return config.minMouthOpen
        val bucketMs = waveform.bucketDurationMs.coerceAtLeast(1f)
        val targetIdx = (timeMs.coerceAtLeast(0L) / bucketMs).toInt().coerceIn(0, waveform.rms.lastIndex)

        // Warm up envelope from ~300ms prior so seeking yields deterministic smoothed results!
        val warmupBuckets = (320f / bucketMs).roundToInt().coerceAtLeast(1)
        val startIdx = (targetIdx - warmupBuckets).coerceAtLeast(0)
        val attackCoeff = if (config.attackMs <= 1f) 1f else (1f - exp(-bucketMs / config.attackMs)).coerceIn(0.05f, 1f)
        val releaseCoeff = if (config.releaseMs <= 1f) 1f else (1f - exp(-bucketMs / config.releaseMs)).coerceIn(0.02f, 1f)
        val smoothBlend = (1f - config.smoothing.coerceIn(0f, 0.92f)).coerceIn(0.08f, 1f)

        var env = 0f
        for (i in startIdx..targetIdx) {
            val raw = waveform.rms[i]
            val gated = if (raw < config.threshold) 0f else ((raw - config.threshold) * config.sensitivity).coerceIn(0f, 1f)
            val coeff = if (gated > env) attackCoeff * smoothBlend + 0.05f else releaseCoeff * smoothBlend + 0.02f
            env += (gated - env) * coeff.coerceIn(0f, 1f)
        }

        val minO = config.minMouthOpen.coerceIn(0f, 1f)
        val maxO = config.maxMouthOpen.coerceIn(minO, 1f)
        return (minO + env * (maxO - minO)).coerceIn(minO, maxO)
    }

    /**
     * Snaps a timeline frame to the nearest beat marker if within [maxSnapFrames].
     */
    fun snapFrameToNearestBeat(
        frame: Int,
        fps: Int,
        beats: List<AudioBeatMarker>,
        maxSnapFrames: Int = 3,
    ): Int {
        if (beats.isEmpty()) return frame
        val safeFps = fps.coerceAtLeast(1)
        val nearestFrame = beats.minByOrNull { abs(TimelineMath.msToFrame(it.timeMs, safeFps) - frame) }
            ?.let { TimelineMath.msToFrame(it.timeMs, safeFps) } ?: return frame
        return if (abs(nearestFrame - frame) <= maxSnapFrames) nearestFrame else frame
    }

    data class GeneratedBeatKeyframes(
        val propertyKeyframes: List<PropertyKeyframe> = emptyList(),
        val cameraKeyframes: List<CameraKeyframe> = emptyList(),
        val boneKeyframes: List<BoneKeyframe> = emptyList(),
    )

    /**
     * Generates **editable** keyframes from beat markers & trigger rules across 2D/2.5D/3D channels.
     */
    fun generateBeatKeyframes(
        beats: List<AudioBeatMarker>,
        rules: List<BeatTriggerRule>,
        fps: Int,
        targetLayerId: String?,
        baseCameraZoom: Float = 1.0f,
    ): GeneratedBeatKeyframes {
        val safeFps = fps.coerceAtLeast(1)
        val propKeys = mutableListOf<PropertyKeyframe>()
        val camKeys = mutableListOf<CameraKeyframe>()
        val boneKeys = mutableListOf<BoneKeyframe>()

        for (rule in rules) {
            if (!rule.enabled) continue
            val halfDurFrames = ((rule.durationMs / 2000.0) * safeFps).roundToInt().coerceAtLeast(1)
            val s = rule.strength.coerceIn(0f, 1.5f)
            for (beat in beats) {
                val fCenter = TimelineMath.msToFrame(beat.timeMs, safeFps)
                val fStart = (fCenter - 1).coerceAtLeast(0)
                val fEnd = fCenter + halfDurFrames
                val amt = s * beat.strength.coerceIn(0.2f, 1.2f)

                when (rule.target) {
                    BeatTriggerTarget.HEAD_BOB -> {
                        if (targetLayerId != null) {
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.POS_Y, frame = fStart, value = 0f, interpolation = InterpolationMode.EASE_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.POS_Y, frame = fCenter, value = 16f * amt, interpolation = InterpolationMode.EASE_IN_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.POS_Y, frame = fEnd, value = 0f, interpolation = InterpolationMode.LINEAR)
                        }
                        boneKeys += BoneKeyframe(bone = HumanoidBone.HEAD, frame = fStart, transform = BoneTransform(), interpolation = InterpolationMode.EASE_OUT)
                        boneKeys += BoneKeyframe(bone = HumanoidBone.HEAD, frame = fCenter, transform = BoneTransform(rotXDeg = 10f * amt), interpolation = InterpolationMode.EASE_IN_OUT)
                        boneKeys += BoneKeyframe(bone = HumanoidBone.HEAD, frame = fEnd, transform = BoneTransform(), interpolation = InterpolationMode.LINEAR)
                    }
                    BeatTriggerTarget.BODY_BOUNCE -> {
                        if (targetLayerId != null) {
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.SCALE_Y, frame = fStart, value = 1f, interpolation = InterpolationMode.EASE_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.SCALE_Y, frame = fCenter, value = 1f - 0.06f * amt, interpolation = InterpolationMode.EASE_IN_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.SCALE_Y, frame = fEnd, value = 1f, interpolation = InterpolationMode.LINEAR)
                        }
                        boneKeys += BoneKeyframe(bone = HumanoidBone.SPINE, frame = fStart, transform = BoneTransform(), interpolation = InterpolationMode.EASE_OUT)
                        boneKeys += BoneKeyframe(bone = HumanoidBone.SPINE, frame = fCenter, transform = BoneTransform(rotXDeg = 6f * amt), interpolation = InterpolationMode.EASE_IN_OUT)
                        boneKeys += BoneKeyframe(bone = HumanoidBone.SPINE, frame = fEnd, transform = BoneTransform(), interpolation = InterpolationMode.LINEAR)
                    }
                    BeatTriggerTarget.CAMERA_ZOOM -> {
                        camKeys += CameraKeyframe(property = CameraAnimatableProperty.ZOOM, frame = fStart, value = baseCameraZoom, interpolation = InterpolationMode.EASE_OUT)
                        camKeys += CameraKeyframe(property = CameraAnimatableProperty.ZOOM, frame = fCenter, value = (baseCameraZoom + 0.08f * amt).coerceIn(0.4f, 4f), interpolation = InterpolationMode.EASE_IN_OUT)
                        camKeys += CameraKeyframe(property = CameraAnimatableProperty.ZOOM, frame = fEnd, value = baseCameraZoom, interpolation = InterpolationMode.LINEAR)
                    }
                    BeatTriggerTarget.CAMERA_SHAKE -> {
                        camKeys += CameraKeyframe(property = CameraAnimatableProperty.POS_X, frame = fStart, value = 0f, interpolation = InterpolationMode.LINEAR)
                        camKeys += CameraKeyframe(property = CameraAnimatableProperty.POS_X, frame = fCenter, value = 18f * amt, interpolation = InterpolationMode.LINEAR)
                        camKeys += CameraKeyframe(property = CameraAnimatableProperty.POS_X, frame = fEnd, value = 0f, interpolation = InterpolationMode.LINEAR)
                    }
                    BeatTriggerTarget.CHARACTER_SHIFT -> {
                        if (targetLayerId != null) {
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.POS_X, frame = fStart, value = 0f, interpolation = InterpolationMode.EASE_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.POS_X, frame = fCenter, value = 22f * amt * (if (fCenter % 2 == 0) 1f else -1f), interpolation = InterpolationMode.EASE_IN_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.POS_X, frame = fEnd, value = 0f, interpolation = InterpolationMode.LINEAR)
                        }
                    }
                    BeatTriggerTarget.EXPRESSION_CHANGE, BeatTriggerTarget.SCENE_PULSE -> {
                        if (targetLayerId != null) {
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.OPACITY, frame = fStart, value = 1f, interpolation = InterpolationMode.EASE_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.OPACITY, frame = fCenter, value = (1f - 0.12f * amt).coerceIn(0.4f, 1f), interpolation = InterpolationMode.EASE_IN_OUT)
                            propKeys += PropertyKeyframe(layerId = targetLayerId, property = AnimatableProperty.OPACITY, frame = fEnd, value = 1f, interpolation = InterpolationMode.LINEAR)
                        }
                    }
                }
            }
        }
        return GeneratedBeatKeyframes(propKeys, camKeys, boneKeys)
    }

    private fun readFully(stream: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = stream.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipFully(stream: InputStream, count: Long): Long {
        var remaining = count
        val scratch = ByteArray(1024)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }
        return count - remaining
    }
}

/**
 * Disk cache for [WaveformData] JSON so reopening projects displays waveforms instantaneously.
 */
object WaveformCacheStore {
    private val moshi: Moshi by lazy {
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }
    private val adapter by lazy { moshi.adapter(WaveformData::class.java) }

    fun save(cacheFile: File, waveform: WaveformData): Result<String> = runCatching {
        cacheFile.parentFile?.mkdirs()
        cacheFile.writeText(adapter.toJson(waveform), Charsets.UTF_8)
        cacheFile.absolutePath
    }

    fun load(path: String?): WaveformData? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return runCatching { adapter.fromJson(file.readText(Charsets.UTF_8)) }.getOrNull()
    }
}
