package studio.dxr.animation.facial

import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMath
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.audio.AudioWaveformAnalyzer
import studio.dxr.animation.audio.DxrAudioScene
import studio.dxr.animation.audio.LipSyncMode
import studio.dxr.animation.audio.WaveformData
import studio.dxr.animation.d3.FacialAnimationState3D
import studio.dxr.animation.d3.FacialControlChannel
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Deterministic evaluated facial snapshot at a single timeline frame, driving 2D tagged variants,
 * 2.5D facial layers, and 3D Filament morph targets + procedural head/body singing motion.
 */
data class EvaluatedFacialFrame(
    val activeViseme: DxrViseme = DxrViseme.REST,
    val visemeWeight: Float = 1f,
    val jawOpen: Float = 0f,
    val mouthWidth: Float = 0.55f,
    val lipRound: Float = 0f,
    val teethVisible: Boolean = false,
    val tongueVisible: Boolean = false,
    val activeExpression: UnifiedExpression = UnifiedExpression.NEUTRAL,
    val expressionIntensity: Float = 0f,
    val browRaise: Float = 0f,
    val browFurrow: Float = 0f,
    val smile: Float = 0f,
    val frown: Float = 0f,
    val tearEffect: Float = 0f,
    val blinkLeft: Float = 0f,
    val blinkRight: Float = 0f,
    val eyeLookX: Float = 0f,
    val eyeLookY: Float = 0f,
    val eyeFocusDepth: Float = 1f,
    val headPitchDeg: Float = 0f,
    val headYawDeg: Float = 0f,
    val headRollDeg: Float = 0f,
    val bodyBounceY: Float = 0f,
    val singingActive: Boolean = false,
    val drivingMode: LipSyncMode = LipSyncMode.MANUAL,
    val drivingSourceNote: String = "Manual viseme keyframes",
) {
    fun toMouthState2D(mapping: FacialMappingConfig): MouthState {
        if (drivingMode == LipSyncMode.AMPLITUDE) {
            return when {
                jawOpen >= 0.55f -> MouthState.SINGING
                jawOpen >= 0.16f -> MouthState.OPEN
                else -> MouthState.CLOSED
            }
        }
        val mappedName = mapping.visemeToMouth2D[activeViseme.name]
        return mappedName?.let { n -> runCatching { MouthState.valueOf(n) }.getOrNull() }
            ?: activeViseme.defaultMouthState2D()
    }

    fun toExpressionState2D(): FacialExpressionState = when {
        blinkLeft > 0.72f && blinkRight > 0.72f -> FacialExpressionState.BLINK
        else -> activeExpression.defaultExpressionState2D()
    }

    fun toFacialState3D(base: FacialAnimationState3D, useImportedMorphs: Boolean): FacialAnimationState3D {
        val next = base.weights.toMutableMap()
        next[FacialControlChannel.EYE_LOOK_X.name] = eyeLookX.coerceIn(-1f, 1f)
        next[FacialControlChannel.EYE_LOOK_Y.name] = eyeLookY.coerceIn(-1f, 1f)
        next[FacialControlChannel.BLINK_LEFT.name] = blinkLeft.coerceIn(0f, 1f)
        next[FacialControlChannel.BLINK_RIGHT.name] = blinkRight.coerceIn(0f, 1f)
        next[FacialControlChannel.BROW_RAISE.name] = browRaise.coerceIn(0f, 1f)
        next[FacialControlChannel.BROW_FURROW.name] = browFurrow.coerceIn(0f, 1f)
        next[FacialControlChannel.MOUTH_OPEN.name] = jawOpen.coerceIn(0f, 1f)
        next[FacialControlChannel.MOUTH_CLOSE.name] = (1f - jawOpen).coerceIn(0f, 1f)
        next[FacialControlChannel.SMILE.name] = smile.coerceIn(0f, 1f)
        next[FacialControlChannel.SAD.name] = frown.coerceIn(0f, 1f)
        next[FacialControlChannel.ANGRY.name] = if (activeExpression == UnifiedExpression.ANGRY) expressionIntensity else 0f
        next[FacialControlChannel.SURPRISED.name] = if (activeExpression == UnifiedExpression.SURPRISED || activeExpression == UnifiedExpression.EXCITED) expressionIntensity else 0f

        next[FacialControlChannel.SING_A.name] = if (activeViseme == DxrViseme.A_I) visemeWeight else 0f
        next[FacialControlChannel.SING_E.name] = if (activeViseme == DxrViseme.E || activeViseme == DxrViseme.TEETH_TONGUE) visemeWeight else 0f
        next[FacialControlChannel.SING_O.name] = if (activeViseme == DxrViseme.O) visemeWeight else 0f
        next[FacialControlChannel.SING_U.name] = if (activeViseme == DxrViseme.U || activeViseme == DxrViseme.W_Q) visemeWeight else 0f

        return base.copy(weights = next, useImportedMorphTargets = useImportedMorphs)
    }
}

object DxrFacialEvaluator {

    data class ExpressionParameters(
        val browRaise: Float = 0f,
        val browFurrow: Float = 0f,
        val smile: Float = 0f,
        val frown: Float = 0f,
        val eyeSquint: Float = 0f,
        val tearEffect: Float = 0f,
        val defaultJawBoost: Float = 0f,
    )

    fun parametersFor(expression: UnifiedExpression): ExpressionParameters = when (expression) {
        UnifiedExpression.NEUTRAL -> ExpressionParameters()
        UnifiedExpression.HAPPY -> ExpressionParameters(browRaise = 0.25f, smile = 0.9f)
        UnifiedExpression.SMILING -> ExpressionParameters(browRaise = 0.12f, smile = 0.72f)
        UnifiedExpression.EXCITED -> ExpressionParameters(browRaise = 0.75f, smile = 1.0f, defaultJawBoost = 0.22f)
        UnifiedExpression.SAD -> ExpressionParameters(browFurrow = 0.35f, frown = 0.85f)
        UnifiedExpression.CRYING -> ExpressionParameters(browFurrow = 0.65f, frown = 0.95f, eyeSquint = 0.45f, tearEffect = 1.0f, defaultJawBoost = 0.18f)
        UnifiedExpression.ANGRY -> ExpressionParameters(browFurrow = 0.95f, frown = 0.55f, eyeSquint = 0.35f)
        UnifiedExpression.CONFUSED -> ExpressionParameters(browRaise = 0.42f, browFurrow = 0.52f, frown = 0.25f)
        UnifiedExpression.SURPRISED -> ExpressionParameters(browRaise = 1.0f, defaultJawBoost = 0.52f)
        UnifiedExpression.SINGING -> ExpressionParameters(browRaise = 0.38f, smile = 0.32f, defaultJawBoost = 0.35f)
    }

    /**
     * Evaluates the full unified facial animation state at [frame] cleanly and deterministically.
     */
    fun evaluateAtFrame(
        facial: DxrFacialTimeline,
        audioScene: DxrAudioScene,
        waveformsByAssetId: Map<String, WaveformData>,
        frame: Int,
        fps: Int,
        useImportedMorphs: Boolean = false,
    ): EvaluatedFacialFrame {
        val safeFps = fps.coerceAtLeast(1)
        val timeMs = TimelineMath.frameToMs(frame, safeFps)

        // 1. Expression evaluation (with transition blending)
        val (expr, exprIntensity) = evaluateExpression(facial, frame)
        val exprParams = parametersFor(expr)

        // 2. Viseme / Mouth evaluation according to selected lip-sync mode
        var activeViseme = facial.activeViseme
        var visemeWeight = 1f
        var jawOpen = activeViseme.jawOpenTarget
        var mouthWidth = activeViseme.widthTarget
        var lipRound = activeViseme.lipRoundTarget
        var teeth = activeViseme.teethVisible
        var tongue = activeViseme.tongueVisible
        val note: String

        when (facial.lipSyncMode) {
            LipSyncMode.MANUAL -> {
                val res = evaluateVisemeKeyframes(facial.visemeKeyframes, facial.activeViseme, frame)
                activeViseme = res.viseme
                visemeWeight = res.weight
                jawOpen = res.jawOpen
                mouthWidth = res.mouthWidth
                lipRound = res.lipRound
                teeth = activeViseme.teethVisible
                tongue = activeViseme.tongueVisible
                note = if (facial.visemeKeyframes.isEmpty()) "Manual (static ${activeViseme.code})" else "Manual (${facial.visemeKeyframes.size} viseme keys)"
            }
            LipSyncMode.AMPLITUDE -> {
                val targetClip = if (facial.amplitudeConfig.preferVocalTrack) {
                    audioScene.activeVocalClipAt(timeMs) ?: audioScene.activePrimaryClipAt(timeMs)
                } else {
                    audioScene.activePrimaryClipAt(timeMs)
                }
                val wf = targetClip?.let { waveformsByAssetId[it.assetId] }
                val sourceTimeMs = targetClip?.mapTimelineMsToSourceMs(timeMs) ?: timeMs
                val ampOpen = AudioWaveformAnalyzer.computeAmplitudeMouthOpenAtMs(wf, sourceTimeMs, facial.amplitudeConfig)
                jawOpen = ampOpen
                activeViseme = when {
                    ampOpen >= 0.62f -> DxrViseme.A_I
                    ampOpen >= 0.38f -> DxrViseme.O
                    ampOpen >= 0.14f -> DxrViseme.E
                    else -> DxrViseme.REST
                }
                visemeWeight = ampOpen.coerceIn(0f, 1f)
                mouthWidth = 0.48f + ampOpen * 0.25f
                lipRound = 0.12f * ampOpen
                teeth = ampOpen >= 0.35f
                tongue = false
                note = if (wf != null) {
                    "Amplitude-driven RMS (NOT phoneme recognition)"
                } else {
                    "Amplitude-driven (import/select audio for live RMS)"
                }
            }
            LipSyncMode.PHONEME -> {
                val seg = facial.phonemeSegments.firstOrNull { timeMs in it.startMs..it.endMs }
                if (seg != null) {
                    activeViseme = seg.mappedViseme
                    visemeWeight = seg.confidence.coerceIn(0.2f, 1f)
                    jawOpen = activeViseme.jawOpenTarget * visemeWeight
                    mouthWidth = activeViseme.widthTarget
                    lipRound = activeViseme.lipRoundTarget
                    teeth = activeViseme.teethVisible
                    tongue = activeViseme.tongueVisible
                    note = "Phoneme map: \"${seg.phoneme}\" → ${activeViseme.code}"
                } else if (facial.visemeKeyframes.isNotEmpty()) {
                    val res = evaluateVisemeKeyframes(facial.visemeKeyframes, DxrViseme.REST, frame)
                    activeViseme = res.viseme
                    visemeWeight = res.weight
                    jawOpen = res.jawOpen
                    mouthWidth = res.mouthWidth
                    lipRound = res.lipRound
                    teeth = activeViseme.teethVisible
                    tongue = activeViseme.tongueVisible
                    note = "Phoneme map (from edited viseme keys)"
                } else {
                    activeViseme = DxrViseme.REST
                    jawOpen = 0f
                    note = "Phoneme map (import CSV/JSON timings or add segments)"
                }
            }
        }

        // Apply singing/expression jaw boost gently without overriding closed lips harshly
        val singingBoost = if (audioScene.singingModeEnabled) audioScene.singingIntensity.coerceIn(0f, 1f) else 0f
        if (expr == UnifiedExpression.SINGING || singingBoost > 0f) {
            jawOpen = (jawOpen + exprParams.defaultJawBoost * exprIntensity * 0.45f).coerceIn(0f, 1f)
        } else if (activeViseme == DxrViseme.REST && exprParams.defaultJawBoost > 0f) {
            jawOpen = (jawOpen + exprParams.defaultJawBoost * exprIntensity).coerceIn(0f, 1f)
        }

        // 3. Eye gaze & blinking (manual eye keyframes + deterministic idle auto-blink)
        val eye = evaluateEyes(facial, frame, timeMs)
        val autoBlinkVal = if (facial.autoBlink.enabled) computeDeterministicBlink(timeMs, facial.autoBlink) else 0f
        val blinkL = maxOf(eye.blinkLeft, autoBlinkVal, exprParams.eyeSquint * exprIntensity * 0.55f).coerceIn(0f, 1f)
        val blinkR = maxOf(eye.blinkRight, autoBlinkVal, exprParams.eyeSquint * exprIntensity * 0.55f).coerceIn(0f, 1f)

        // 4. Singing & beat-synchronized procedural head/body sway
        val beatPulse = evaluateBeatPulse(audioScene, timeMs)
        val sec = timeMs / 1000.0
        val headSway = facial.headMotionFollowIntensity.coerceIn(0f, 1f) * maxOf(singingBoost, 0.25f)
        val headPitch = (sin(sec * 2.1 * PI) * 3.5 * headSway + beatPulse * 7.5f * audioScene.beatDanceStrength).toFloat()
        val headYaw = (sin(sec * 0.9 * PI) * 5.0 * headSway).toFloat()
        val headRoll = (sin(sec * 1.4 * PI) * 3.2 * headSway).toFloat()
        val bodyBounce = beatPulse * 14f * facial.bodySingingMotionIntensity * maxOf(audioScene.beatDanceStrength, singingBoost)

        return EvaluatedFacialFrame(
            activeViseme = activeViseme,
            visemeWeight = visemeWeight,
            jawOpen = jawOpen.coerceIn(0f, 1f),
            mouthWidth = mouthWidth.coerceIn(0.2f, 1f),
            lipRound = lipRound.coerceIn(0f, 1f),
            teethVisible = teeth,
            tongueVisible = tongue,
            activeExpression = expr,
            expressionIntensity = exprIntensity.coerceIn(0f, 1f),
            browRaise = (exprParams.browRaise * exprIntensity).coerceIn(0f, 1f),
            browFurrow = (exprParams.browFurrow * exprIntensity).coerceIn(0f, 1f),
            smile = (exprParams.smile * exprIntensity).coerceIn(0f, 1f),
            frown = (exprParams.frown * exprIntensity).coerceIn(0f, 1f),
            tearEffect = (exprParams.tearEffect * exprIntensity).coerceIn(0f, 1f),
            blinkLeft = blinkL,
            blinkRight = blinkR,
            eyeLookX = eye.lookX.coerceIn(-1f, 1f),
            eyeLookY = eye.lookY.coerceIn(-1f, 1f),
            eyeFocusDepth = eye.focusDepth.coerceIn(0.2f, 5f),
            headPitchDeg = headPitch,
            headYawDeg = headYaw,
            headRollDeg = headRoll,
            bodyBounceY = bodyBounce,
            singingActive = audioScene.singingModeEnabled || expr == UnifiedExpression.SINGING,
            drivingMode = facial.lipSyncMode,
            drivingSourceNote = note,
        )
    }

    private data class VisemeBlendResult(
        val viseme: DxrViseme,
        val weight: Float,
        val jawOpen: Float,
        val mouthWidth: Float,
        val lipRound: Float,
    )

    private fun evaluateVisemeKeyframes(
        keys: List<VisemeKeyframe>,
        fallback: DxrViseme,
        frame: Int,
    ): VisemeBlendResult {
        if (keys.isEmpty()) {
            return VisemeBlendResult(fallback, 1f, fallback.jawOpenTarget, fallback.widthTarget, fallback.lipRoundTarget)
        }
        val sorted = keys.sortedBy { it.frame }
        if (frame <= sorted.first().frame) {
            val k = sorted.first()
            return VisemeBlendResult(k.viseme, k.weight, k.viseme.jawOpenTarget * k.weight, k.viseme.widthTarget, k.viseme.lipRoundTarget)
        }
        if (frame >= sorted.last().frame) {
            val k = sorted.last()
            return VisemeBlendResult(k.viseme, k.weight, k.viseme.jawOpenTarget * k.weight, k.viseme.widthTarget, k.viseme.lipRoundTarget)
        }

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame in a.frame..b.frame) {
                val transSpan = b.transitionFrames.coerceIn(1, (b.frame - a.frame).coerceAtLeast(1))
                val transStart = b.frame - transSpan
                val t = if (frame <= transStart) 0f else (frame - transStart).toFloat() / transSpan.toFloat()
                val eased = InterpolationMath.applyCurve(t, b.interpolation)
                val jaw = (a.viseme.jawOpenTarget * a.weight) * (1f - eased) + (b.viseme.jawOpenTarget * b.weight) * eased
                val width = a.viseme.widthTarget * (1f - eased) + b.viseme.widthTarget * eased
                val round = a.viseme.lipRoundTarget * (1f - eased) + b.viseme.lipRoundTarget * eased
                val dominant = if (eased >= 0.5f) b else a
                return VisemeBlendResult(dominant.viseme, dominant.weight, jaw, width, round)
            }
        }
        val last = sorted.last()
        return VisemeBlendResult(last.viseme, last.weight, last.viseme.jawOpenTarget * last.weight, last.viseme.widthTarget, last.viseme.lipRoundTarget)
    }

    private fun evaluateExpression(facial: DxrFacialTimeline, frame: Int): Pair<UnifiedExpression, Float> {
        val keys = facial.expressionKeyframes
        if (keys.isEmpty()) return facial.activeExpression to facial.activeExpressionIntensity.coerceIn(0f, 1f)
        val sorted = keys.sortedBy { it.frame }
        if (frame <= sorted.first().frame) return sorted.first().expression to sorted.first().intensity
        if (frame >= sorted.last().frame) return sorted.last().expression to sorted.last().intensity

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame in a.frame..b.frame) {
                val transSpan = b.transitionFrames.coerceIn(1, (b.frame - a.frame).coerceAtLeast(1))
                val transStart = b.frame - transSpan
                val t = if (frame <= transStart) 0f else (frame - transStart).toFloat() / transSpan.toFloat()
                val eased = InterpolationMath.applyCurve(t, b.interpolation)
                val expr = if (eased >= 0.5f) b.expression else a.expression
                val intensity = a.intensity * (1f - eased) + b.intensity * eased
                return expr to intensity
            }
        }
        return sorted.last().expression to sorted.last().intensity
    }

    private fun evaluateEyes(facial: DxrFacialTimeline, frame: Int, timeMs: Long): EyeKeyframe {
        val keys = facial.eyeKeyframes
        if (keys.isEmpty()) {
            return EyeKeyframe(frame = frame, lookX = facial.eyeLookX, lookY = facial.eyeLookY, focusDepth = facial.eyeFocusDepth)
        }
        val sorted = keys.sortedBy { it.frame }
        if (frame <= sorted.first().frame) return sorted.first()
        if (frame >= sorted.last().frame) return sorted.last()
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame in a.frame..b.frame) {
                val span = (b.frame - a.frame).coerceAtLeast(1)
                val rawT = (frame - a.frame).toFloat() / span.toFloat()
                val t = InterpolationMath.applyCurve(rawT, a.interpolation)
                return EyeKeyframe(
                    frame = frame,
                    lookX = a.lookX + (b.lookX - a.lookX) * t,
                    lookY = a.lookY + (b.lookY - a.lookY) * t,
                    blinkLeft = a.blinkLeft + (b.blinkLeft - a.blinkLeft) * t,
                    blinkRight = a.blinkRight + (b.blinkRight - a.blinkRight) * t,
                    focusDepth = a.focusDepth + (b.focusDepth - a.focusDepth) * t,
                )
            }
        }
        return sorted.last()
    }

    /**
     * Deterministic seeded idle blink generator supporting single and double blinks.
     * Identical seed + timestamp always produces the exact same eyelid closure for preview/export.
     */
    fun computeDeterministicBlink(timeMs: Long, config: AutoBlinkConfig): Float {
        if (!config.enabled || config.intervalMs < 400L) return 0f
        val interval = config.intervalMs.coerceAtLeast(400L)
        val dur = config.blinkDurationMs.coerceIn(60L, 600L)
        val cycleIdx = (timeMs.coerceAtLeast(0L) / interval).toInt()
        val rng = Random(config.seed.toLong() * 31L + cycleIdx * 7919L)
        val offsetMs = (rng.nextFloat() * (interval * 0.45f)).toLong()
        val doubleBlink = rng.nextFloat() < config.doubleBlinkChance.coerceIn(0f, 1f)
        val localMs = timeMs.coerceAtLeast(0L) % interval

        fun triPulse(start: Long): Float {
            val dt = localMs - start
            if (dt < 0 || dt > dur) return 0f
            val half = dur / 2f
            return if (dt <= half) dt / half else 1f - (dt - half) / half
        }

        val first = triPulse(offsetMs)
        val second = if (doubleBlink) triPulse(offsetMs + dur + 90L) else 0f
        return maxOf(first, second).coerceIn(0f, 1f)
    }

    private fun evaluateBeatPulse(audioScene: DxrAudioScene, timeMs: Long): Float {
        if (audioScene.beatMarkers.isEmpty()) return 0f
        var best = 0f
        for (beat in audioScene.beatMarkers) {
            val dt = timeMs - beat.timeMs
            if (dt in 0L..190L) {
                val p = (1f - dt / 190f) * beat.strength.coerceIn(0.2f, 1.2f)
                if (p > best) best = p
            }
        }
        return best.coerceIn(0f, 1f)
    }
}
