package studio.dxr.animation.animation

/**
 * Audio & Music Video models and contracts.
 * Phase 5 implements real playback, decoding, waveform generation, onset/beat detection, and lip-sync
 * in package studio.dxr.animation.audio and studio.dxr.animation.facial.
 */
enum class SupportedAudioFormat(
    val extension: String,
    val mimeType: String,
    val displayName: String,
) {
    WAV("wav", "audio/wav", "WAV"),
    MP3("mp3", "audio/mpeg", "MP3"),
    FLAC("flac", "audio/flac", "FLAC"),
    AAC("aac", "audio/aac", "AAC"),
    M4A("m4a", "audio/mp4", "M4A"),
    OGG("ogg", "audio/ogg", "OGG");

    companion object {
        fun fromMimeOrName(mimeType: String?, fileName: String): SupportedAudioFormat {
            val lower = fileName.lowercase()
            val mime = mimeType?.lowercase().orEmpty()
            return when {
                lower.endsWith(".wav") || mime.contains("wav") -> WAV
                lower.endsWith(".flac") || mime.contains("flac") -> FLAC
                lower.endsWith(".mp3") || mime == "audio/mpeg" || mime.contains("mp3") -> MP3
                lower.endsWith(".m4a") || mime == "audio/mp4" || mime.contains("m4a") -> M4A
                lower.endsWith(".aac") || mime.contains("aac") -> AAC
                lower.endsWith(".ogg") || lower.endsWith(".opus") || mime.contains("ogg") || mime.contains("opus") -> OGG
                else -> MP3
            }
        }
    }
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
