package studio.dxr.animation.animation

import com.squareup.moshi.JsonClass
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class LayerType(val label: String) {
    GROUP_ROOT("Group"),
    IMAGE("Image"),
    PUPPET_PART("Puppet Part"),
    FACIAL_VARIANT("Facial"),
    TEXT("Text"),
    EFFECT("Effect"),
}

enum class PuppetPartType(val label: String, val group: String) {
    ROOT("Root", "Core"),
    TORSO("Torso", "Core"),
    NECK("Neck", "Upper"),
    HEAD("Head", "Upper"),
    HAIR("Hair", "Head"),
    LEFT_EYE("Left Eye", "Face"),
    RIGHT_EYE("Right Eye", "Face"),
    EYEBROWS("Eyebrows", "Face"),
    MOUTH("Mouth", "Face"),
    LEFT_UPPER_ARM("L Upper Arm", "Left Arm"),
    LEFT_LOWER_ARM("L Lower Arm", "Left Arm"),
    LEFT_HAND("L Hand", "Left Arm"),
    RIGHT_UPPER_ARM("R Upper Arm", "Right Arm"),
    RIGHT_LOWER_ARM("R Lower Arm", "Right Arm"),
    RIGHT_HAND("R Hand", "Right Arm"),
    LEFT_UPPER_LEG("L Upper Leg", "Left Leg"),
    LEFT_LOWER_LEG("L Lower Leg", "Left Leg"),
    LEFT_FOOT("L Foot", "Left Leg"),
    RIGHT_UPPER_LEG("R Upper Leg", "Right Leg"),
    RIGHT_LOWER_LEG("R Lower Leg", "Right Leg"),
    RIGHT_FOOT("R Foot", "Right Leg"),
}

enum class FacialExpressionState(val label: String, val index: Int) {
    NEUTRAL("Neutral", 0),
    HAPPY("Happy", 1),
    SAD("Sad", 2),
    ANGRY("Angry", 3),
    SURPRISED("Surprised", 4),
    CLOSED_EYES("Closed Eyes", 5),
    OPEN_EYES("Open Eyes", 6),
    BLINK("Blink", 7),
}

enum class MouthState(val label: String, val index: Int) {
    NEUTRAL("Neutral", 0),
    CLOSED("Closed", 1),
    OPEN("Open", 2),
    SMILE("Smile", 3),
    SAD("Sad", 4),
    SINGING("Singing", 5),
}

@JsonClass(generateAdapter = true)
data class SceneLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val assetId: String? = null,
    val parentId: String? = null,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val rotationDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val pivotX: Float = 0.5f, // Normalized 0..1 within layer local dimensions
    val pivotY: Float = 0.5f,
    val width: Float = 200f,
    val height: Float = 200f,
    val opacity: Float = 1f,
    val isVisible: Boolean = true,
    val isLocked: Boolean = false,
    val zOrder: Int = 0,
    val layerType: LayerType = LayerType.IMAGE,
    val puppetPart: PuppetPartType? = null,
    val expressionState: FacialExpressionState? = null,
    val mouthState: MouthState? = null,
    val depthOffset: Float = 0f, // Relative Z offset within assigned depth plane
    val planeId: String = DxrDepthPlane.MIDGROUND_ID,
    val blendMode: DxrBlendMode = DxrBlendMode.NORMAL,
)

/**
 * Pure Kotlin 3x3 affine transformation matrix (row-major).
 * Zero Android framework dependency so it runs identically in JVM unit tests and runtime.
 *
 * [ m0 m1 m2 ]   [ x ]
 * [ m3 m4 m5 ] * [ y ]
 * [  0  0  1 ]   [ 1 ]
 */
data class AffineMatrix2D(
    val m0: Float = 1f,
    val m1: Float = 0f,
    val m2: Float = 0f,
    val m3: Float = 0f,
    val m4: Float = 1f,
    val m5: Float = 0f,
) {
    operator fun times(other: AffineMatrix2D): AffineMatrix2D = AffineMatrix2D(
        m0 = m0 * other.m0 + m1 * other.m3,
        m1 = m0 * other.m1 + m1 * other.m4,
        m2 = m0 * other.m2 + m1 * other.m5 + m2,
        m3 = m3 * other.m0 + m4 * other.m3,
        m4 = m3 * other.m1 + m4 * other.m4,
        m5 = m3 * other.m2 + m4 * other.m5 + m5,
    )

    fun mapPoint(x: Float, y: Float): Pair<Float, Float> =
        (m0 * x + m1 * y + m2) to (m3 * x + m4 * y + m5)

    fun mapVector(dx: Float, dy: Float): Pair<Float, Float> =
        (m0 * dx + m1 * dy) to (m3 * dx + m4 * dy)

    fun determinant(): Float = m0 * m4 - m1 * m3

    fun invert(): AffineMatrix2D? {
        val det = determinant()
        if (abs(det) < 1e-6f) return null
        val invDet = 1f / det
        val nm0 = m4 * invDet
        val nm1 = -m1 * invDet
        val nm3 = -m3 * invDet
        val nm4 = m0 * invDet
        val nm2 = -(nm0 * m2 + nm1 * m5)
        val nm5 = -(nm3 * m2 + nm4 * m5)
        return AffineMatrix2D(nm0, nm1, nm2, nm3, nm4, nm5)
    }

    fun toRowMajor3x3(): FloatArray = floatArrayOf(
        m0, m1, m2,
        m3, m4, m5,
        0f, 0f, 1f,
    )

    companion object {
        val IDENTITY = AffineMatrix2D()

        fun translation(tx: Float, ty: Float): AffineMatrix2D =
            AffineMatrix2D(m2 = tx, m5 = ty)

        fun rotationDegrees(deg: Float): AffineMatrix2D {
            val rad = deg * (PI / 180.0)
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            return AffineMatrix2D(m0 = c, m1 = -s, m3 = s, m4 = c)
        }

        fun scale(sx: Float, sy: Float): AffineMatrix2D =
            AffineMatrix2D(m0 = sx, m4 = sy)
    }
}

object Transform2DMath {
    /**
     * Consistent transformation order around the layer's configured pivot point:
     * T(posX, posY) * R(rotationDeg) * S(scaleX, scaleY) * T(-pivotX*w, -pivotY*h)
     */
    fun localMatrix(layer: SceneLayer): AffineMatrix2D {
        val px = layer.pivotX * layer.width
        val py = layer.pivotY * layer.height
        return AffineMatrix2D.translation(layer.posX, layer.posY) *
            AffineMatrix2D.rotationDegrees(layer.rotationDeg) *
            AffineMatrix2D.scale(layer.scaleX, layer.scaleY) *
            AffineMatrix2D.translation(-px, -py)
    }

    /**
     * Computes world matrix by walking parent chain with cycle protection.
     */
    fun worldMatrix(layer: SceneLayer, byId: Map<String, SceneLayer>): AffineMatrix2D {
        val visited = mutableSetOf<String>()
        val chain = ArrayList<SceneLayer>()
        var current: SceneLayer? = layer
        while (current != null && visited.add(current.id)) {
            chain.add(current)
            current = current.parentId?.let { byId[it] }
        }
        var result = AffineMatrix2D.IDENTITY
        for (i in chain.lastIndex downTo 0) {
            result = result * localMatrix(chain[i])
        }
        return result
    }

    fun worldPivot(layer: SceneLayer, byId: Map<String, SceneLayer>): Pair<Float, Float> {
        val wm = worldMatrix(layer, byId)
        return wm.mapPoint(layer.pivotX * layer.width, layer.pivotY * layer.height)
    }

    fun effectiveVisibility(layer: SceneLayer, byId: Map<String, SceneLayer>): Boolean {
        val visited = mutableSetOf<String>()
        var current: SceneLayer? = layer
        while (current != null && visited.add(current.id)) {
            if (!current.isVisible) return false
            current = current.parentId?.let { byId[it] }
        }
        return true
    }

    fun effectiveOpacity(layer: SceneLayer, byId: Map<String, SceneLayer>): Float {
        val visited = mutableSetOf<String>()
        var opacity = 1f
        var current: SceneLayer? = layer
        while (current != null && visited.add(current.id)) {
            opacity *= current.opacity.coerceIn(0f, 1f)
            current = current.parentId?.let { byId[it] }
        }
        return opacity.coerceIn(0f, 1f)
    }

    /**
     * Hit tests a document-space point against a layer's local bounding box [0..width, 0..height].
     */
    fun hitTestLayer(layer: SceneLayer, docX: Float, docY: Float, byId: Map<String, SceneLayer>): Boolean {
        val inv = worldMatrix(layer, byId).invert() ?: return false
        val (lx, ly) = inv.mapPoint(docX, docY)
        return lx in 0f..layer.width && ly in 0f..layer.height
    }

    /**
     * Returns true if assigning [candidateParentId] as the parent of [layerId] would form a cycle.
     */
    fun wouldCreateCycle(layers: List<SceneLayer>, layerId: String, candidateParentId: String?): Boolean {
        if (candidateParentId == null) return false
        if (candidateParentId == layerId) return true
        val byId = layers.associateBy { it.id }
        val visited = mutableSetOf<String>()
        var currentId: String? = candidateParentId
        while (currentId != null && visited.add(currentId)) {
            if (currentId == layerId) return true
            currentId = byId[currentId]?.parentId
        }
        return false
    }

    fun sortedByZOrder(layers: List<SceneLayer>): List<SceneLayer> =
        layers.sortedWith(compareBy<SceneLayer> { it.zOrder }.thenBy { it.name })

    /**
     * Converts a screen-space point to document-space given viewport pan/zoom.
     */
    fun screenToDocument(
        screenX: Float,
        screenY: Float,
        viewportCenterX: Float,
        viewportCenterY: Float,
        docWidth: Float,
        docHeight: Float,
        panX: Float,
        panY: Float,
        zoom: Float,
    ): Pair<Float, Float> {
        val safeZoom = zoom.coerceAtLeast(0.05f)
        val docX = (screenX - viewportCenterX - panX) / safeZoom + docWidth / 2f
        val docY = (screenY - viewportCenterY - panY) / safeZoom + docHeight / 2f
        return docX to docY
    }

    /**
     * Creates a ready-to-assign hierarchical 2D puppet skeleton centered in document space.
     */
    fun createStandardPuppetHierarchy(docWidth: Float, docHeight: Float): List<SceneLayer> {
        val cx = docWidth / 2f
        val cy = docHeight / 2f
        val s = (minOf(docWidth, docHeight) / 1080f).coerceIn(0.6f, 2.0f)

        val rootId = "puppet_root"
        val torsoId = "puppet_torso"
        val neckId = "puppet_neck"
        val headId = "puppet_head"
        val lUpperArmId = "puppet_l_upper_arm"
        val lLowerArmId = "puppet_l_lower_arm"
        val rUpperArmId = "puppet_r_upper_arm"
        val rLowerArmId = "puppet_r_lower_arm"
        val lUpperLegId = "puppet_l_upper_leg"
        val lLowerLegId = "puppet_l_lower_leg"
        val rUpperLegId = "puppet_r_upper_leg"
        val rLowerLegId = "puppet_r_lower_leg"

        return listOf(
            SceneLayer(id = rootId, name = "Character Root", layerType = LayerType.GROUP_ROOT, puppetPart = PuppetPartType.ROOT, posX = cx, posY = cy + 60f * s, width = 80f * s, height = 80f * s, zOrder = 0),
            SceneLayer(id = torsoId, name = "Torso", parentId = rootId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.TORSO, posX = 40f * s, posY = -40f * s, pivotX = 0.5f, pivotY = 0.85f, width = 140f * s, height = 200f * s, zOrder = 10),
            SceneLayer(id = neckId, name = "Neck", parentId = torsoId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.NECK, posX = 70f * s, posY = 6f * s, pivotX = 0.5f, pivotY = 0.9f, width = 46f * s, height = 46f * s, zOrder = 11),
            SceneLayer(id = headId, name = "Head", parentId = neckId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.HEAD, posX = 23f * s, posY = -6f * s, pivotX = 0.5f, pivotY = 0.88f, width = 128f * s, height = 142f * s, zOrder = 14),
            SceneLayer(id = "puppet_hair", name = "Hair", parentId = headId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.HAIR, posX = 64f * s, posY = 38f * s, width = 146f * s, height = 96f * s, zOrder = 18),
            SceneLayer(id = "puppet_l_eye", name = "Left Eye", parentId = headId, layerType = LayerType.FACIAL_VARIANT, puppetPart = PuppetPartType.LEFT_EYE, posX = 42f * s, posY = 68f * s, width = 26f * s, height = 20f * s, zOrder = 15),
            SceneLayer(id = "puppet_r_eye", name = "Right Eye", parentId = headId, layerType = LayerType.FACIAL_VARIANT, puppetPart = PuppetPartType.RIGHT_EYE, posX = 86f * s, posY = 68f * s, width = 26f * s, height = 20f * s, zOrder = 15),
            SceneLayer(id = "puppet_eyebrows", name = "Eyebrows", parentId = headId, layerType = LayerType.FACIAL_VARIANT, puppetPart = PuppetPartType.EYEBROWS, posX = 64f * s, posY = 50f * s, width = 82f * s, height = 18f * s, zOrder = 16),
            SceneLayer(id = "puppet_mouth", name = "Mouth", parentId = headId, layerType = LayerType.FACIAL_VARIANT, puppetPart = PuppetPartType.MOUTH, posX = 64f * s, posY = 104f * s, width = 46f * s, height = 22f * s, zOrder = 17),

            // Left arm chain (shoulder -> elbow -> wrist)
            SceneLayer(id = lUpperArmId, name = "Left Upper Arm", parentId = torsoId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.LEFT_UPPER_ARM, posX = 6f * s, posY = 26f * s, pivotX = 0.5f, pivotY = 0.12f, width = 48f * s, height = 128f * s, zOrder = 8),
            SceneLayer(id = lLowerArmId, name = "Left Lower Arm", parentId = lUpperArmId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.LEFT_LOWER_ARM, posX = 24f * s, posY = 116f * s, pivotX = 0.5f, pivotY = 0.12f, width = 44f * s, height = 120f * s, zOrder = 7),
            SceneLayer(id = "puppet_l_hand", name = "Left Hand", parentId = lLowerArmId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.LEFT_HAND, posX = 22f * s, posY = 112f * s, pivotX = 0.5f, pivotY = 0.15f, width = 46f * s, height = 56f * s, zOrder = 6),

            // Right arm chain
            SceneLayer(id = rUpperArmId, name = "Right Upper Arm", parentId = torsoId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.RIGHT_UPPER_ARM, posX = 134f * s, posY = 26f * s, pivotX = 0.5f, pivotY = 0.12f, width = 48f * s, height = 128f * s, zOrder = 12),
            SceneLayer(id = rLowerArmId, name = "Right Lower Arm", parentId = rUpperArmId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.RIGHT_LOWER_ARM, posX = 24f * s, posY = 116f * s, pivotX = 0.5f, pivotY = 0.12f, width = 44f * s, height = 120f * s, zOrder = 13),
            SceneLayer(id = "puppet_r_hand", name = "Right Hand", parentId = rLowerArmId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.RIGHT_HAND, posX = 22f * s, posY = 112f * s, pivotX = 0.5f, pivotY = 0.15f, width = 46f * s, height = 56f * s, zOrder = 13),

            // Left leg chain
            SceneLayer(id = lUpperLegId, name = "Left Upper Leg", parentId = torsoId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.LEFT_UPPER_LEG, posX = 42f * s, posY = 190f * s, pivotX = 0.5f, pivotY = 0.1f, width = 56f * s, height = 148f * s, zOrder = 5),
            SceneLayer(id = lLowerLegId, name = "Left Lower Leg", parentId = lUpperLegId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.LEFT_LOWER_LEG, posX = 28f * s, posY = 138f * s, pivotX = 0.5f, pivotY = 0.1f, width = 50f * s, height = 142f * s, zOrder = 4),
            SceneLayer(id = "puppet_l_foot", name = "Left Foot", parentId = lLowerLegId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.LEFT_FOOT, posX = 25f * s, posY = 132f * s, pivotX = 0.35f, pivotY = 0.25f, width = 76f * s, height = 38f * s, zOrder = 3),

            // Right leg chain
            SceneLayer(id = rUpperLegId, name = "Right Upper Leg", parentId = torsoId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.RIGHT_UPPER_LEG, posX = 98f * s, posY = 190f * s, pivotX = 0.5f, pivotY = 0.1f, width = 56f * s, height = 148f * s, zOrder = 5),
            SceneLayer(id = rLowerLegId, name = "Right Lower Leg", parentId = rUpperLegId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.RIGHT_LOWER_LEG, posX = 28f * s, posY = 138f * s, pivotX = 0.5f, pivotY = 0.1f, width = 50f * s, height = 142f * s, zOrder = 4),
            SceneLayer(id = "puppet_r_foot", name = "Right Foot", parentId = rLowerLegId, layerType = LayerType.PUPPET_PART, puppetPart = PuppetPartType.RIGHT_FOOT, posX = 25f * s, posY = 132f * s, pivotX = 0.35f, pivotY = 0.25f, width = 76f * s, height = 38f * s, zOrder = 3),
        )
    }
}
