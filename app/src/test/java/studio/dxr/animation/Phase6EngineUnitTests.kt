package studio.dxr.animation

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import studio.dxr.animation.animation.LayerType
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.core.ProjectSerializer
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.d3.Dxr3DScene
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.video.AudioMixClipSpec
import studio.dxr.animation.video.CompositionTimelineOps
import studio.dxr.animation.video.CompositionTrackType
import studio.dxr.animation.video.DxrAudioMixerMath
import studio.dxr.animation.video.DxrComposition
import studio.dxr.animation.video.DxrCompositionClip
import studio.dxr.animation.video.DxrCompositionEvaluator
import studio.dxr.animation.video.DxrEffectKeyframe
import studio.dxr.animation.video.DxrEffectSpec
import studio.dxr.animation.video.DxrEffectType
import studio.dxr.animation.video.DxrExportSettings
import studio.dxr.animation.video.DxrLyricCue
import studio.dxr.animation.video.DxrRenderSequence
import studio.dxr.animation.video.DxrTransitionSpec
import studio.dxr.animation.video.DxrTransitionType
import studio.dxr.animation.video.DxrUnifiedFrameRenderer
import studio.dxr.animation.video.DxrVideoProject
import studio.dxr.animation.video.EffectsEvaluator
import studio.dxr.animation.video.ExportQualityPreset
import studio.dxr.animation.video.ExportResolutionPreset
import studio.dxr.animation.video.FrameRenderOutcome
import studio.dxr.animation.video.TextAnimationEvaluator
import studio.dxr.animation.video.TextAnimationType
import studio.dxr.animation.video.TransitionEvaluator
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase6EngineUnitTests {

    @Test
    fun renderSequence_calculatesDeterministicFrameCountsAndDriftFreeTimestamps() {
        val seq30 = DxrRenderSequence(totalDurationMs = 10_000L, fps = 30)
        assertEquals(300, seq30.frameCount)
        assertEquals(0L, seq30.frameTimestampUs(0))
        assertEquals(33_333L, seq30.frameTimestampUs(1))
        assertEquals(1_000_000L, seq30.frameTimestampUs(30))
        assertEquals(9_966_666L, seq30.frameTimestampUs(299))

        // Partial final interval rounds up to include tail frame
        val seqPartial = DxrRenderSequence(totalDurationMs = 1_050L, fps = 24)
        assertEquals(26, seqPartial.frameCount)

        // Empty / zero duration safely returns 1 frame
        val seqEmpty = DxrRenderSequence(totalDurationMs = 0L, fps = 24)
        assertEquals(1, seqEmpty.frameCount)
        assertEquals(0L, seqEmpty.frameTimestampMs(0))
    }

    @Test
    fun compositionTimelineOps_addMoveTrimSplitDuplicateSpeedAndReorder() {
        var comp = DxrComposition(durationMs = 10_000L)
        val clip = DxrCompositionClip(
            id = "c1",
            trackId = DxrComposition.TRACK_2D_ID,
            name = "Hero Shot",
            startMs = 1_000L,
            durationMs = 4_000L,
        )
        comp = CompositionTimelineOps.addClip(comp, DxrComposition.TRACK_2D_ID, clip)
        assertEquals(1, comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.size)

        comp = CompositionTimelineOps.moveClip(comp, "c1", 2_000L)
        assertEquals(2_000L, comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.first().startMs)

        comp = CompositionTimelineOps.trimClip(comp, "c1", 500L, 3_500L)
        val trimmed = comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.first()
        assertEquals(3_000L, trimmed.effectiveDurationMs)

        comp = CompositionTimelineOps.splitClip(comp, "c1", 3_500L)
        val splitClips = comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips
        assertEquals(2, splitClips.size)
        assertEquals(1_500L, splitClips[0].effectiveDurationMs)
        assertEquals(3_500L, splitClips[1].startMs)

        comp = CompositionTimelineOps.updateClipSpeed(comp, "c1", 2.0f)
        assertEquals(750L, comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.first().effectiveDurationMs)

        comp = CompositionTimelineOps.duplicateClip(comp, "c1")
        assertEquals(3, comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.size)

        val beforeOrder = comp.tracks.sortedBy { it.orderIndex }.first().id
        comp = CompositionTimelineOps.reorderTrack(comp, beforeOrder, 1)
        assertEquals(beforeOrder, comp.tracks.sortedBy { it.orderIndex }[1].id)

        // Locked tracks ignore edits
        comp = CompositionTimelineOps.updateTrack(comp, DxrComposition.TRACK_2D_ID) { it.copy(isLocked = true) }
        val countLocked = comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.size
        comp = CompositionTimelineOps.removeClip(comp, "c1")
        assertEquals(countLocked, comp.tracks.first { it.id == DxrComposition.TRACK_2D_ID }.clips.size)
    }

    @Test
    fun textAnimationEvaluator_handlesTypewriterWordRevealAndVisibilityWindow() {
        val cue = DxrLyricCue(
            text = "Light up the stage",
            startMs = 1_000L,
            endMs = 5_000L,
            animation = TextAnimationType.WORD_REVEAL,
        )
        assertNull(TextAnimationEvaluator.evaluateCue(cue, 500L))
        assertNull(TextAnimationEvaluator.evaluateCue(cue, 5_500L))

        val mid = TextAnimationEvaluator.evaluateCue(cue, 2_200L)
        assertNotNull(mid)
        assertTrue(mid!!.visibleText.isNotEmpty() && mid.visibleText.length <= cue.text.length)

        val typeCue = cue.copy(animation = TextAnimationType.TYPEWRITER)
        val startType = TextAnimationEvaluator.evaluateCue(typeCue, 1_100L)
        assertNotNull(startType)
        assertTrue(startType!!.visibleText.length < typeCue.text.length)

        val endType = TextAnimationEvaluator.evaluateCue(typeCue, 4_600L)
        assertEquals(typeCue.text, endType!!.visibleText)
    }

    @Test
    fun transitionsAndEffects_interpolateKeyframesDeterministically() {
        val trFade = DxrTransitionSpec(type = DxrTransitionType.FADE_TO_BLACK, startMs = 1_000L, durationMs = 1_000L)
        assertNull(TransitionEvaluator.evaluateAtMs(listOf(trFade), 500L))
        val midFade = TransitionEvaluator.evaluateAtMs(listOf(trFade), 1_500L)
        assertNotNull(midFade)
        assertTrue(midFade!!.fadeBlackAlpha > 0.9f)

        val trWipe = DxrTransitionSpec(type = DxrTransitionType.WIPE, startMs = 0L, durationMs = 1_000L)
        val midWipe = TransitionEvaluator.evaluateAtMs(listOf(trWipe), 500L)
        assertEquals(0.5f, midWipe!!.wipeProgress, 0.02f)

        val fx = DxrEffectSpec(
            type = DxrEffectType.SPEED_LINES,
            intensity = 0.2f,
            keyframes = listOf(
                DxrEffectKeyframe(timeMs = 0L, value = 0.0f),
                DxrEffectKeyframe(timeMs = 1_000L, value = 1.0f),
            ),
        )
        val evaluated = EffectsEvaluator.evaluateStack(listOf(fx), 500L)
        assertEquals(0.5f, evaluated.speedLinesAmount, 0.02f)

        val mangaStack = EffectsEvaluator.evaluateStack(
            listOf(
                DxrEffectSpec(type = DxrEffectType.BW_INK, intensity = 0.8f),
                DxrEffectSpec(type = DxrEffectType.CAMERA_SHAKE, intensity = 0.7f),
            ),
            250L,
        )
        assertTrue(mangaStack.hasColorMatrixWork)
        assertTrue(abs(mangaStack.shakeOffsetX) > 0f || abs(mangaStack.shakeOffsetY) > 0f)
    }

    @Test
    fun audioMixerMath_computesFadeEnvelopesSoftClippingAndExactPts() {
        val spec = AudioMixClipSpec(
            id = "a1",
            startMs = 500L,
            trimStartMs = 0L,
            effectiveDurationMs = 2_000L,
            volume = 1.0f,
            fadeInMs = 500L,
            fadeOutMs = 500L,
        )
        assertEquals(0f, spec.gainAtTimelineMs(100L), 0.001f)
        assertEquals(0.5f, spec.gainAtTimelineMs(750L), 0.01f)
        assertEquals(1.0f, spec.gainAtTimelineMs(1_500L), 0.01f)
        assertEquals(0.5f, spec.gainAtTimelineMs(2_250L), 0.01f)
        assertEquals(0f, spec.gainAtTimelineMs(2_600L), 0.001f)

        val out = ShortArray(4)
        val hotA = ShortArray(4) { 28_000 }
        val hotB = ShortArray(4) { 28_000 }
        DxrAudioMixerMath.mixIntoPcm16(out, 2, 2, listOf(1.0f to hotA, 1.0f to hotB))
        assertEquals(32_767.toShort(), out[0]) // limited cleanly without integer wraparound

        assertEquals(1_000_000L, DxrAudioMixerMath.sampleOffsetToPtsUs(44_100L, 44_100))
        assertEquals(44_100L, DxrAudioMixerMath.totalPcmFramesForDuration(1_000L, 44_100))
    }

    @Test
    fun exportSettings_sanitizesFilenameAndScalesBitrateAppropriately() {
        val settings = DxrExportSettings(
            outputFileName = "DXR Music Video: #1!.mp4",
            resolution = ExportResolutionPreset.P1080,
            fps = 60,
            quality = ExportQualityPreset.HIGH,
        )
        assertEquals("DXR_Music_Video_1.mp4", settings.sanitizedMp4FileName())
        val draftBitrate = settings.copy(quality = ExportQualityPreset.DRAFT, fps = 30).resolvedVideoBitrateBps()
        val highBitrate = settings.resolvedVideoBitrateBps()
        assertTrue(highBitrate > draftBitrate)
        assertTrue(settings.estimateFileSizeBytes(10_000L) > 1_000_000L)
    }

    @Test
    fun unifiedFrameRenderer_renders2DAndRejectsStrict3DWithoutBlankSubstitution() {
        val renderer = DxrUnifiedFrameRenderer(offscreen3DProvider = null)
        val bmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
        try {
            val comp2d = DxrComposition(
                durationMs = 2_000L,
                lyrics = listOf(DxrLyricCue(text = "TEST", startMs = 0L, endMs = 2_000L)),
                globalEffects = listOf(DxrEffectSpec(type = DxrEffectType.VIGNETTE, intensity = 0.6f)),
            )
            val scene2d = SceneData(
                layers = listOf(
                    SceneLayer(id = "h", name = "Head", posX = 960f, posY = 540f, width = 200f, height = 200f, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.HEAD),
                ),
                composition = comp2d,
            )
            val proj2d = DxrVideoProject("p1", "Test", 1920, 1080, 24, comp2d, DxrExportSettings())
            val res2d = renderer.renderFrameInto(bmp, proj2d, scene2d, WorkspaceMode.MODE_2D, emptyMap(), emptyMap(), 10, 416L, strict3D = true)
            assertTrue(res2d is FrameRenderOutcome.Success)

            // Confirm strict3D honestly refuses to fake a 3D frame when Filament offscreen surface is unavailable
            val comp3d = comp2d.copy(
                tracks = comp2d.tracks.map { t ->
                    if (t.type == CompositionTrackType.SCENE_3D) {
                        t.copy(clips = listOf(DxrCompositionClip(trackId = t.id, name = "3D", startMs = 0L, durationMs = 2_000L)))
                    } else t
                },
            )
            val scene3d = scene2d.copy(
                composition = comp3d,
                scene3D = Dxr3DScene(objects = listOf(Dxr3DSceneObject(id = "o1", name = "Mannequin"))),
            )
            val proj3d = proj2d.copy(composition = comp3d)
            val res3d = renderer.renderFrameInto(bmp, proj3d, scene3d, WorkspaceMode.MODE_3D, emptyMap(), emptyMap(), 0, 0L, strict3D = true)
            assertTrue(res3d is FrameRenderOutcome.Error)
            assertTrue((res3d as FrameRenderOutcome.Error).is3DBackendFailure)
            assertFalse(res3d.message.isBlank())
        } finally {
            renderer.release()
            bmp.recycle()
        }
    }

    @Test
    fun phase5Json_loadsCleanlyIntoSchemaV6WithDefaults() {
        val v5Json = """{"schemaVersion":5,"depthEnabled":true,"layers":[],"keyframes":[]}"""
        val decoded = ProjectSerializer.sceneFromJson(v5Json)
        assertEquals(7, decoded.composition.tracks.size)
        assertTrue(decoded.composition.lyrics.isEmpty())
        assertTrue(decoded.composition.globalEffects.isEmpty())
        assertEquals(ExportResolutionPreset.P1080, decoded.exportSettings.resolution)
        assertEquals(30, decoded.exportSettings.fps)

        val evaluated = DxrCompositionEvaluator.evaluateAtMs(decoded.composition, 0L, 0, 30)
        assertTrue(evaluated.isEmptyTimeline)
    }
}
