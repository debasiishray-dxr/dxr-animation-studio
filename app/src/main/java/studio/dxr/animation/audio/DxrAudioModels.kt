package studio.dxr.animation.audio

import com.squareup.moshi.JsonClass
import studio.dxr.animation.animation.SupportedAudioFormat
import studio.dxr.animation.facial.UnifiedExpression
import java.util.UUID

enum class AudioTrackRole(val label: String) {
    MUSIC("Music"),
    VOCAL("Vocal"),
    VOICEOVER("Voice"),
    SFX("SFX"),
}

enum class LipSyncMode(val label: String, val subtitle: String) {
    MANUAL("Manual", "Hand-crafted viseme keyframes"),
    AMPLITUDE("Amplitude", "RMS mouth opening (not phoneme recognition)"),
    PHONEME("Phoneme", "Phoneme-to-viseme import & editable map"),
}

enum class BeatTriggerTarget(val label: String) {
    HEAD_BOB("Head Bob"),
    BODY_BOUNCE("Body Bounce"),
    CAMERA_ZOOM("Camera Zoom"),
    CAMERA_SHAKE("Camera Shake"),
    EXPRESSION_CHANGE("Expression"),
    CHARACTER_SHIFT("Char Shift"),
    SCENE_PULSE("Scene Pulse"),
}

@JsonClass(generateAdapter = true)
data class AudioTrackConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val role: AudioTrackRole = AudioTrackRole.MUSIC,
    val volume: Float = 1.0f,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val colorHex: Long = 0xFF00E5FF,
)

@JsonClass(generateAdapter = true)
data class AudioClip(
    val id: String = UUID.randomUUID().toString(),
    val assetId: String,
    val displayName: String,
    val localFilePath: String,
    val format: SupportedAudioFormat = SupportedAudioFormat.WAV,
    val role: AudioTrackRole = AudioTrackRole.MUSIC,
    val trackId: String,
    val startMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L, // 0 means full durationMs
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 44100,
    val channels: Int = 2,
    val volume: Float = 1.0f,
    val muted: Boolean = false,
    val loopClip: Boolean = false,
    val waveformCachePath: String? = null,
) {
    val effectiveTrimEndMs: Long
        get() = if (trimEndMs > trimStartMs) trimEndMs.coerceAtMost(durationMs.coerceAtLeast(trimStartMs)) else durationMs

    val effectiveDurationMs: Long
        get() = (effectiveTrimEndMs - trimStartMs).coerceAtLeast(0L)

    val endMs: Long
        get() = startMs + effectiveDurationMs

    fun containsTimelineMs(timelineMs: Long): Boolean =
        timelineMs in startMs until endMs || (loopClip && timelineMs >= startMs && effectiveDurationMs > 0L)

    fun mapTimelineMsToSourceMs(timelineMs: Long): Long {
        val dur = effectiveDurationMs
        if (dur <= 0L) return trimStartMs
        val offset = (timelineMs - startMs).coerceAtLeast(0L)
        return if (loopClip) {
            trimStartMs + (offset % dur)
        } else {
            (trimStartMs + offset).coerceIn(trimStartMs, effectiveTrimEndMs)
        }
    }
}

@JsonClass(generateAdapter = true)
data class SilenceRange(
    val startMs: Long,
    val endMs: Long,
)

@JsonClass(generateAdapter = true)
data class AudioBeatMarker(
    val id: String = UUID.randomUUID().toString(),
    val timeMs: Long,
    val strength: Float = 1.0f,
    val label: String = "Beat",
    val isManual: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class WaveformData(
    val assetId: String,
    val sampleRateHz: Int = 44100,
    val channels: Int = 1,
    val durationMs: Long = 0L,
    val bucketDurationMs: Float = 20f,
    val peaks: List<Float> = emptyList(),
    val rms: List<Float> = emptyList(),
    val maxPeak: Float = 0f,
) {
    fun sampleRmsAtMs(timeMs: Long): Float {
        if (rms.isEmpty() || bucketDurationMs <= 0f) return 0f
        val idx = (timeMs.coerceAtLeast(0L) / bucketDurationMs).toInt().coerceIn(0, rms.lastIndex)
        return rms[idx]
    }

    fun samplePeakAtMs(timeMs: Long): Float {
        if (peaks.isEmpty() || bucketDurationMs <= 0f) return 0f
        val idx = (timeMs.coerceAtLeast(0L) / bucketDurationMs).toInt().coerceIn(0, peaks.lastIndex)
        return peaks[idx]
    }
}

@JsonClass(generateAdapter = true)
data class AudioAnalysisResult(
    val assetId: String,
    val analyzedAtEpochMs: Long = 0L,
    val sensitivity: Float = 0.55f,
    val peakTimesMs: List<Long> = emptyList(),
    val onsetTimesMs: List<Long> = emptyList(),
    val silenceRanges: List<SilenceRange> = emptyList(),
    val estimatedBpm: Float? = null,
    val detectedBeats: List<AudioBeatMarker> = emptyList(),
    val rmsMax: Float = 0f,
    val rmsMean: Float = 0f,
)

@JsonClass(generateAdapter = true)
data class AmplitudeLipSyncConfig(
    val sensitivity: Float = 1.35f,
    val minMouthOpen: Float = 0.0f,
    val maxMouthOpen: Float = 1.0f,
    val smoothing: Float = 0.35f,
    val threshold: Float = 0.06f,
    val attackMs: Float = 40f,
    val releaseMs: Float = 110f,
    val preferVocalTrack: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class BeatTriggerRule(
    val id: String = UUID.randomUUID().toString(),
    val target: BeatTriggerTarget,
    val enabled: Boolean = true,
    val strength: Float = 0.6f,
    val durationMs: Long = 160L,
    val targetExpression: UnifiedExpression? = null,
)

@JsonClass(generateAdapter = true)
data class DxrAudioScene(
    val tracks: List<AudioTrackConfig> = defaultTracks(),
    val clips: List<AudioClip> = emptyList(),
    val selectedClipId: String? = null,
    val analysisByAssetId: Map<String, AudioAnalysisResult> = emptyMap(),
    val beatMarkers: List<AudioBeatMarker> = emptyList(),
    val beatTriggerRules: List<BeatTriggerRule> = defaultTriggerRules(),
    val masterVolume: Float = 1.0f,
    val masterMuted: Boolean = false,
    val syncEnabled: Boolean = true,
    val snapToBeats: Boolean = false,
    val timelineWaveformZoom: Float = 1.0f,
    val analysisSensitivity: Float = 0.55f,
    val singingModeEnabled: Boolean = false,
    val singingIntensity: Float = 0.75f,
    val beatDanceStrength: Float = 0.5f,
    val selectedSegmentStartMs: Long? = null,
    val selectedSegmentEndMs: Long? = null,
) {
    val selectedClip: AudioClip?
        get() = clips.firstOrNull { it.id == selectedClipId } ?: clips.firstOrNull()

    fun effectiveClipVolume(clip: AudioClip): Float {
        if (masterMuted || clip.muted) return 0f
        val hasSolo = tracks.any { it.solo }
        val track = tracks.firstOrNull { it.id == clip.trackId }
        if (track?.muted == true) return 0f
        if (hasSolo && track?.solo != true) return 0f
        val tv = track?.volume ?: 1f
        return (masterVolume * tv * clip.volume).coerceIn(0f, 1.5f)
    }

    fun activeVocalClipAt(timeMs: Long): AudioClip? =
        clips.firstOrNull { it.role == AudioTrackRole.VOCAL && it.containsTimelineMs(timeMs) }
            ?: clips.firstOrNull { it.role == AudioTrackRole.VOICEOVER && it.containsTimelineMs(timeMs) }

    fun activePrimaryClipAt(timeMs: Long): AudioClip? =
        activeVocalClipAt(timeMs)
            ?: clips.firstOrNull { it.role == AudioTrackRole.MUSIC && it.containsTimelineMs(timeMs) }
            ?: clips.firstOrNull { it.containsTimelineMs(timeMs) }

    companion object {
        const val MUSIC_TRACK_ID = "audio_track_music"
        const val VOCAL_TRACK_ID = "audio_track_vocal"
        const val SFX_TRACK_ID = "audio_track_sfx"

        fun defaultTracks(): List<AudioTrackConfig> = listOf(
            AudioTrackConfig(id = MUSIC_TRACK_ID, name = "Music Track", role = AudioTrackRole.MUSIC, colorHex = 0xFF00E5FF),
            AudioTrackConfig(id = VOCAL_TRACK_ID, name = "Vocal Track", role = AudioTrackRole.VOCAL, colorHex = 0xFFE0119D),
            AudioTrackConfig(id = SFX_TRACK_ID, name = "SFX / Voice", role = AudioTrackRole.SFX, colorHex = 0xFFFFB020),
        )

        fun defaultTriggerRules(): List<BeatTriggerRule> = listOf(
            BeatTriggerRule(id = "bt_head", target = BeatTriggerTarget.HEAD_BOB, enabled = true, strength = 0.65f, durationMs = 180L),
            BeatTriggerRule(id = "bt_body", target = BeatTriggerTarget.BODY_BOUNCE, enabled = true, strength = 0.45f, durationMs = 200L),
            BeatTriggerRule(id = "bt_zoom", target = BeatTriggerTarget.CAMERA_ZOOM, enabled = false, strength = 0.35f, durationMs = 180L),
            BeatTriggerRule(id = "bt_shake", target = BeatTriggerTarget.CAMERA_SHAKE, enabled = false, strength = 0.3f, durationMs = 120L),
        )
    }
}
