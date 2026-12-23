package studio.dxr.animation.video

import studio.dxr.animation.animation.SceneData
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

data class EvaluatedTextFrame(
    val cue: DxrLyricCue,
    val visibleText: String,
    val alpha: Float,
    val offsetXFraction: Float,
    val offsetYFraction: Float,
    val scale: Float,
    val letterSpacing: Float,
)

data class EvaluatedTransitionFrame(
    val spec: DxrTransitionSpec,
    val progress: Float, // [0..1]
    val fadeBlackAlpha: Float = 0f,
    val fadeWhiteAlpha: Float = 0f,
    val slideOffsetX: Float = 0f, // normalized [-1..1]
    val slideOffsetY: Float = 0f,
    val zoomScale: Float = 1f,
    val wipeProgress: Float = 0f,
    val crossfadeAlpha: Float = 1f,
)

data class EvaluatedEffectParams(
    val brightness: Float = 0f,       // [-1..1]
    val contrast: Float = 1f,         // [0.2..2.5]
    val saturation: Float = 1f,       // [0..2.5]
    val hueDeg: Float = 0f,           // [-180..180]
    val exposure: Float = 0f,         // [-1..1]
    val blurAmount: Float = 0f,       // [0..1]
    val sharpenAmount: Float = 0f,    // [0..1]
    val vignetteAmount: Float = 0f,   // [0..1]
    val grayscaleAmount: Float = 0f,  // [0..1]
    val sepiaAmount: Float = 0f,      // [0..1]
    val tintAmount: Float = 0f,       // [0..1]
    val tintColorHex: Long = 0xFFFF1E3C,
    val opacity: Float = 1f,          // [0..1]
    val glowAmount: Float = 0f,       // [0..1]
    // DXR Manga & Music-Video procedural effects
    val bwInkAmount: Float = 0f,
    val redMonochromeAmount: Float = 0f,
    val speedLinesAmount: Float = 0f,
    val impactFrameAmount: Float = 0f,
    val comicPanelAmount: Float = 0f,
    val motionBlurAmount: Float = 0f,
    val cameraShakeAmount: Float = 0f,
    val zoomPunchAmount: Float = 0f,
    val flashFrameAmount: Float = 0f,
    val depthOverlayAmount: Float = 0f,
    val shakeOffsetX: Float = 0f,     // normalized [-0.04..0.04]
    val shakeOffsetY: Float = 0f,
) {
    val hasColorMatrixWork: Boolean
        get() = brightness != 0f || contrast != 1f || saturation != 1f || hueDeg != 0f ||
            exposure != 0f || grayscaleAmount > 0.005f || sepiaAmount > 0.005f ||
            bwInkAmount > 0.005f || redMonochromeAmount > 0.005f

    val hasAnyEffect: Boolean
        get() = hasColorMatrixWork || blurAmount > 0.005f || sharpenAmount > 0.005f ||
            vignetteAmount > 0.005f || tintAmount > 0.005f || opacity < 0.995f ||
            glowAmount > 0.005f || speedLinesAmount > 0.005f || impactFrameAmount > 0.005f ||
            comicPanelAmount > 0.005f || motionBlurAmount > 0.005f || cameraShakeAmount > 0.005f ||
            zoomPunchAmount > 0.005f || flashFrameAmount > 0.005f || depthOverlayAmount > 0.005f
}

data class EvaluatedCompositionFrame(
    val timestampMs: Long,
    val timestampUs: Long,
    val frameIndex: Int,
    val activeClips: List<DxrCompositionClip>,
    val activeLyrics: List<EvaluatedTextFrame>,
    val activeTransition: EvaluatedTransitionFrame?,
    val effects: EvaluatedEffectParams,
    val hasVisible3DTrack: Boolean,
    val hasVisible25DTrack: Boolean,
    val hasVisible2DTrack: Boolean,
    val sceneOpacity: Float,
    val isEmptyTimeline: Boolean,
)

object CompositionTimelineOps {

    fun addClip(comp: DxrComposition, trackId: String, clip: DxrCompositionClip): DxrComposition {
        val nextTracks = comp.tracks.map { track ->
            if (track.id == trackId && !track.isLocked) {
                track.copy(clips = (track.clips + clip.copy(trackId = trackId)).sortedBy { it.startMs })
            } else track
        }
        return comp.copy(tracks = nextTracks, durationMs = maxOf(comp.durationMs, clip.endMs))
    }

    fun removeClip(comp: DxrComposition, clipId: String): DxrComposition =
        comp.copy(
            tracks = comp.tracks.map { track ->
                if (track.isLocked) track else track.copy(clips = track.clips.filterNot { it.id == clipId })
            },
        )

    fun moveClip(comp: DxrComposition, clipId: String, newStartMs: Long): DxrComposition =
        comp.copy(
            tracks = comp.tracks.map { track ->
                if (track.isLocked) track else track.copy(
                    clips = track.clips.map { clip ->
                        if (clip.id == clipId) clip.copy(startMs = newStartMs.coerceAtLeast(0L)) else clip
                    }.sortedBy { it.startMs },
                )
            },
        )

    fun trimClip(
        comp: DxrComposition,
        clipId: String,
        trimStartMs: Long,
        trimEndMs: Long,
    ): DxrComposition =
        comp.copy(
            tracks = comp.tracks.map { track ->
                if (track.isLocked) track else track.copy(
                    clips = track.clips.map { clip ->
                        if (clip.id == clipId) {
                            val maxDur = clip.durationMs.coerceAtLeast(100L)
                            val s = trimStartMs.coerceIn(0L, maxDur - 50L)
                            val e = if (trimEndMs <= 0L) 0L else trimEndMs.coerceIn(s + 50L, maxDur)
                            clip.copy(trimStartMs = s, trimEndMs = e)
                        } else clip
                    },
                )
            },
        )

    fun splitClip(comp: DxrComposition, clipId: String, splitAtTimelineMs: Long): DxrComposition =
        comp.copy(
            tracks = comp.tracks.map { track ->
                if (track.isLocked) track else {
                    val out = mutableListOf<DxrCompositionClip>()
                    for (clip in track.clips) {
                        if (clip.id != clipId || splitAtTimelineMs <= clip.startMs + 50L || splitAtTimelineMs >= clip.endMs - 50L) {
                            out.add(clip)
                        } else {
                            val splitSource = clip.localSourceMs(splitAtTimelineMs)
                            val origEndSource = if (clip.trimEndMs > clip.trimStartMs) clip.trimEndMs else clip.durationMs
                            val first = clip.copy(trimEndMs = splitSource)
                            val second = clip.copy(
                                id = UUID.randomUUID().toString(),
                                name = "${clip.name} (2)",
                                startMs = splitAtTimelineMs,
                                trimStartMs = splitSource,
                                trimEndMs = origEndSource,
                            )
                            out.add(first)
                            out.add(second)
                        }
                    }
                    track.copy(clips = out.sortedBy { it.startMs })
                }
            },
        )

    fun duplicateClip(comp: DxrComposition, clipId: String): DxrComposition =
        comp.copy(
            tracks = comp.tracks.map { track ->
                if (track.isLocked) track else {
                    val target = track.clips.firstOrNull { it.id == clipId }
                    if (target == null) track else {
                        val copy = target.copy(
                            id = UUID.randomUUID().toString(),
                            name = "${target.name} Copy",
                            startMs = target.endMs,
                        )
                        track.copy(clips = (track.clips + copy).sortedBy { it.startMs })
                    }
                }
            },
        )

    fun updateClipSpeed(comp: DxrComposition, clipId: String, speed: Float): DxrComposition =
        comp.copy(
            tracks = comp.tracks.map { track ->
                if (track.isLocked) track else track.copy(
                    clips = track.clips.map { clip ->
                        if (clip.id == clipId) clip.copy(speed = speed.coerceIn(0.25f, 4.0f)) else clip
                    },
                )
            },
        )

    fun reorderTrack(comp: DxrComposition, trackId: String, delta: Int): DxrComposition {
        val sorted = comp.tracks.sortedBy { it.orderIndex }.toMutableList()
        val idx = sorted.indexOfFirst { it.id == trackId }
        if (idx < 0) return comp
        val target = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (idx == target) return comp
        val item = sorted.removeAt(idx)
        sorted.add(target, item)
        return comp.copy(tracks = sorted.mapIndexed { i, t -> t.copy(orderIndex = i) })
    }

    fun updateTrack(
        comp: DxrComposition,
        trackId: String,
        transform: (DxrCompositionTrack) -> DxrCompositionTrack,
    ): DxrComposition = comp.copy(
        tracks = comp.tracks.map { if (it.id == trackId) transform(it) else it },
    )

    fun computeEffectiveDurationMs(comp: DxrComposition, fallbackMs: Long): Long {
        val maxClipEnd = comp.tracks.flatMap { it.clips }.maxOfOrNull { it.endMs } ?: 0L
        val maxLyricEnd = comp.lyrics.maxOfOrNull { it.endMs } ?: 0L
        return maxOf(comp.durationMs, maxClipEnd, maxLyricEnd, fallbackMs).coerceAtLeast(1_000L)
    }

    /**
     * Keeps the composition timeline synchronized with legacy Phase 1–5 SceneData without duplicating
     * keyframes or discarding user-authored composition edits.
     */
    fun syncDefaultsFromScene(scene: SceneData, durationMs: Long): DxrComposition {
        val base = scene.composition.let {
            if (it.tracks.isEmpty()) it.copy(tracks = DxrComposition.defaultTracks()) else it
        }
        val tracks = base.tracks.toMutableList()
        val safeDur = durationMs.coerceAtLeast(1_000L)

        // Ensure a 2D clip exists if there are 2D layers and the 2D track has no clips
        if (scene.layers.isNotEmpty()) {
            val idx = tracks.indexOfFirst { it.type == CompositionTrackType.SCENE_2D }
            if (idx >= 0 && tracks[idx].clips.isEmpty()) {
                val clip = DxrCompositionClip(
                    id = "auto_clip_2d",
                    trackId = tracks[idx].id,
                    name = "2D Character Scene",
                    startMs = 0L,
                    durationMs = safeDur,
                    workspaceModeHint = "2D",
                )
                tracks[idx] = tracks[idx].copy(clips = listOf(clip))
            }
        }
        // Ensure a 3D clip exists if there are 3D objects and the 3D track has no clips
        if (scene.scene3D.objects.isNotEmpty()) {
            val idx = tracks.indexOfFirst { it.type == CompositionTrackType.SCENE_3D }
            if (idx >= 0 && tracks[idx].clips.isEmpty()) {
                val clip = DxrCompositionClip(
                    id = "auto_clip_3d",
                    trackId = tracks[idx].id,
                    name = "3D Stage",
                    startMs = 0L,
                    durationMs = safeDur,
                    workspaceModeHint = "3D",
                )
                tracks[idx] = tracks[idx].copy(clips = listOf(clip))
            }
        }
        return base.copy(
            durationMs = maxOf(base.durationMs, safeDur),
            tracks = tracks,
        )
    }
}

object TextAnimationEvaluator {

    fun evaluateCue(cue: DxrLyricCue, timeMs: Long): EvaluatedTextFrame? {
        if (!cue.isVisibleAt(timeMs) || cue.text.isBlank()) return null
        val elapsed = (timeMs - cue.startMs).coerceAtLeast(0L)
        val remaining = (cue.endMs - timeMs).coerceAtLeast(0L)
        val dur = cue.durationMs
        val animMs = cue.animDurationMs.coerceIn(80L, dur / 2L).coerceAtLeast(1L)
        val inT = (elapsed.toFloat() / animMs.toFloat()).coerceIn(0f, 1f)
        val outT = (remaining.toFloat() / animMs.toFloat()).coerceIn(0f, 1f)
        val env = minOf(inT, outT)
        val easeOut = 1f - (1f - inT) * (1f - inT)

        var text = cue.text
        var alpha = cue.opacity.coerceIn(0f, 1f)
        var offX = 0f
        var offY = 0f
        var scale = cue.scale
        var letterSpacing = cue.style.letterSpacing

        when (cue.animation) {
            TextAnimationType.NONE -> Unit
            TextAnimationType.FADE_IN_OUT -> alpha *= env
            TextAnimationType.SLIDE_IN -> {
                alpha *= minOf(1f, inT * 1.4f) * outT
                offX = (1f - easeOut) * -0.18f
            }
            TextAnimationType.SCALE_IN -> {
                alpha *= env
                scale *= (0.4f + 0.6f * easeOut)
            }
            TextAnimationType.TYPEWRITER, TextAnimationType.CHAR_REVEAL -> {
                val revealFrac = (elapsed.toFloat() / (dur * 0.65f).coerceAtLeast(100f)).coerceIn(0f, 1f)
                val count = (cue.text.length * revealFrac).roundToInt().coerceIn(1, cue.text.length)
                text = cue.text.take(count)
                alpha *= outT
            }
            TextAnimationType.WORD_REVEAL -> {
                val words = cue.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (words.isNotEmpty()) {
                    val revealFrac = (elapsed.toFloat() / (dur * 0.72f).coerceAtLeast(100f)).coerceIn(0f, 1f)
                    val count = (words.size * revealFrac).roundToInt().coerceIn(1, words.size)
                    text = words.take(count).joinToString(" ")
                }
                alpha *= outT
            }
            TextAnimationType.BOUNCE -> {
                val bounce = abs(sin(inT * PI.toFloat() * 2.2f)) * (1f - inT) * 0.08f
                offY = -bounce
                alpha *= minOf(1f, env * 1.4f)
            }
            TextAnimationType.POP -> {
                val overshoot = if (inT < 0.7f) 0.5f + (inT / 0.7f) * 0.68f else 1.18f - ((inT - 0.7f) / 0.3f) * 0.18f
                scale *= overshoot
                alpha *= outT
            }
            TextAnimationType.TRACKING_EXPAND -> {
                letterSpacing += (1f - easeOut) * 0.32f
                alpha *= env
            }
            TextAnimationType.KINETIC_LYRIC -> {
                val pulse = sin((elapsed / 260.0)).toFloat() * 0.03f
                offY = (1f - easeOut) * 0.06f + pulse * 0.4f
                scale *= (0.92f + 0.08f * easeOut + abs(pulse))
                alpha *= env
            }
        }
        return EvaluatedTextFrame(
            cue = cue,
            visibleText = text,
            alpha = alpha.coerceIn(0f, 1f),
            offsetXFraction = offX,
            offsetYFraction = offY,
            scale = scale.coerceIn(0.1f, 6f),
            letterSpacing = letterSpacing,
        )
    }
}

object TransitionEvaluator {

    fun evaluateAtMs(transitions: List<DxrTransitionSpec>, timeMs: Long): EvaluatedTransitionFrame? {
        val active = transitions.firstOrNull { it.isActiveAt(timeMs) } ?: return null
        val p = active.progressAtMs(timeMs)
        val bell = sin(p * PI.toFloat()).coerceIn(0f, 1f)
        return when (active.type) {
            DxrTransitionType.CUT -> EvaluatedTransitionFrame(active, p)
            DxrTransitionType.CROSSFADE, DxrTransitionType.DISSOLVE ->
                EvaluatedTransitionFrame(active, p, crossfadeAlpha = 1f - 0.45f * bell)
            DxrTransitionType.FADE_TO_BLACK ->
                EvaluatedTransitionFrame(active, p, fadeBlackAlpha = bell)
            DxrTransitionType.FADE_TO_WHITE ->
                EvaluatedTransitionFrame(active, p, fadeWhiteAlpha = bell)
            DxrTransitionType.SLIDE_LEFT ->
                EvaluatedTransitionFrame(active, p, slideOffsetX = -0.35f * (1f - p))
            DxrTransitionType.SLIDE_RIGHT ->
                EvaluatedTransitionFrame(active, p, slideOffsetX = 0.35f * (1f - p))
            DxrTransitionType.SLIDE_UP ->
                EvaluatedTransitionFrame(active, p, slideOffsetY = -0.35f * (1f - p))
            DxrTransitionType.SLIDE_DOWN ->
                EvaluatedTransitionFrame(active, p, slideOffsetY = 0.35f * (1f - p))
            DxrTransitionType.ZOOM_IN ->
                EvaluatedTransitionFrame(active, p, zoomScale = 1f + 0.32f * bell)
            DxrTransitionType.ZOOM_OUT ->
                EvaluatedTransitionFrame(active, p, zoomScale = (1f - 0.25f * bell).coerceAtLeast(0.5f))
            DxrTransitionType.WIPE ->
                EvaluatedTransitionFrame(active, p, wipeProgress = p)
        }
    }
}

object EffectsEvaluator {

    fun evaluateStack(effects: List<DxrEffectSpec>, timeMs: Long): EvaluatedEffectParams {
        if (effects.isEmpty()) return EvaluatedEffectParams()
        var brightness = 0f
        var contrast = 1f
        var saturation = 1f
        var hueDeg = 0f
        var exposure = 0f
        var blur = 0f
        var sharpen = 0f
        var vignette = 0f
        var grayscale = 0f
        var sepia = 0f
        var tint = 0f
        var tintColor = 0xFFFF1E3C
        var opacity = 1f
        var glow = 0f
        var bwInk = 0f
        var redMono = 0f
        var speedLines = 0f
        var impactFrame = 0f
        var comicPanel = 0f
        var motionBlur = 0f
        var camShake = 0f
        var zoomPunch = 0f
        var flashFrame = 0f
        var depthOverlay = 0f

        for (fx in effects.sortedBy { it.orderIndex }) {
            val v = fx.evaluateIntensityAtMs(timeMs)
            if (v <= 0.001f) continue
            when (fx.type) {
                DxrEffectType.BRIGHTNESS -> brightness += (v - 0.5f) * 1.2f
                DxrEffectType.CONTRAST -> contrast *= (0.5f + v * 1.2f)
                DxrEffectType.SATURATION -> saturation *= (v * 2.0f)
                DxrEffectType.HUE -> hueDeg += (v - 0.5f) * 360f
                DxrEffectType.EXPOSURE -> exposure += (v - 0.5f) * 1.6f
                DxrEffectType.BLUR -> blur = maxOf(blur, v)
                DxrEffectType.SHARPEN -> sharpen = maxOf(sharpen, v)
                DxrEffectType.VIGNETTE -> vignette = maxOf(vignette, v)
                DxrEffectType.GRAYSCALE -> grayscale = maxOf(grayscale, v)
                DxrEffectType.SEPIA -> sepia = maxOf(sepia, v)
                DxrEffectType.COLOR_TINT -> {
                    tint = maxOf(tint, v)
                    tintColor = fx.colorHex
                }
                DxrEffectType.OPACITY -> opacity *= (1f - v).coerceIn(0f, 1f)
                DxrEffectType.GLOW -> glow = maxOf(glow, v)
                DxrEffectType.BW_INK -> bwInk = maxOf(bwInk, v)
                DxrEffectType.RED_MONOCHROME -> redMono = maxOf(redMono, v)
                DxrEffectType.SPEED_LINES -> speedLines = maxOf(speedLines, v)
                DxrEffectType.IMPACT_FRAME -> impactFrame = maxOf(impactFrame, v)
                DxrEffectType.COMIC_PANEL -> comicPanel = maxOf(comicPanel, v)
                DxrEffectType.MOTION_BLUR -> motionBlur = maxOf(motionBlur, v)
                DxrEffectType.CAMERA_SHAKE -> camShake = maxOf(camShake, v)
                DxrEffectType.ZOOM_PUNCH -> zoomPunch = maxOf(zoomPunch, v)
                DxrEffectType.FLASH_FRAME -> flashFrame = maxOf(flashFrame, v)
                DxrEffectType.DEPTH_OVERLAY -> depthOverlay = maxOf(depthOverlay, v)
            }
        }
        val tSec = timeMs / 1000.0
        val shakeX = if (camShake > 0.005f) (sin(tSec * 47.0) * 0.025 * camShake).toFloat() else 0f
        val shakeY = if (camShake > 0.005f) (sin(tSec * 61.0 + 1.3) * 0.020 * camShake).toFloat() else 0f
        return EvaluatedEffectParams(
            brightness = brightness.coerceIn(-1f, 1f),
            contrast = contrast.coerceIn(0.2f, 2.5f),
            saturation = saturation.coerceIn(0f, 2.5f),
            hueDeg = hueDeg.coerceIn(-180f, 180f),
            exposure = exposure.coerceIn(-1f, 1f),
            blurAmount = blur,
            sharpenAmount = sharpen,
            vignetteAmount = vignette,
            grayscaleAmount = grayscale,
            sepiaAmount = sepia,
            tintAmount = tint,
            tintColorHex = tintColor,
            opacity = opacity.coerceIn(0f, 1f),
            glowAmount = glow,
            bwInkAmount = bwInk,
            redMonochromeAmount = redMono,
            speedLinesAmount = speedLines,
            impactFrameAmount = impactFrame,
            comicPanelAmount = comicPanel,
            motionBlurAmount = motionBlur,
            cameraShakeAmount = camShake,
            zoomPunchAmount = zoomPunch,
            flashFrameAmount = flashFrame,
            depthOverlayAmount = depthOverlay,
            shakeOffsetX = shakeX,
            shakeOffsetY = shakeY,
        )
    }
}

object DxrCompositionEvaluator {

    fun evaluateAtMs(
        composition: DxrComposition,
        timeMs: Long,
        frameIndex: Int,
        fps: Int,
    ): EvaluatedCompositionFrame {
        val visibleTracks = composition.tracks
            .filter { it.isVisible }
            .sortedBy { it.orderIndex }

        val activeClips = visibleTracks.flatMap { track ->
            track.clips.filter { !it.muted && it.containsMs(timeMs) }
        }
        val activeLyrics = composition.lyrics.mapNotNull { TextAnimationEvaluator.evaluateCue(it, timeMs) }
        val clipTransitions = activeClips.flatMap { listOfNotNull(it.transitionIn, it.transitionOut) }
        val transition = TransitionEvaluator.evaluateAtMs(composition.transitions + clipTransitions, timeMs)

        val clipEffects = activeClips.flatMap { it.effects }
        val effects = EffectsEvaluator.evaluateStack(composition.globalEffects + clipEffects, timeMs)

        val has2DTrack = visibleTracks.any { it.type == CompositionTrackType.SCENE_2D && it.clips.any { c -> c.containsMs(timeMs) } }
        val has25DTrack = visibleTracks.any { it.type == CompositionTrackType.SCENE_2_5D && it.clips.any { c -> c.containsMs(timeMs) } }
        val has3DTrack = visibleTracks.any { it.type == CompositionTrackType.SCENE_3D && it.clips.any { c -> c.containsMs(timeMs) } }
        val safeFps = fps.coerceIn(1, 120)
        val tsUs = (frameIndex.coerceAtLeast(0).toLong() * 1_000_000L) / safeFps.toLong()
        val empty = composition.tracks.all { it.clips.isEmpty() } && composition.lyrics.isEmpty()

        return EvaluatedCompositionFrame(
            timestampMs = timeMs,
            timestampUs = tsUs,
            frameIndex = frameIndex,
            activeClips = activeClips,
            activeLyrics = activeLyrics,
            activeTransition = transition,
            effects = effects,
            hasVisible3DTrack = has3DTrack,
            hasVisible25DTrack = has25DTrack,
            hasVisible2DTrack = has2DTrack,
            sceneOpacity = (effects.opacity * (transition?.crossfadeAlpha ?: 1f)).coerceIn(0f, 1f),
            isEmptyTimeline = empty,
        )
    }
}
