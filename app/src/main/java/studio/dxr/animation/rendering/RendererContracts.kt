package studio.dxr.animation.rendering

import studio.dxr.animation.core.WorkspaceMode

/**
 * Independent rendering architecture contracts.
 *
 * The 2D/2.5D compositor and the 3D Filament-evaluated renderer are kept strictly separate.
 * Phase 1 defines module boundaries and viewport state only — no production frame rasterizer yet.
 */
enum class MotionComicEffect(val label: String) {
    SPEED_LINES("Speed Lines"),
    IMPACT_FRAMES("Impact Frames"),
    WHIP_PAN("Whip Pan"),
    MOTION_BLUR("Motion Blur"),
    ZOOM_BURST("Zoom Effect"),
    COMIC_PANEL("Comic Panels"),
    DYNAMIC_TRANSITION("Dynamic Transition"),
    KINETIC_TYPE("Kinetic Typography"),
    TEXT_MASK("Text Masking"),
    DEPTH_FOG("Depth Effects"),
}

data class Layer2DNode(
    val id: String,
    val name: String,
    val zOrder: Int,
    val depthFactor: Float = 1.0f, // Used by 2.5D parallax planes
    val opacity: Float = 1.0f,
    val isVisible: Boolean = true,
    val assetId: String? = null,
)

data class GlbModelDescriptor(
    val assetId: String,
    val name: String,
    val uriString: String,
    val hasSkeleton: Boolean = false,
    val animationClipCount: Int = 0,
)

interface SceneRenderer {
    val mode: WorkspaceMode
    val isBackendReady: Boolean
    fun initialize(widthPx: Int, heightPx: Int)
    fun resize(widthPx: Int, heightPx: Int)
    fun renderFrame(frameIndex: Int)
    fun release()
}

interface Renderer2D : SceneRenderer {
    fun submitLayers(layers: List<Layer2DNode>)
    fun setMotionComicEffects(effects: List<MotionComicEffect>)
}

interface Renderer2_5D : SceneRenderer {
    fun submitParallaxPlanes(planes: List<Layer2DNode>, cameraDepthOffset: Float)
}

interface Renderer3D : SceneRenderer {
    val evaluatedEngineName: String // e.g., "Google Filament (evaluation candidate)"
    suspend fun loadGlbModel(model: GlbModelDescriptor): Result<Unit>
    fun setLightingRig(presetName: String)
    fun setCameraPose(yawDeg: Float, pitchDeg: Float, distance: Float)
}

object FilamentEvaluationNotes {
    const val CANDIDATE_NAME = "Google Filament 1.82.0"
    const val MODEL_FORMATS = "GLB / glTF 2.0"
    const val STATUS = "Integrated in Phase 4 (filament-android, gltfio-android, filament-utils-android)"
}
