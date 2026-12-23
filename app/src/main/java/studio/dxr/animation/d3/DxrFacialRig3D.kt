package studio.dxr.animation.d3

import com.squareup.moshi.JsonClass

enum class FacialControlChannel(
    val label: String,
    val group: String,
    val minValue: Float = 0f,
    val maxValue: Float = 1f,
) {
    EYE_LOOK_X("Eye Look X", "Eyes", -1f, 1f),
    EYE_LOOK_Y("Eye Look Y", "Eyes", -1f, 1f),
    BLINK_LEFT("Blink L", "Eyes"),
    BLINK_RIGHT("Blink R", "Eyes"),
    BROW_RAISE("Brow Raise", "Brows"),
    BROW_FURROW("Brow Furrow", "Brows"),
    MOUTH_OPEN("Mouth Open", "Mouth"),
    MOUTH_CLOSE("Mouth Close", "Mouth"),
    SMILE("Smile", "Expression"),
    SAD("Sad", "Expression"),
    ANGRY("Angry", "Expression"),
    SURPRISED("Surprised", "Expression"),
    SING_A("Sing 'Ah'", "Singing"),
    SING_O("Sing 'Oh'", "Singing"),
    SING_E("Sing 'Ee'", "Singing"),
    SING_U("Sing 'Oo'", "Singing"),
}

enum class FacialPreset3D(val label: String) {
    NEUTRAL("Neutral"),
    HAPPY("Happy"),
    SAD("Sad"),
    ANGRY("Angry"),
    SURPRISED("Surprised"),
    BLINK("Blink"),
    SING_A("Sing A"),
    SING_O("Sing O"),
    SING_E("Sing E"),
    SING_U("Sing U"),
}

@JsonClass(generateAdapter = true)
data class FacialAnimationState3D(
    val weights: Map<String, Float> = emptyMap(),
    val activePreset: FacialPreset3D = FacialPreset3D.NEUTRAL,
    val useImportedMorphTargets: Boolean = false,
) {
    fun weightOf(channel: FacialControlChannel): Float =
        (weights[channel.name] ?: 0f).coerceIn(channel.minValue, channel.maxValue)

    fun withWeight(channel: FacialControlChannel, value: Float): FacialAnimationState3D = copy(
        weights = weights + (channel.name to value.coerceIn(channel.minValue, channel.maxValue)),
    )
}

object DxrFacialController {

    fun presetWeights(preset: FacialPreset3D): Map<String, Float> = when (preset) {
        FacialPreset3D.NEUTRAL -> emptyMap()
        FacialPreset3D.HAPPY -> mapOf(
            FacialControlChannel.SMILE.name to 0.9f,
            FacialControlChannel.BROW_RAISE.name to 0.25f,
        )
        FacialPreset3D.SAD -> mapOf(
            FacialControlChannel.SAD.name to 0.85f,
            FacialControlChannel.BROW_FURROW.name to 0.35f,
        )
        FacialPreset3D.ANGRY -> mapOf(
            FacialControlChannel.ANGRY.name to 0.9f,
            FacialControlChannel.BROW_FURROW.name to 0.85f,
            FacialControlChannel.MOUTH_CLOSE.name to 0.4f,
        )
        FacialPreset3D.SURPRISED -> mapOf(
            FacialControlChannel.SURPRISED.name to 0.9f,
            FacialControlChannel.BROW_RAISE.name to 0.85f,
            FacialControlChannel.MOUTH_OPEN.name to 0.65f,
        )
        FacialPreset3D.BLINK -> mapOf(
            FacialControlChannel.BLINK_LEFT.name to 1.0f,
            FacialControlChannel.BLINK_RIGHT.name to 1.0f,
        )
        FacialPreset3D.SING_A -> mapOf(
            FacialControlChannel.SING_A.name to 0.95f,
            FacialControlChannel.MOUTH_OPEN.name to 0.78f,
        )
        FacialPreset3D.SING_O -> mapOf(
            FacialControlChannel.SING_O.name to 0.95f,
            FacialControlChannel.MOUTH_OPEN.name to 0.55f,
        )
        FacialPreset3D.SING_E -> mapOf(
            FacialControlChannel.SING_E.name to 0.95f,
            FacialControlChannel.SMILE.name to 0.35f,
            FacialControlChannel.MOUTH_OPEN.name to 0.3f,
        )
        FacialPreset3D.SING_U -> mapOf(
            FacialControlChannel.SING_U.name to 0.95f,
            FacialControlChannel.MOUTH_OPEN.name to 0.25f,
        )
    }

    /**
     * Resolves DXR facial channels to actual glTF morph target indices by name heuristics (ARKit/VRM/Blender conventions).
     */
    fun resolveMorphTargetIndices(morphTargetNames: List<String>): Map<FacialControlChannel, Int> {
        val result = linkedMapOf<FacialControlChannel, Int>()
        morphTargetNames.forEachIndexed { idx, raw ->
            val n = raw.lowercase().replace(Regex("[^a-z0-9]"), "")
            val ch = when {
                n.contains("blinkl") || n.contains("eyeblinkleft") || n == "blinkleft" -> FacialControlChannel.BLINK_LEFT
                n.contains("blinkr") || n.contains("eyeblinkright") || n == "blinkright" -> FacialControlChannel.BLINK_RIGHT
                n == "blink" -> FacialControlChannel.BLINK_LEFT
                n.contains("smile") || n.contains("joy") || n.contains("happy") -> FacialControlChannel.SMILE
                n.contains("sad") || n.contains("frown") || n.contains("sorrow") -> FacialControlChannel.SAD
                n.contains("angry") || n.contains("mad") -> FacialControlChannel.ANGRY
                n.contains("surprise") || n.contains("shock") -> FacialControlChannel.SURPRISED
                n.contains("browup") || n.contains("browinnerup") || n.contains("browraise") -> FacialControlChannel.BROW_RAISE
                n.contains("browdown") || n.contains("furrow") -> FacialControlChannel.BROW_FURROW
                n.contains("jawopen") || n.contains("mouthopen") -> FacialControlChannel.MOUTH_OPEN
                n.contains("mouthclose") -> FacialControlChannel.MOUTH_CLOSE
                n == "aa" || n == "a" || n.contains("singa") -> FacialControlChannel.SING_A
                n == "oh" || n == "o" || n.contains("singo") -> FacialControlChannel.SING_O
                n == "ee" || n == "e" || n.contains("singe") -> FacialControlChannel.SING_E
                n == "ou" || n == "u" || n.contains("singu") -> FacialControlChannel.SING_U
                else -> null
            }
            if (ch != null && ch !in result) {
                result[ch] = idx
            }
        }
        return result
    }

    /**
     * Produces the final float weight array for Filament's RenderableManager.setMorphWeights(...).
     */
    fun computeMorphWeightArray(
        state: FacialAnimationState3D,
        morphTargetNames: List<String>,
    ): FloatArray {
        val out = FloatArray(morphTargetNames.size)
        if (out.isEmpty()) return out
        val map = resolveMorphTargetIndices(morphTargetNames)
        for ((channel, index) in map) {
            if (index in out.indices) {
                out[index] = state.weightOf(channel).coerceIn(0f, 1f)
            }
        }
        // Mirror single combined "blink" target if present
        morphTargetNames.forEachIndexed { idx, raw ->
            if (raw.equals("blink", ignoreCase = true)) {
                out[idx] = maxOf(state.weightOf(FacialControlChannel.BLINK_LEFT), state.weightOf(FacialControlChannel.BLINK_RIGHT))
            }
        }
        return out
    }
}
