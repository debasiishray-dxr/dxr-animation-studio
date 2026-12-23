package studio.dxr.animation.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import java.io.File

/**
 * Pure-Kotlin monotonic clock & timeline synchronization helper with injectable [nanoTimeProvider].
 * Allows deterministic unit tests for drift-free seeking, looping, pause/resume, and frame-rate
 * mapping (12/24/25/30/60 FPS) without needing physical audio hardware.
 */
class AudioClockController(
    private val nanoTimeProvider: () -> Long = { System.nanoTime() },
) {
    private var isPlaying = false
    private var baseTimelineMs = 0L
    private var startNano = 0L
    private var rangeStartMs = 0L
    private var rangeEndMs = 10_000L
    private var loopRange = true

    fun start(fromTimelineMs: Long, startMs: Long, endMs: Long, loop: Boolean) {
        rangeStartMs = startMs.coerceAtLeast(0L)
        rangeEndMs = endMs.coerceAtLeast(rangeStartMs + 1L)
        loopRange = loop
        baseTimelineMs = fromTimelineMs.coerceIn(rangeStartMs, rangeEndMs)
        startNano = nanoTimeProvider()
        isPlaying = true
    }

    fun pause(currentTimelineMs: Long) {
        baseTimelineMs = currentTimelineMs.coerceIn(rangeStartMs, rangeEndMs)
        isPlaying = false
    }

    fun stop(resetToMs: Long = rangeStartMs) {
        baseTimelineMs = resetToMs.coerceIn(rangeStartMs, rangeEndMs)
        isPlaying = false
    }

    fun seek(targetTimelineMs: Long) {
        baseTimelineMs = targetTimelineMs.coerceIn(rangeStartMs, rangeEndMs)
        if (isPlaying) {
            startNano = nanoTimeProvider()
        }
    }

    /**
     * Resolves the current authoritative timeline timestamp in milliseconds.
     * When [authoritativeAudioMs] is supplied (from live hardware `MediaPlayer`), it is preferred
     * directly so audio and animation stay locked with zero accumulated drift; otherwise falls back
     * to the monotonic nanosecond clock.
     */
    fun sampleTimelineMs(authoritativeAudioMs: Long? = null): Pair<Long, Boolean> {
        if (!isPlaying) return baseTimelineMs to false
        val span = (rangeEndMs - rangeStartMs).coerceAtLeast(1L)
        val rawMs = if (authoritativeAudioMs != null) {
            authoritativeAudioMs
        } else {
            val elapsedMs = ((nanoTimeProvider() - startNano).coerceAtLeast(0L)) / 1_000_000L
            baseTimelineMs + elapsedMs
        }
        return if (loopRange) {
            val offset = (rawMs - rangeStartMs).coerceAtLeast(0L)
            (rangeStartMs + (offset % span)) to false
        } else {
            if (rawMs >= rangeEndMs) {
                isPlaying = false
                baseTimelineMs = rangeEndMs
                rangeEndMs to true // reached end
            } else {
                rawMs.coerceAtLeast(rangeStartMs) to false
            }
        }
    }

    fun timelineMsToFrame(timelineMs: Long, fps: Int, minFrame: Int, maxFrame: Int): Int {
        val safeFps = fps.coerceAtLeast(1)
        val rawFrame = ((timelineMs.coerceAtLeast(0L) * safeFps) / 1000.0).toInt()
        return rawFrame.coerceIn(minFrame, maxFrame.coerceAtLeast(minFrame))
    }
}

/**
 * Real Android multi-clip audio playback engine built on [MediaPlayer] with [AudioFocusRequest]
 * handling, per-clip/track/master volume, mute/solo, trimming, positioning, looping, and clean
 * resource teardown.
 *
 * Uses native OS media decoders so WAV, MP3, FLAC, AAC/M4A, and OGG stream directly off disk
 * without decoding full files into memory.
 */
class DxrAudioEngine(
    private val context: Context,
    private val onAudioFocusLost: () -> Unit = {},
) {
    private data class PlayerSlot(
        val clipId: String,
        val localFilePath: String,
        val player: MediaPlayer,
        var isPrepared: Boolean = false,
        var isActive: Boolean = false,
        var lastError: String? = null,
    )

    private val audioManager = runCatching {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }.getOrNull()

    private val slots = linkedMapOf<String, PlayerSlot>()
    private var focusRequest: AudioFocusRequest? = null
    private var ducked = false
    private var lastScene: DxrAudioScene = DxrAudioScene()
    private var isEnginePlaying = false
    private var lastErrorMessage: String? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                ducked = false
                pauseAll()
                onAudioFocusLost()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducked = true
                applyVolumes(lastScene)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                ducked = false
                applyVolumes(lastScene)
            }
        }
    }

    val lastError: String? get() = lastErrorMessage

    fun syncScene(scene: DxrAudioScene) {
        lastScene = scene
        val validIds = scene.clips.map { it.id }.toSet()

        // Dispose players for removed clips
        val removedIds = slots.keys.filter { it !in validIds }
        removedIds.forEach { id ->
            slots.remove(id)?.let { disposeSlot(it) }
        }

        // Create/update players for active clips
        for (clip in scene.clips) {
            val existing = slots[clip.id]
            if (existing != null && existing.localFilePath != clip.localFilePath) {
                disposeSlot(existing)
                slots.remove(clip.id)
            }
            if (clip.id !in slots) {
                prepareSlot(clip)
            }
        }
        applyVolumes(scene)
    }

    private fun prepareSlot(clip: AudioClip) {
        val file = File(clip.localFilePath)
        if (!file.exists()) {
            lastErrorMessage = "Missing audio file: ${clip.displayName}"
            return
        }
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setDataSource(file.absolutePath)
                isLooping = clip.loopClip
                prepare()
            }
            slots[clip.id] = PlayerSlot(
                clipId = clip.id,
                localFilePath = clip.localFilePath,
                player = mp,
                isPrepared = true,
            )
        }.onFailure { err ->
            lastErrorMessage = "Cannot play ${clip.displayName}: ${err.message}"
            Log.w(TAG, lastErrorMessage.orEmpty(), err)
        }
    }

    fun play(scene: DxrAudioScene, timelineMs: Long) {
        lastScene = scene
        syncScene(scene)
        if (scene.clips.isEmpty()) return
        requestFocus()
        isEnginePlaying = true
        updatePlaybackForTimeline(scene, timelineMs, forceSeek = true)
    }

    fun pauseAll() {
        isEnginePlaying = false
        for (slot in slots.values) {
            if (slot.isPrepared && slot.isActive) {
                runCatching {
                    if (slot.player.isPlaying) slot.player.pause()
                }
                slot.isActive = false
            }
        }
        abandonFocus()
    }

    fun stopAll(scene: DxrAudioScene, resetTimelineMs: Long) {
        pauseAll()
        seek(scene, resetTimelineMs)
    }

    fun seek(scene: DxrAudioScene, timelineMs: Long) {
        lastScene = scene
        for (clip in scene.clips) {
            val slot = slots[clip.id] ?: continue
            if (!slot.isPrepared) continue
            if (clip.containsTimelineMs(timelineMs)) {
                val targetSourceMs = clip.mapTimelineMsToSourceMs(timelineMs).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                runCatching { slot.player.seekTo(targetSourceMs) }
            }
        }
    }

    /**
     * Reconciles active [MediaPlayer] instances against the current timeline position during playback
     * so clips start/stop cleanly at their `startMs..endMs` trims and remain drift-free.
     */
    fun updatePlaybackForTimeline(scene: DxrAudioScene, timelineMs: Long, forceSeek: Boolean = false) {
        lastScene = scene
        if (!isEnginePlaying) return
        applyVolumes(scene)

        for (clip in scene.clips) {
            val slot = slots[clip.id] ?: continue
            if (!slot.isPrepared) continue
            val shouldPlay = clip.containsTimelineMs(timelineMs)
            val sourceMs = clip.mapTimelineMsToSourceMs(timelineMs).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            runCatching {
                slot.player.isLooping = clip.loopClip
                if (shouldPlay) {
                    val currentPos = if (slot.isActive) slot.player.currentPosition else sourceMs
                    val drift = kotlin.math.abs(currentPos - sourceMs)
                    if (!slot.isActive) {
                        slot.player.seekTo(sourceMs)
                        slot.player.start()
                        slot.isActive = true
                    } else {
                        if (forceSeek || drift > DRIFT_RESYNC_THRESHOLD_MS) {
                            slot.player.seekTo(sourceMs)
                        }
                        if (!slot.player.isPlaying) {
                            slot.player.start()
                        }
                    }
                } else if (slot.isActive) {
                    if (slot.player.isPlaying) slot.player.pause()
                    slot.isActive = false
                }
            }.onFailure { err ->
                slot.lastError = err.message
                slot.isActive = false
            }
        }
    }

    /**
     * Returns the **authoritative hardware audio clock** mapped into timeline milliseconds while an
     * active clip is playing, or `null` when no audio clip is currently driving output.
     */
    fun readAuthoritativeTimelineMs(scene: DxrAudioScene): Long? {
        if (!isEnginePlaying || !scene.syncEnabled) return null
        val preferredOrder = listOf(AudioTrackRole.VOCAL, AudioTrackRole.VOICEOVER, AudioTrackRole.MUSIC, AudioTrackRole.SFX)
        for (role in preferredOrder) {
            for (clip in scene.clips) {
                if (clip.role != role) continue
                val slot = slots[clip.id] ?: continue
                if (slot.isPrepared && slot.isActive) {
                    val pos = runCatching {
                        if (slot.player.isPlaying) slot.player.currentPosition.toLong() else null
                    }.getOrNull() ?: continue
                    val offsetInClip = (pos - clip.trimStartMs).coerceAtLeast(0L)
                    return clip.startMs + offsetInClip
                }
            }
        }
        return null
    }

    fun applyVolumes(scene: DxrAudioScene) {
        val duckFactor = if (ducked) 0.25f else 1.0f
        for (clip in scene.clips) {
            val slot = slots[clip.id] ?: continue
            if (!slot.isPrepared) continue
            val vol = (scene.effectiveClipVolume(clip) * duckFactor).coerceIn(0f, 1f)
            runCatching { slot.player.setVolume(vol, vol) }
        }
    }

    private fun requestFocus() {
        val am = audioManager ?: return
        runCatching {
            val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                    .also { focusRequest = it }
            } else {
                null
            }
            if (req != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                am.requestAudioFocus(req)
            }
        }
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            }
        }
    }

    fun release() {
        isEnginePlaying = false
        abandonFocus()
        slots.values.forEach { disposeSlot(it) }
        slots.clear()
    }

    private fun disposeSlot(slot: PlayerSlot) {
        runCatching { if (slot.player.isPlaying) slot.player.stop() }
        runCatching { slot.player.reset() }
        runCatching { slot.player.release() }
    }

    companion object {
        private const val TAG = "DxrAudioEngine"
        private const val DRIFT_RESYNC_THRESHOLD_MS = 140
    }
}
