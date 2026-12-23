package studio.dxr.animation.d3

import com.squareup.moshi.JsonClass
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

enum class Dxr3DQualityPreset(
    val label: String,
    val resolutionScale: Float,
    val shadowMapSize: Int,
    val antiAliasingEnabled: Boolean,
) {
    DRAFT("Draft (0.5x)", 0.5f, 512, false),
    BALANCED("Balanced (0.75x)", 0.75f, 1024, true),
    STUDIO("Studio (1.0x)", 1.0f, 2048, true),
}

enum class Dxr3DCameraMode(val label: String) {
    PERSPECTIVE("Perspective"),
    ORTHOGRAPHIC("Orthographic"),
}

enum class Dxr3DCameraBehavior(val label: String) {
    ORBIT("Orbit"),
    TRACKING("Tracking"),
    STATIC("Static"),
}

enum class Dxr3DCameraPreset(
    val label: String,
    val yawDeg: Float,
    val pitchDeg: Float,
    val distance: Float,
    val targetY: Float,
    val fovDeg: Float,
) {
    FRONT("Front", 0f, 6f, 3.2f, 0.95f, 45f),
    THREE_QUARTER("3/4 Hero", 32f, 12f, 3.4f, 0.95f, 42f),
    WIDE("Wide Shot", 18f, 10f, 5.4f, 0.9f, 58f),
    CLOSE_UP("Close-up", 8f, 4f, 1.35f, 1.48f, 36f),
    PORTRAIT("Portrait", -12f, 5f, 2.0f, 1.3f, 34f),
}

enum class Dxr3DLightType(val label: String) {
    DIRECTIONAL("Directional"),
    POINT("Point"),
    SPOT("Spot"),
}

enum class Model3DFormat(val label: String) {
    GLB("GLB Binary"),
    GLTF("glTF JSON"),
}

@JsonClass(generateAdapter = true)
data class Dxr3DCamera(
    val targetX: Float = 0f,
    val targetY: Float = 0.95f,
    val targetZ: Float = 0f,
    val yawDeg: Float = 24f,
    val pitchDeg: Float = 10f,
    val distance: Float = 3.4f,
    val fovDeg: Float = 45f,
    val nearPlane: Float = 0.05f,
    val farPlane: Float = 120f,
    val orthoHalfHeight: Float = 1.6f,
    val mode: Dxr3DCameraMode = Dxr3DCameraMode.PERSPECTIVE,
    val behavior: Dxr3DCameraBehavior = Dxr3DCameraBehavior.ORBIT,
) {
    fun eyePosition(): Vec3 {
        val yaw = yawDeg * (PI / 180.0)
        val pitch = pitchDeg.coerceIn(-85f, 85f) * (PI / 180.0)
        val d = distance.coerceIn(0.4f, 30f)
        val cx = (d * cos(pitch) * sin(yaw)).toFloat()
        val cy = (d * sin(pitch)).toFloat()
        val cz = (d * cos(pitch) * cos(yaw)).toFloat()
        return Vec3(targetX + cx, targetY + cy, targetZ + cz)
    }

    fun targetPosition(): Vec3 = Vec3(targetX, targetY, targetZ)

    /** Approximate 35mm full-frame equivalent focal length from vertical FOV (24mm sensor height). */
    fun equivalentFocalLengthMm(): Float {
        val rad = fovDeg.coerceIn(15f, 110f) * (PI / 180.0)
        return (12.0 / tan(rad * 0.5)).toFloat()
    }

    fun viewMatrix(): Mat4 = Mat4.lookAt(eyePosition(), targetPosition(), Vec3.UP)

    fun projectionMatrix(aspect: Float): Mat4 = when (mode) {
        Dxr3DCameraMode.PERSPECTIVE -> Mat4.perspective(fovDeg.coerceIn(15f, 110f), aspect, nearPlane, farPlane)
        Dxr3DCameraMode.ORTHOGRAPHIC -> {
            val h = orthoHalfHeight.coerceIn(0.25f, 20f)
            val w = h * aspect.coerceAtLeast(0.1f)
            Mat4.ortho(-w, w, -h, h, nearPlane, farPlane)
        }
    }

    fun withPreset(preset: Dxr3DCameraPreset): Dxr3DCamera = copy(
        yawDeg = preset.yawDeg,
        pitchDeg = preset.pitchDeg,
        distance = preset.distance,
        targetY = preset.targetY,
        fovDeg = preset.fovDeg,
    )
}

@JsonClass(generateAdapter = true)
data class Dxr3DLight(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: Dxr3DLightType = Dxr3DLightType.DIRECTIONAL,
    val colorHex: Long = 0xFFFFFFFF,
    val intensity: Float = 85_000f, // lux for directional, candela/lumen scaled for point/spot
    val posX: Float = 2.5f,
    val posY: Float = 4.5f,
    val posZ: Float = 3.5f,
    val dirX: Float = -0.45f,
    val dirY: Float = -0.78f,
    val dirZ: Float = -0.42f,
    val spotInnerConeDeg: Float = 20f,
    val spotOuterConeDeg: Float = 36f,
    val falloffRadius: Float = 14f,
    val castShadows: Boolean = true,
    val enabled: Boolean = true,
) {
    companion object {
        fun defaultLights(): List<Dxr3DLight> = listOf(
            Dxr3DLight(
                id = "light_key",
                name = "Key Sun",
                type = Dxr3DLightType.DIRECTIONAL,
                colorHex = 0xFFFFF4E6,
                intensity = 95_000f,
                posX = 3f,
                posY = 5f,
                posZ = 4f,
                dirX = -0.48f,
                dirY = -0.75f,
                dirZ = -0.45f,
                castShadows = true,
                enabled = true,
            ),
            Dxr3DLight(
                id = "light_rim",
                name = "Cyan Rim",
                type = Dxr3DLightType.SPOT,
                colorHex = 0xFF33D4FF,
                intensity = 45_000f,
                posX = -2.8f,
                posY = 2.6f,
                posZ = -2.4f,
                dirX = 0.62f,
                dirY = -0.35f,
                dirZ = 0.70f,
                castShadows = false,
                enabled = true,
            ),
            Dxr3DLight(
                id = "light_fill",
                name = "Magenta Fill",
                type = Dxr3DLightType.POINT,
                colorHex = 0xFFFF4DA6,
                intensity = 22_000f,
                posX = 2.2f,
                posY = 1.6f,
                posZ = 2.4f,
                castShadows = false,
                enabled = true,
            ),
        )
    }
}

@JsonClass(generateAdapter = true)
data class Dxr3DEnvironment(
    val ambientIntensity: Float = 26_000f,
    val skyColorHex: Long = 0xFF141826,
    val groundColorHex: Long = 0xFF0A0A10,
    val exposure: Float = 0f, // EV stops relative to camera defaults
    val shadowsEnabled: Boolean = true,
    val gridVisible: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class Dxr3DMaterialOverride(
    val materialName: String,
    val materialIndex: Int = 0,
    val baseColorHex: Long = 0xFFE6E6F0,
    val metallic: Float = 0.1f,
    val roughness: Float = 0.55f,
    val opacity: Float = 1.0f,
    val emissiveColorHex: Long = 0xFF000000,
    val emissiveStrength: Float = 0f,
    val overrideBaseColorTexturePath: String? = null,
)

@JsonClass(generateAdapter = true)
data class Dxr3DNodeInfo(
    val index: Int,
    val name: String,
    val parentIndex: Int? = null,
    val translation: Vec3 = Vec3.ZERO,
    val rotationDeg: Vec3 = Vec3.ZERO,
    val scale: Vec3 = Vec3.ONE,
    val meshIndex: Int? = null,
    val skinIndex: Int? = null,
    val mappedBone: HumanoidBone? = null,
)

@JsonClass(generateAdapter = true)
data class Dxr3DSceneObject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val assetId: String? = null,
    val localFilePath: String? = null,
    val format: Model3DFormat = Model3DFormat.GLB,
    val isBuiltInMannequin: Boolean = false,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val posZ: Float = 0f,
    val rotXDeg: Float = 0f,
    val rotYDeg: Float = 0f,
    val rotZDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val scaleZ: Float = 1f,
    val isVisible: Boolean = true,
    val isLocked: Boolean = false,
    val nodes: List<Dxr3DNodeInfo> = emptyList(),
    val materialOverrides: List<Dxr3DMaterialOverride> = emptyList(),
    val boneNames: List<String> = emptyList(),
    val morphTargetNames: List<String> = emptyList(),
    val importedClipNames: List<String> = emptyList(),
    val vertexCount: Int = 0,
    val meshCount: Int = 0,
    val hasSkinning: Boolean = false,
    val hasInverseBindMatrices: Boolean = false,
    val skeletonPose: SkeletonPose = SkeletonPose(),
    val facialState: FacialAnimationState3D = FacialAnimationState3D(),
    val activeImportedClipIndex: Int? = null,
    val warnings: List<String> = emptyList(),
) {
    fun worldMatrix(): Mat4 = Mat4.trsEulerDeg(
        translation = Vec3(posX, posY, posZ),
        rotDeg = Vec3(rotXDeg, rotYDeg, rotZDeg),
        scale = Vec3(scaleX, scaleY, scaleZ),
    )

    val hasImportedMorphTargets: Boolean
        get() = morphTargetNames.isNotEmpty()
}

@JsonClass(generateAdapter = true)
data class Dxr3DScene(
    val objects: List<Dxr3DSceneObject> = emptyList(),
    val selectedObjectId: String? = null,
    val selectedBone: HumanoidBone = HumanoidBone.HEAD,
    val camera: Dxr3DCamera = Dxr3DCamera(),
    val lights: List<Dxr3DLight> = Dxr3DLight.defaultLights(),
    val environment: Dxr3DEnvironment = Dxr3DEnvironment(),
    val clips: List<DxrAnimationClip> = emptyList(),
    val activeClipId: String? = null,
    val qualityPreset: Dxr3DQualityPreset = Dxr3DQualityPreset.BALANCED,
    val showBoneOverlay: Boolean = true,
    val boneMappingConfig: Map<String, String> = emptyMap(),
) {
    val selectedObject: Dxr3DSceneObject?
        get() = objects.firstOrNull { it.id == selectedObjectId } ?: objects.firstOrNull()

    val activeClip: DxrAnimationClip?
        get() = clips.firstOrNull { it.id == activeClipId }
}
