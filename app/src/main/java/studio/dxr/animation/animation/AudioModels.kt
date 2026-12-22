package studio.dxr.animation.animation

/**
 * Audio & Music Video architecture foundation.
 * No audio decoding, beat detection, lip-sync, or video rendering is executed in Phase 1.
 */
enum class SupportedAudioFormat(
    val extension: String,
    val mimeType: String,
) {
    WAV("wav", "audio/wav"),
    FLAC("flac", "audio/flac"),
    MP3("mp3", "audio/mpeg"),
}

data class BeatMarker(
    val frame: Int,
    val strength: Float = 1.0f,
    val label: String = "Beat",
)

data class LyricCue(
    val startFrame: Int,
    val endFrame: Int,
    val text: String,
)

data class AudioTrackMetadata(
    val assetId: String,
    val displayName: String,
    val format: SupportedAudioFormat,
    val durationMs: Long,
    val sampleRateHz: Int = 44100,
    val beatMarkers: List<BeatMarker> = emptyList(),
    val lyrics: List<LyricCue> = emptyList(),
)

interface AudioSynchronizer {
    fun attachTrack(metadata: AudioTrackMetadata)
    fun detachTrack(assetId: String)
    fun seekToFrame(frame: Int, fps: Int)
}

interface LipSyncEngine {
    suspend fun generateVisemeTrack(audio: AudioTrackMetadata, fps: Int): Result<TimelineTrack>
}

interface VideoExportEngine {
    val supportedCodecs: List<String>
    suspend fun exportProjectVideo(projectId: String, outputUri: String): Result<Unit>
}
