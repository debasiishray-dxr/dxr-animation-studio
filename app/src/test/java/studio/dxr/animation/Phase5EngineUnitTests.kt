package studio.dxr.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.dxr.animation.animation.SupportedAudioFormat
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.audio.AmplitudeLipSyncConfig
import studio.dxr.animation.audio.AudioBeatMarker
import studio.dxr.animation.audio.AudioClip
import studio.dxr.animation.audio.AudioClockController
import studio.dxr.animation.audio.AudioTrackRole
import studio.dxr.animation.audio.AudioWaveformAnalyzer
import studio.dxr.animation.audio.BeatTriggerRule
import studio.dxr.animation.audio.BeatTriggerTarget
import studio.dxr.animation.audio.DxrAudioScene
import studio.dxr.animation.audio.LipSyncMode
import studio.dxr.animation.core.ProjectSerializer
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.facial.AutoBlinkConfig
import studio.dxr.animation.facial.DxrFacialEvaluator
import studio.dxr.animation.facial.DxrFacialTimeline
import studio.dxr.animation.facial.DxrViseme
import studio.dxr.animation.facial.ExpressionKeyframe
import studio.dxr.animation.facial.FacialCapabilities
import studio.dxr.animation.facial.PhonemeToVisemeMapper
import studio.dxr.animation.facial.UnifiedExpression
import studio.dxr.animation.facial.VisemeKeyframe
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class Phase5EngineUnitTests {

    private fun buildWavBytes(sampleRate: Int, channels: Int, samplesMono: FloatArray): ByteArray {
        val totalSamples = samplesMono.size * channels
        val dataSize = totalSamples * 2
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * channels * 2)
        bb.putShort((channels * 2).toShort())
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize)
        for (s in samplesMono) {
            val pcm = (s.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            for (c in 0 until channels) bb.putShort(pcm)
        }
        return bb.array()
    }

    @Test
    fun wavHeaderAndStreamingWaveform_parsesValidWavAndRejectsCorruptData() {
        val sr = 16_000
        val samples = FloatArray(sr) { i -> (sin(2.0 * PI * 440.0 * i / sr) * 0.5).toFloat() }
        val tmp = File.createTempFile("dxr_test_", ".wav")
        try {
            tmp.writeBytes(buildWavBytes(sr, 2, samples))
            val hdr = AudioWaveformAnalyzer.parseWavHeader(tmp)
            assertNotNull(hdr)
            assertEquals(16_000, hdr!!.sampleRateHz)
            assertEquals(2, hdr.channels)
            assertEquals(1000L, hdr.durationMs)

            val wf = AudioWaveformAnalyzer.analyzeWavFile("asset_wav", tmp, bucketDurationMs = 20f).getOrThrow()
            assertEquals(50, wf.peaks.size)
            assertTrue("Expected peak near 0.5, got ${wf.maxPeak}", wf.maxPeak in 0.45f..0.55f)
            assertTrue("Expected RMS near 0.35, got ${wf.rms[10]}", wf.rms[10] in 0.30f..0.40f)

            val bad = File.createTempFile("dxr_bad_", ".wav")
            try {
                bad.writeText("not a wav file")
                assertTrue(AudioWaveformAnalyzer.parseWavHeader(bad) == null)
            } finally {
                bad.delete()
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun onsetBeatDetection_detects120BpmImpulsesAndIgnoresSteadyTone() {
        val sr = 8_000
        val durationSec = 4
        val samples = FloatArray(sr * durationSec)
        // Drum-like decaying impulses every 500ms (120 BPM)
        for (beatIdx in 0 until 8) {
            val startSample = (beatIdx * 0.5 * sr).toInt()
            for (k in 0 until (0.14 * sr).toInt()) {
                val idx = startSample + k
                if (idx in samples.indices) {
                    val env = exp(-k / (0.03 * sr)).toFloat()
                    samples[idx] = env * sin(2.0 * PI * 110.0 * k / sr).toFloat() * 0.9f
                }
            }
        }
        val wf = AudioWaveformAnalyzer.analyzeMonoSamples("rhythm", samples, sr, bucketDurationMs = 20f)
        val result = AudioWaveformAnalyzer.analyzeWaveform(wf, sensitivity = 0.6f)
        assertTrue("Expected >= 6 detected onsets, got ${result.onsetTimesMs.size}", result.onsetTimesMs.size >= 6)
        assertNotNull("Expected BPM estimate near 120", result.estimatedBpm)
        assertTrue("BPM ${result.estimatedBpm} should be close to 120", result.estimatedBpm!! in 112f..128f)
        assertTrue("Expected silence ranges between impulses", result.silenceRanges.isNotEmpty())

        // Steady continuous sine wave should NOT generate beat markers
        val flat = FloatArray(sr * 2) { i -> sin(2.0 * PI * 220.0 * i / sr).toFloat() * 0.4f }
        val flatWf = AudioWaveformAnalyzer.analyzeMonoSamples("flat", flat, sr, bucketDurationMs = 20f)
        val flatRes = AudioWaveformAnalyzer.analyzeWaveform(flatWf, sensitivity = 0.55f)
        assertEquals("Steady tone should produce 0 false beats", 0, flatRes.detectedBeats.size)
    }

    @Test
    fun audioClockController_usesAuthoritativeAudioSupportsLoopSeekPauseAndAllFrameRates() {
        var fakeNano = 0L
        val clock = AudioClockController { fakeNano }
        clock.start(fromTimelineMs = 0L, startMs = 0L, endMs = 2_000L, loop = true)

        // Monotonic fallback when no live hardware audio timestamp
        fakeNano = 500_000_000L
        val (t1, end1) = clock.sampleTimelineMs(authoritativeAudioMs = null)
        assertEquals(500L, t1)
        assertEquals(false, end1)

        // Authoritative audio clock overrides monotonic drift
        val (tAuth, _) = clock.sampleTimelineMs(authoritativeAudioMs = 640L)
        assertEquals(640L, tAuth)

        // Loop wrap
        fakeNano = 2_250_000_000L
        val (tLoop, _) = clock.sampleTimelineMs()
        assertEquals(250L, tLoop)

        // Pause & Resume hold timestamp
        clock.pause(750L)
        fakeNano = 5_000_000_000L
        assertEquals(750L, clock.sampleTimelineMs().first)

        // Non-loop reaches end cleanly
        clock.start(fromTimelineMs = 1_000L, startMs = 0L, endMs = 2_000L, loop = false)
        val (tEnd, reached) = clock.sampleTimelineMs(authoritativeAudioMs = 2_100L)
        assertEquals(2_000L, tEnd)
        assertTrue(reached)

        // Supported frame rates: 12, 24, 25, 30, 60 FPS
        assertEquals(12, clock.timelineMsToFrame(1000L, 12, 0, 100))
        assertEquals(24, clock.timelineMsToFrame(1000L, 24, 0, 100))
        assertEquals(25, clock.timelineMsToFrame(1000L, 25, 0, 100))
        assertEquals(30, clock.timelineMsToFrame(1000L, 30, 0, 100))
        assertEquals(60, clock.timelineMsToFrame(1000L, 60, 0, 100))
    }

    @Test
    fun audioFormatAndClipTrimMapping_handlesAllSupportedFormats() {
        assertEquals(SupportedAudioFormat.WAV, SupportedAudioFormat.fromMimeOrName("audio/wav", "take.wav"))
        assertEquals(SupportedAudioFormat.MP3, SupportedAudioFormat.fromMimeOrName("audio/mpeg", "song.mp3"))
        assertEquals(SupportedAudioFormat.FLAC, SupportedAudioFormat.fromMimeOrName("audio/flac", "mix.flac"))
        assertEquals(SupportedAudioFormat.AAC, SupportedAudioFormat.fromMimeOrName("audio/aac", "vox.aac"))
        assertEquals(SupportedAudioFormat.M4A, SupportedAudioFormat.fromMimeOrName("audio/mp4", "stem.m4a"))
        assertEquals(SupportedAudioFormat.OGG, SupportedAudioFormat.fromMimeOrName("audio/ogg", "loop.ogg"))

        val clip = AudioClip(
            assetId = "a1",
            displayName = "vocal.wav",
            localFilePath = "/tmp/vocal.wav",
            role = AudioTrackRole.VOCAL,
            trackId = DxrAudioScene.VOCAL_TRACK_ID,
            startMs = 1_000L,
            trimStartMs = 500L,
            trimEndMs = 3_500L,
            durationMs = 5_000L,
        )
        assertEquals(3_000L, clip.effectiveDurationMs)
        assertEquals(4_000L, clip.endMs)
        assertEquals(1_000L, clip.mapTimelineMsToSourceMs(1_500L))
    }

    @Test
    fun visemeSystemAndPhonemeCsv_mapsAll11VisemesAndParsesSegments() {
        assertEquals(11, DxrViseme.entries.size)
        assertEquals(DxrViseme.A_I, PhonemeToVisemeMapper.mapPhoneme("AA1"))
        assertEquals(DxrViseme.M_B_P, PhonemeToVisemeMapper.mapPhoneme("M"))
        assertEquals(DxrViseme.F_V, PhonemeToVisemeMapper.mapPhoneme("V"))
        assertEquals(DxrViseme.TEETH_TONGUE, PhonemeToVisemeMapper.mapPhoneme("TH"))
        assertEquals(DxrViseme.W_Q, PhonemeToVisemeMapper.mapPhoneme("W"))

        val csv = """
            startMs,endMs,phoneme
            0,200,M
            200,450,AA
            450,700,OH
        """.trimIndent()
        val segs = PhonemeToVisemeMapper.parseCsvSegments(csv).getOrThrow()
        assertEquals(3, segs.size)
        val keys = PhonemeToVisemeMapper.convertSegmentsToVisemeKeyframes(segs, fps = 24)
        assertEquals(DxrViseme.M_B_P, keys[0].viseme)
        assertEquals(DxrViseme.A_I, keys[1].viseme)
        assertEquals(DxrViseme.O, keys[2].viseme)

        assertTrue(PhonemeToVisemeMapper.parseCsvSegments("invalid header only").isFailure)
    }

    @Test
    fun amplitudeLipSync_gatesThresholdAndSmoothlyClampsMouthOpen() {
        val sr = 8_000
        val samples = FloatArray(sr) { i -> if (i < sr / 2) 0.01f else 0.85f }
        val wf = AudioWaveformAnalyzer.analyzeMonoSamples("amp", samples, sr, bucketDurationMs = 20f)
        val cfg = AmplitudeLipSyncConfig(threshold = 0.08f, sensitivity = 1.6f, minMouthOpen = 0.05f, maxMouthOpen = 0.92f)
        val quiet = AudioWaveformAnalyzer.computeAmplitudeMouthOpenAtMs(wf, 200L, cfg)
        val loud = AudioWaveformAnalyzer.computeAmplitudeMouthOpenAtMs(wf, 850L, cfg)
        assertEquals(0.05f, quiet, 0.02f)
        assertTrue("Loud audio should open mouth > 0.7, got $loud", loud > 0.7f)
        assertTrue("Loud mouth open must not exceed maxMouthOpen", loud <= 0.92f)
    }

    @Test
    fun expressionInterpolationAndDeterministicAutoBlink_produceStableResults() {
        assertEquals(10, UnifiedExpression.entries.size)
        val ft = DxrFacialTimeline(
            lipSyncMode = LipSyncMode.MANUAL,
            visemeKeyframes = listOf(
                VisemeKeyframe(frame = 0, viseme = DxrViseme.REST, transitionFrames = 2),
                VisemeKeyframe(frame = 10, viseme = DxrViseme.A_I, transitionFrames = 4),
            ),
            expressionKeyframes = listOf(
                ExpressionKeyframe(frame = 0, expression = UnifiedExpression.NEUTRAL, intensity = 0.0f),
                ExpressionKeyframe(frame = 20, expression = UnifiedExpression.HAPPY, intensity = 1.0f, transitionFrames = 10),
            ),
            autoBlink = AutoBlinkConfig(enabled = true, intervalMs = 2000L, blinkDurationMs = 160L, seed = 77, deterministic = true),
        )
        val f0 = DxrFacialEvaluator.evaluateAtFrame(ft, DxrAudioScene(), emptyMap(), frame = 0, fps = 24)
        val fMid = DxrFacialEvaluator.evaluateAtFrame(ft, DxrAudioScene(), emptyMap(), frame = 15, fps = 24)
        assertEquals(DxrViseme.REST, f0.activeViseme)
        assertTrue("Mid-transition expression intensity should blend > 0", fMid.expressionIntensity > 0.1f)

        val b1 = DxrFacialEvaluator.computeDeterministicBlink(1234L, ft.autoBlink)
        val b2 = DxrFacialEvaluator.computeDeterministicBlink(1234L, ft.autoBlink)
        assertEquals("Deterministic blink must match exactly for same seed + time", b1, b2, 0.0001f)
    }

    @Test
    fun beatKeyframesAndSnapAndCapabilities_workAcross2D25DAnd3D() {
        val beats = listOf(
            AudioBeatMarker(timeMs = 500L, strength = 1.0f, label = "B1"),
            AudioBeatMarker(timeMs = 1000L, strength = 0.8f, label = "B2"),
        )
        val rules = listOf(
            BeatTriggerRule(target = BeatTriggerTarget.HEAD_BOB, enabled = true, strength = 0.8f),
            BeatTriggerRule(target = BeatTriggerTarget.CAMERA_ZOOM, enabled = true, strength = 0.5f),
        )
        val gen = AudioWaveformAnalyzer.generateBeatKeyframes(beats, rules, fps = 24, targetLayerId = "layer_head")
        assertEquals(6, gen.propertyKeyframes.size)
        assertEquals(6, gen.cameraKeyframes.size)
        assertEquals(6, gen.boneKeyframes.size)

        // Snap frame 11 -> beat at 500ms (F12 @ 24fps)
        assertEquals(12, AudioWaveformAnalyzer.snapFrameToNearestBeat(11, 24, beats, maxSnapFrames = 3))
        assertEquals(2, AudioWaveformAnalyzer.snapFrameToNearestBeat(2, 24, beats, maxSnapFrames = 3))

        val caps2D = FacialCapabilities.detectFor2DOr25D(
            listOf(SceneLayer(id = "m", name = "Mouth", puppetPart = PuppetPartType.MOUTH)),
            is25D = false,
        )
        assertTrue(caps2D.hasMouthControl)
        assertTrue(!caps2D.hasEyesControl)

        val caps3DMorph = FacialCapabilities.detectFor3D(
            Dxr3DSceneObject(name = "Singer", localFilePath = "/tmp/s.glb", morphTargetNames = listOf("smile", "jawOpen", "tongueOut")),
        )
        assertTrue(caps3DMorph.isImportedMorphDriven)
        assertTrue(caps3DMorph.hasTeethTongueSupport)
    }

    @Test
    fun phase4JsonCompatibility_upgradesCleanlyWithDefaultAudioAndFacialFields() {
        val legacyV4 = """
            {
              "id": "p4-legacy",
              "name": "Phase 4 Project",
              "projectVersion": 4,
              "workspaceMode": "MODE_3D",
              "frameRate": 24,
              "durationMs": 10000,
              "scene": {
                "schemaVersion": 4,
                "layers": [],
                "keyframes": []
              }
            }
        """.trimIndent()
        val parsed = ProjectSerializer.fromJson(legacyV4).getOrThrow()
        assertEquals("Phase 4 Project", parsed.name)
        assertEquals(3, parsed.effectiveScene.audioScene.tracks.size)
        assertTrue(parsed.effectiveScene.audioScene.clips.isEmpty())
        assertEquals(LipSyncMode.MANUAL, parsed.effectiveScene.facialTimeline.lipSyncMode)
        assertEquals(UnifiedExpression.NEUTRAL, parsed.effectiveScene.facialTimeline.activeExpression)
    }
}
