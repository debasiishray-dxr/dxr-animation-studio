package studio.dxr.animation.animation

import com.squareup.moshi.JsonClass
import java.util.UUID

enum class AnimatableProperty(val label: String, val isRotation: Boolean = false) {
    POS_X("Position X"),
    POS_Y("Position Y"),
    Z_DEPTH("Z Depth"),
    ROTATION("Rotation", isRotation = true),
    SCALE_X("Scale X"),
    SCALE_Y("Scale Y"),
    OPACITY("Opacity"),
    EXPRESSION("Expression"),
    MOUTH("Mouth"),
}

enum class InterpolationMode(val label: String) {
    STEP("Step"),
    LINEAR("Linear"),
    EASE_IN("Ease In"),
    EASE_OUT("Ease Out"),
    EASE_IN_OUT("Ease In-Out"),
}

@JsonClass(generateAdapter = true)
data class PropertyKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val layerId: String,
    val property: AnimatableProperty,
    val frame: Int,
    val value: Float,
    val interpolation: InterpolationMode = InterpolationMode.LINEAR,
)

@JsonClass(generateAdapter = true)
data class SceneData(
    val schemaVersion: Int = 6,
    val layers: List<SceneLayer> = emptyList(),
    val keyframes: List<PropertyKeyframe> = emptyList(),
    val playbackStartFrame: Int = 0,
    val playbackEndFrame: Int? = null,
    val loopPlayback: Boolean = true,
    val backgroundColorHex: Long = 0xFF0C0C12,
    val activeExpression: FacialExpressionState = FacialExpressionState.NEUTRAL,
    val activeMouth: MouthState = MouthState.NEUTRAL,
    // Phase 3 2.5D scene fields (defaulted so Phase 1 & Phase 2 JSON load cleanly)
    val depthPlanes: List<DxrDepthPlane> = DxrDepthPlane.defaultPlanes(),
    val camera: DxrCamera = DxrCamera(),
    val cameraKeyframes: List<CameraKeyframe> = emptyList(),
    val depthEnabled: Boolean = true,
    // Phase 4 3D scene fields (defaulted so Phase 1–3 JSON load cleanly)
    val scene3D: studio.dxr.animation.d3.Dxr3DScene = studio.dxr.animation.d3.Dxr3DScene(),
    // Phase 5 Audio & Unified Facial fields (defaulted so Phase 1–4 JSON load cleanly)
    val audioScene: studio.dxr.animation.audio.DxrAudioScene = studio.dxr.animation.audio.DxrAudioScene(),
    val facialTimeline: studio.dxr.animation.facial.DxrFacialTimeline = studio.dxr.animation.facial.DxrFacialTimeline(),
    // Phase 6 Unified Video Composition & Export Settings (defaulted so Phase 1–5 JSON load cleanly)
    val composition: studio.dxr.animation.video.DxrComposition = studio.dxr.animation.video.DxrComposition(),
    val exportSettings: studio.dxr.animation.video.DxrExportSettings = studio.dxr.animation.video.DxrExportSettings(),
)

object InterpolationMath {
    fun applyCurve(t: Float, mode: InterpolationMode): Float {
        val u = t.coerceIn(0f, 1f)
        return when (mode) {
            InterpolationMode.STEP -> if (u < 1f) 0f else 1f
            InterpolationMode.LINEAR -> u
            InterpolationMode.EASE_IN -> u * u
            InterpolationMode.EASE_OUT -> 1f - (1f - u) * (1f - u)
            InterpolationMode.EASE_IN_OUT -> if (u < 0.5f) {
                2f * u * u
            } else {
                val p = -2f * u + 2f
                1f - (p * p) / 2f
            }
        }
    }

    /**
     * Shortest angular delta between two angles in degrees, mapped to [-180, 180].
     * Prevents unnecessary long spins (e.g. 350 -> 10 interpolates by +20, not -340).
     */
    fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
        var delta = (toDeg - fromDeg) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    fun interpolateScalar(from: Float, to: Float, rawT: Float, mode: InterpolationMode): Float {
        if (mode == InterpolationMode.STEP) return if (rawT >= 1f) to else from
        val eased = applyCurve(rawT, mode)
        return from + (to - from) * eased
    }

    fun interpolateAngle(fromDeg: Float, toDeg: Float, rawT: Float, mode: InterpolationMode): Float {
        if (mode == InterpolationMode.STEP) return if (rawT >= 1f) toDeg else fromDeg
        val eased = applyCurve(rawT, mode)
        return fromDeg + shortestAngleDelta(fromDeg, toDeg) * eased
    }

    /**
     * Deterministically evaluates a sorted property keyframe channel at [frame].
     * Duplicate frames resolve deterministically to the last entry at that frame.
     */
    fun evaluateProperty(
        keyframes: List<PropertyKeyframe>,
        frame: Int,
        defaultValue: Float,
        isRotation: Boolean = false,
    ): Float {
        if (keyframes.isEmpty()) return defaultValue
        // Deduplicate by frame (last entry wins), then sort ascending
        val normalized = linkedMapOf<Int, PropertyKeyframe>()
        for (kf in keyframes) normalized[kf.frame] = kf
        val sorted = normalized.values.sortedBy { it.frame }

        if (frame <= sorted.first().frame) return sorted.first().value
        if (frame >= sorted.last().frame) return sorted.last().value

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame == a.frame) return a.value
            if (frame == b.frame) return b.value
            if (frame in a.frame..b.frame) {
                val span = (b.frame - a.frame).coerceAtLeast(1)
                val rawT = (frame - a.frame).toFloat() / span.toFloat()
                return if (isRotation) {
                    interpolateAngle(a.value, b.value, rawT, a.interpolation)
                } else {
                    interpolateScalar(a.value, b.value, rawT, a.interpolation)
                }
            }
        }
        return sorted.last().value
    }

    /**
     * Evaluates the animated version of [baseLayer] at [frame] without mutating [baseLayer].
     */
    fun evaluateLayerAtFrame(
        baseLayer: SceneLayer,
        allKeyframes: List<PropertyKeyframe>,
        frame: Int,
    ): SceneLayer {
        val layerKeys = allKeyframes.filter { it.layerId == baseLayer.id }
        if (layerKeys.isEmpty()) return baseLayer
        val byProp = layerKeys.groupBy { it.property }
        return baseLayer.copy(
            posX = byProp[AnimatableProperty.POS_X]?.let { evaluateProperty(it, frame, baseLayer.posX) } ?: baseLayer.posX,
            posY = byProp[AnimatableProperty.POS_Y]?.let { evaluateProperty(it, frame, baseLayer.posY) } ?: baseLayer.posY,
            depthOffset = byProp[AnimatableProperty.Z_DEPTH]?.let { evaluateProperty(it, frame, baseLayer.depthOffset) } ?: baseLayer.depthOffset,
            rotationDeg = byProp[AnimatableProperty.ROTATION]?.let { evaluateProperty(it, frame, baseLayer.rotationDeg, isRotation = true) } ?: baseLayer.rotationDeg,
            scaleX = byProp[AnimatableProperty.SCALE_X]?.let { evaluateProperty(it, frame, baseLayer.scaleX) } ?: baseLayer.scaleX,
            scaleY = byProp[AnimatableProperty.SCALE_Y]?.let { evaluateProperty(it, frame, baseLayer.scaleY) } ?: baseLayer.scaleY,
            opacity = byProp[AnimatableProperty.OPACITY]?.let { evaluateProperty(it, frame, baseLayer.opacity).coerceIn(0f, 1f) } ?: baseLayer.opacity,
            expressionState = byProp[AnimatableProperty.EXPRESSION]?.let { keys ->
                val idx = evaluateProperty(keys, frame, (baseLayer.expressionState?.index ?: 0).toFloat()).toInt()
                FacialExpressionState.entries.getOrNull(idx) ?: baseLayer.expressionState
            } ?: baseLayer.expressionState,
            mouthState = byProp[AnimatableProperty.MOUTH]?.let { keys ->
                val idx = evaluateProperty(keys, frame, (baseLayer.mouthState?.index ?: 0).toFloat()).toInt()
                MouthState.entries.getOrNull(idx) ?: baseLayer.mouthState
            } ?: baseLayer.mouthState,
        )
    }

    /**
     * Evaluates an entire scene list at [frame] deterministically.
     */
    fun evaluateSceneAtFrame(scene: SceneData, frame: Int): List<SceneLayer> =
        if (scene.keyframes.isEmpty()) scene.layers
        else scene.layers.map { evaluateLayerAtFrame(it, scene.keyframes, frame) }

    fun valueOfProperty(layer: SceneLayer, property: AnimatableProperty): Float = when (property) {
        AnimatableProperty.POS_X -> layer.posX
        AnimatableProperty.POS_Y -> layer.posY
        AnimatableProperty.Z_DEPTH -> layer.depthOffset
        AnimatableProperty.ROTATION -> layer.rotationDeg
        AnimatableProperty.SCALE_X -> layer.scaleX
        AnimatableProperty.SCALE_Y -> layer.scaleY
        AnimatableProperty.OPACITY -> layer.opacity
        AnimatableProperty.EXPRESSION -> (layer.expressionState?.index ?: 0).toFloat()
        AnimatableProperty.MOUTH -> (layer.mouthState?.index ?: 0).toFloat()
    }
}
