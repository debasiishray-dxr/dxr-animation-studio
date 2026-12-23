package studio.dxr.animation.facial

import com.squareup.moshi.JsonClass
import studio.dxr.animation.animation.FacialExpressionState
import studio.dxr.animation.animation.InterpolationMode
import studio.dxr.animation.animation.MouthState
import studio.dxr.animation.animation.PuppetPartType
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.audio.AmplitudeLipSyncConfig
import studio.dxr.animation.audio.LipSyncMode
import studio.dxr.animation.d3.Dxr3DSceneObject
import studio.dxr.animation.d3.DxrFacialController
import studio.dxr.animation.d3.FacialControlChannel
import java.util.UUID

/**
 * Standard 11-shape viseme set covering speech and singing mouth shapes.
 */
enum class DxrViseme(
    val code: String,
    val label: String,
    val jawOpenTarget: Float,
    val widthTarget: Float,
    val lipRoundTarget: Float,
    val teethVisible: Boolean = false,
    val tongueVisible: Boolean = false,
) {
    REST("REST", "Rest", 0.0f, 0.55f, 0.0f),
    A_I("A/I", "A / I", 0.85f, 0.72f, 0.05f, teethVisible = true),
    E("E", "E", 0.42f, 0.90f, 0.0f, teethVisible = true),
    O("O", "O", 0.70f, 0.40f, 0.88f),
    U("U", "U", 0.28f, 0.28f, 0.98f),
    CLOSED_LIPS("CL", "Closed", 0.0f, 0.50f, 0.0f),
    F_V("F/V", "F / V", 0.16f, 0.62f, 0.0f, teethVisible = true),
    L("L", "L", 0.36f, 0.60f, 0.10f, teethVisible = true, tongueVisible = true),
    M_B_P("M/B/P", "M / B / P", 0.0f, 0.46f, 0.15f),
    W_Q("W/Q", "W / Q", 0.22f, 0.25f, 0.92f),
    TEETH_TONGUE("TH", "Teeth / Tongue", 0.26f, 0.66f, 0.0f, teethVisible = true, tongueVisible = true);

    fun defaultMouthState2D(): MouthState = when (this) {
        REST, CLOSED_LIPS, M_B_P -> MouthState.CLOSED
        A_I, O -> MouthState.SINGING
        E, F_V -> MouthState.SMILE
        U, W_Q, L, TEETH_TONGUE -> MouthState.OPEN
    }
}

/**
 * Unified 10-state facial expression system working across 2D tagged variants, 2.5D facial layers,
 * and 3D glTF morph targets / procedural facial channels.
 */
enum class UnifiedExpression(val label: String) {
    NEUTRAL("Neutral"),
    HAPPY("Happy"),
    SAD("Sad"),
    ANGRY("Angry"),
    SURPRISED("Surprised"),
    CONFUSED("Confused"),
    EXCITED("Excited"),
    CRYING("Crying"),
    SINGING("Singing"),
    SMILING("Smiling");

    fun defaultExpressionState2D(): FacialExpressionState = when (this) {
        NEUTRAL -> FacialExpressionState.NEUTRAL
        HAPPY, EXCITED, SMILING -> FacialExpressionState.HAPPY
        SAD, CRYING -> FacialExpressionState.SAD
        ANGRY, CONFUSED -> FacialExpressionState.ANGRY
        SURPRISED -> FacialExpressionState.SURPRISED
        SINGING -> FacialExpressionState.OPEN_EYES
    }
}

/**
 * Detected actual facial control capabilities for the active character so unsupported controls are
 * transparently disabled or labeled as procedural approximation.
 */
data class FacialCapabilities(
    val hasEyesControl: Boolean = false,
    val hasEyebrowsControl: Boolean = false,
    val hasMouthControl: Boolean = false,
    val hasJawControl: Boolean = false,
    val hasHeadControl: Boolean = false,
    val hasExpressionsControl: Boolean = false,
    val hasTeethTongueSupport: Boolean = false,
    val isImportedMorphDriven: Boolean = false,
    val is2DFacialVariantDriven: Boolean = false,
    val availableMorphNames: List<String> = emptyList(),
    val taggedMouthVariants: Set<MouthState> = emptySet(),
    val taggedExpressionVariants: Set<FacialExpressionState> = emptySet(),
    val capabilitySummary: String = "No facial rig detected",
) {
    companion object {
        fun detectFor2DOr25D(layers: List<SceneLayer>, is25D: Boolean): FacialCapabilities {
            val hasEye = layers.any { it.puppetPart == PuppetPartType.LEFT_EYE || it.puppetPart == PuppetPartType.RIGHT_EYE }
            val hasBrow = layers.any { it.puppetPart == PuppetPartType.EYEBROWS }
            val hasMouth = layers.any { it.puppetPart == PuppetPartType.MOUTH || it.mouthState != null }
            val hasHead = layers.any { it.puppetPart == PuppetPartType.HEAD || it.puppetPart == PuppetPartType.NECK }
            val mouthVars = layers.mapNotNull { it.mouthState }.toSet()
            val exprVars = layers.mapNotNull { it.expressionState }.toSet()
            val hasExpr = exprVars.isNotEmpty() || hasEye || hasBrow || hasMouth
            val label = if (is25D) "2.5D Facial Layers" else "2D Facial Layers"
            val summary = buildString {
                append(label)
                if (mouthVars.isNotEmpty()) append(" • ${mouthVars.size} mouth variants")
                if (exprVars.isNotEmpty()) append(" • ${exprVars.size} expressions")
                if (!hasMouth && !hasEye && !hasHead) append(" • Add a Puppet or tag facial layers")
            }
            return FacialCapabilities(
                hasEyesControl = hasEye || exprVars.isNotEmpty(),
                hasEyebrowsControl = hasBrow || exprVars.isNotEmpty(),
                hasMouthControl = hasMouth || mouthVars.isNotEmpty(),
                hasJawControl = hasMouth,
                hasHeadControl = hasHead,
                hasExpressionsControl = hasExpr,
                hasTeethTongueSupport = false,
                isImportedMorphDriven = false,
                is2DFacialVariantDriven = mouthVars.isNotEmpty() || exprVars.isNotEmpty(),
                taggedMouthVariants = mouthVars,
                taggedExpressionVariants = exprVars,
                capabilitySummary = summary,
            )
        }

        fun detectFor3D(obj: Dxr3DSceneObject?): FacialCapabilities {
            if (obj == null) {
                return FacialCapabilities(capabilitySummary = "Add or select a 3D character in Scene tab")
            }
            val morphNames = obj.morphTargetNames
            val resolved = DxrFacialController.resolveMorphTargetIndices(morphNames)
            val hasMorphs = morphNames.isNotEmpty() && resolved.isNotEmpty()
            val hasHeadBone = obj.hasSkinning || obj.nodes.any { it.mappedBone != null }
            val hasTeeth = morphNames.any { n ->
                val l = n.lowercase()
                l.contains("tongue") || l.contains("teeth")
            }
            val summary = if (hasMorphs) {
                "3D Morph Targets (${resolved.size}/${morphNames.size} mapped)"
            } else {
                "3D Procedural Approximation (no morph targets in model)"
            }
            return FacialCapabilities(
                hasEyesControl = true,
                hasEyebrowsControl = true,
                hasMouthControl = true,
                hasJawControl = true,
                hasHeadControl = hasHeadBone || true,
                hasExpressionsControl = true,
                hasTeethTongueSupport = hasTeeth,
                isImportedMorphDriven = hasMorphs,
                availableMorphNames = morphNames,
                capabilitySummary = summary,
            )
        }
    }
}

@JsonClass(generateAdapter = true)
data class VisemeKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val viseme: DxrViseme,
    val weight: Float = 1.0f,
    val transitionFrames: Int = 2,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

@JsonClass(generateAdapter = true)
data class ExpressionKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val expression: UnifiedExpression,
    val intensity: Float = 0.85f,
    val transitionFrames: Int = 4,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

@JsonClass(generateAdapter = true)
data class EyeKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val frame: Int,
    val lookX: Float = 0f, // -1 (left) .. +1 (right)
    val lookY: Float = 0f, // -1 (down) .. +1 (up)
    val blinkLeft: Float = 0f, // 0 open .. 1 closed
    val blinkRight: Float = 0f,
    val focusDepth: Float = 1.0f,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

/**
 * Timestamped phoneme segment for Mode C (Phoneme-to-Viseme lip-sync).
 * No neural ASR model is bundled; segments are imported from external JSON/CSV timings or
 * manually created and corrected in the UI.
 */
@JsonClass(generateAdapter = true)
data class PhonemeSegment(
    val id: String = UUID.randomUUID().toString(),
    val phoneme: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float = 1.0f,
    val mappedViseme: DxrViseme = PhonemeToVisemeMapper.mapPhoneme(phoneme),
    val userEdited: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class AutoBlinkConfig(
    val enabled: Boolean = true,
    val intervalMs: Long = 3200L,
    val blinkDurationMs: Long = 160L,
    val doubleBlinkChance: Float = 0.22f,
    val seed: Int = 42,
    val deterministic: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class FacialMappingConfig(
    val visemeToMouth2D: Map<String, String> = defaultVisemeToMouth2D(),
    val visemeToMorph3D: Map<String, String> = defaultVisemeToMorph3D(),
) {
    companion object {
        fun defaultVisemeToMouth2D(): Map<String, String> =
            DxrViseme.entries.associate { it.name to it.defaultMouthState2D().name }

        fun defaultVisemeToMorph3D(): Map<String, String> = mapOf(
            DxrViseme.REST.name to FacialControlChannel.MOUTH_CLOSE.name,
            DxrViseme.A_I.name to FacialControlChannel.SING_A.name,
            DxrViseme.E.name to FacialControlChannel.SING_E.name,
            DxrViseme.O.name to FacialControlChannel.SING_O.name,
            DxrViseme.U.name to FacialControlChannel.SING_U.name,
            DxrViseme.CLOSED_LIPS.name to FacialControlChannel.MOUTH_CLOSE.name,
            DxrViseme.F_V.name to FacialControlChannel.MOUTH_OPEN.name,
            DxrViseme.L.name to FacialControlChannel.MOUTH_OPEN.name,
            DxrViseme.M_B_P.name to FacialControlChannel.MOUTH_CLOSE.name,
            DxrViseme.W_Q.name to FacialControlChannel.SING_U.name,
            DxrViseme.TEETH_TONGUE.name to FacialControlChannel.SING_E.name,
        )
    }
}

@JsonClass(generateAdapter = true)
data class DxrFacialTimeline(
    val lipSyncMode: LipSyncMode = LipSyncMode.MANUAL,
    val visemeKeyframes: List<VisemeKeyframe> = emptyList(),
    val expressionKeyframes: List<ExpressionKeyframe> = emptyList(),
    val eyeKeyframes: List<EyeKeyframe> = emptyList(),
    val phonemeSegments: List<PhonemeSegment> = emptyList(),
    val activeExpression: UnifiedExpression = UnifiedExpression.NEUTRAL,
    val activeExpressionIntensity: Float = 0.85f,
    val activeViseme: DxrViseme = DxrViseme.REST,
    val amplitudeConfig: AmplitudeLipSyncConfig = AmplitudeLipSyncConfig(),
    val autoBlink: AutoBlinkConfig = AutoBlinkConfig(),
    val mapping: FacialMappingConfig = FacialMappingConfig(),
    val defaultTransitionFrames: Int = 2,
    val smoothing: Float = 0.3f,
    val headMotionFollowIntensity: Float = 0.55f,
    val bodySingingMotionIntensity: Float = 0.45f,
    val eyeLookX: Float = 0f,
    val eyeLookY: Float = 0f,
    val eyeFocusDepth: Float = 1.0f,
)

/**
 * Standard ARPAbet/IPA-style phoneme-to-viseme mapper + CSV/JSON importer for Mode C.
 * Explicitly honest: performs dictionary mapping only — does NOT fabricate ASR output.
 */
object PhonemeToVisemeMapper {
    private val map: Map<String, DxrViseme> = mapOf(
        "SIL" to DxrViseme.REST, "SP" to DxrViseme.REST, "REST" to DxrViseme.REST, "PAU" to DxrViseme.REST,
        "AA" to DxrViseme.A_I, "AE" to DxrViseme.A_I, "AH" to DxrViseme.A_I, "AY" to DxrViseme.A_I, "AI" to DxrViseme.A_I, "A" to DxrViseme.A_I, "I" to DxrViseme.A_I, "IH" to DxrViseme.A_I,
        "EH" to DxrViseme.E, "EY" to DxrViseme.E, "IY" to DxrViseme.E, "EE" to DxrViseme.E, "E" to DxrViseme.E,
        "AO" to DxrViseme.O, "OW" to DxrViseme.O, "OY" to DxrViseme.O, "OH" to DxrViseme.O, "O" to DxrViseme.O,
        "UH" to DxrViseme.U, "UW" to DxrViseme.U, "OO" to DxrViseme.U, "OU" to DxrViseme.U, "U" to DxrViseme.U,
        "M" to DxrViseme.M_B_P, "B" to DxrViseme.M_B_P, "P" to DxrViseme.M_B_P, "MBP" to DxrViseme.M_B_P,
        "F" to DxrViseme.F_V, "V" to DxrViseme.F_V, "FV" to DxrViseme.F_V,
        "L" to DxrViseme.L, "R" to DxrViseme.L, "ER" to DxrViseme.L,
        "W" to DxrViseme.W_Q, "Q" to DxrViseme.W_Q, "WQ" to DxrViseme.W_Q,
        "TH" to DxrViseme.TEETH_TONGUE, "DH" to DxrViseme.TEETH_TONGUE, "S" to DxrViseme.TEETH_TONGUE,
        "Z" to DxrViseme.TEETH_TONGUE, "SH" to DxrViseme.TEETH_TONGUE, "ZH" to DxrViseme.TEETH_TONGUE,
        "CH" to DxrViseme.TEETH_TONGUE, "JH" to DxrViseme.TEETH_TONGUE, "T" to DxrViseme.TEETH_TONGUE,
        "D" to DxrViseme.TEETH_TONGUE, "N" to DxrViseme.TEETH_TONGUE, "K" to DxrViseme.E, "G" to DxrViseme.E,
        "NG" to DxrViseme.E, "HH" to DxrViseme.A_I, "Y" to DxrViseme.E,
    )

    fun mapPhoneme(raw: String): DxrViseme {
        val cleaned = raw.trim().uppercase().replace(Regex("[0-9]"), "")
        return map[cleaned] ?: DxrViseme.REST
    }

    /**
     * Parses simple comma/tab-separated phoneme timing files: `startMs,endMs,phoneme` per line.
     */
    fun parseCsvSegments(csvText: String): Result<List<PhonemeSegment>> = runCatching {
        val segments = mutableListOf<PhonemeSegment>()
        csvText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.lowercase().startsWith("start")) return@forEach
            val parts = line.split(',', '\t', ';').map { it.trim() }
            if (parts.size >= 3) {
                val startMs = parts[0].toLongOrNull() ?: return@forEach
                val endMs = parts[1].toLongOrNull() ?: return@forEach
                val phoneme = parts[2]
                if (endMs > startMs && phoneme.isNotBlank()) {
                    segments += PhonemeSegment(
                        phoneme = phoneme.uppercase(),
                        startMs = startMs,
                        endMs = endMs,
                        mappedViseme = mapPhoneme(phoneme),
                    )
                }
            }
        }
        if (segments.isEmpty()) error("No valid phoneme rows found (expected: startMs,endMs,PHONEME).")
        segments.sortedBy { it.startMs }
    }

    fun convertSegmentsToVisemeKeyframes(
        segments: List<PhonemeSegment>,
        fps: Int,
        transitionFrames: Int = 2,
    ): List<VisemeKeyframe> {
        val safeFps = fps.coerceAtLeast(1)
        val keys = mutableListOf<VisemeKeyframe>()
        for (seg in segments.sortedBy { it.startMs }) {
            val frame = ((seg.startMs / 1000.0) * safeFps).toInt().coerceAtLeast(0)
            keys += VisemeKeyframe(
                frame = frame,
                viseme = seg.mappedViseme,
                weight = seg.confidence.coerceIn(0.2f, 1.0f),
                transitionFrames = transitionFrames,
                interpolation = InterpolationMode.EASE_IN_OUT,
            )
        }
        return keys
    }
}
