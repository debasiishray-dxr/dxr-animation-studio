package studio.dxr.animation.animation

import com.squareup.moshi.JsonClass
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class DepthPlaneCategory(val label: String) {
    BACKGROUND("Background"),
    MIDGROUND("Midground"),
    FOREGROUND("Foreground"),
    CUSTOM("Custom"),
}

enum class DxrBlendMode(val label: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    ADD("Add"),
    OVERLAY("Overlay"),
}

enum class CameraAnimatableProperty(val label: String, val isRotation: Boolean = false) {
    POS_X("Cam X"),
    POS_Y("Cam Y"),
    ZOOM("Cam Zoom"),
    ROTATION("Cam Rot", isRotation = true),
    PERSPECTIVE_STRENGTH("Perspective"),
    PARALLAX_STRENGTH("Parallax"),
    FOCAL_DISTANCE("Focal Dist"),
}

enum class DxrCameraPreset(val label: String) {
    FRONT("Front"),
    WIDE("Wide"),
    CLOSE_UP("Close-up"),
    PORTRAIT("Portrait"),
    CINEMATIC("Cinematic"),
}

enum class DxrCameraMotionPreset(val label: String) {
    SLOW_ZOOM_IN("Slow Zoom-In"),
    SLOW_ZOOM_OUT("Slow Zoom-Out"),
    HORIZONTAL_PAN("Horizontal Pan"),
    VERTICAL_PAN("Vertical Pan"),
    PUSH_IN("Push-In"),
    PULL_OUT("Pull-Out"),
    PARALLAX_REVEAL("Parallax Reveal"),
    CINEMATIC_TRACKING("Cinematic Tracking"),
}

@JsonClass(generateAdapter = true)
data class DxrDepthPlane(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: DepthPlaneCategory = DepthPlaneCategory.CUSTOM,
    val baseDepthZ: Float = 0f, // Positive = closer to camera, Negative = farther away
    val opacity: Float = 1f,
    val isVisible: Boolean = true,
    val isLocked: Boolean = false,
    val parallaxMultiplier: Float = 1f,
    val sortOrder: Int = 0,
) {
    companion object {
        const val BACKGROUND_ID = "plane_background"
        const val MIDGROUND_ID = "plane_midground"
        const val FOREGROUND_ID = "plane_foreground"

        fun defaultPlanes(): List<DxrDepthPlane> = listOf(
            DxrDepthPlane(
                id = BACKGROUND_ID,
                name = "Background",
                category = DepthPlaneCategory.BACKGROUND,
                baseDepthZ = -500f,
                opacity = 1f,
                isVisible = true,
                isLocked = false,
                parallaxMultiplier = 0.5f,
                sortOrder = 0,
            ),
            DxrDepthPlane(
                id = MIDGROUND_ID,
                name = "Midground",
                category = DepthPlaneCategory.MIDGROUND,
                baseDepthZ = 0f,
                opacity = 1f,
                isVisible = true,
                isLocked = false,
                parallaxMultiplier = 1.0f,
                sortOrder = 1,
            ),
            DxrDepthPlane(
                id = FOREGROUND_ID,
                name = "Foreground",
                category = DepthPlaneCategory.FOREGROUND,
                baseDepthZ = 280f,
                opacity = 1f,
                isVisible = true,
                isLocked = false,
                parallaxMultiplier = 1.4f,
                sortOrder = 2,
            ),
        )
    }
}

@JsonClass(generateAdapter = true)
data class DxrCamera(
    val posX: Float = 0f,
    val posY: Float = 0f,
    val posZ: Float = 0f,
    val zoom: Float = 1f,
    val rotationDeg: Float = 0f,
    val focalDistance: Float = 1000f,
    val perspectiveStrength: Float = 0.75f,
    val parallaxStrength: Float = 0.85f,
    val manualParallaxOffsetX: Float = 0f,
    val manualParallaxOffsetY: Float = 0f,
    val scaleWithDepth: Boolean = true,
) {
    fun sanitized(): DxrCamera = copy(
        posX = posX.takeIf { it.isFinite() }?.coerceIn(-5000f, 5000f) ?: 0f,
        posY = posY.takeIf { it.isFinite() }?.coerceIn(-5000f, 5000f) ?: 0f,
        posZ = posZ.takeIf { it.isFinite() }?.coerceIn(-1200f, 700f) ?: 0f,
        zoom = zoom.takeIf { it.isFinite() }?.coerceIn(0.2f, 5f) ?: 1f,
        rotationDeg = rotationDeg.takeIf { it.isFinite() } ?: 0f,
        focalDistance = focalDistance.takeIf { it.isFinite() }?.coerceIn(250f, 4000f) ?: 1000f,
        perspectiveStrength = perspectiveStrength.takeIf { it.isFinite() }?.coerceIn(0f, 1.5f) ?: 0.75f,
        parallaxStrength = parallaxStrength.takeIf { it.isFinite() }?.coerceIn(0f, 2.5f) ?: 0.85f,
        manualParallaxOffsetX = manualParallaxOffsetX.takeIf { it.isFinite() }?.coerceIn(-1000f, 1000f) ?: 0f,
        manualParallaxOffsetY = manualParallaxOffsetY.takeIf { it.isFinite() }?.coerceIn(-1000f, 1000f) ?: 0f,
    )
}

@JsonClass(generateAdapter = true)
data class CameraKeyframe(
    val id: String = UUID.randomUUID().toString(),
    val property: CameraAnimatableProperty,
    val frame: Int,
    val value: Float,
    val interpolation: InterpolationMode = InterpolationMode.EASE_IN_OUT,
)

/**
 * Pure UI-independent 2.5D scene object model mapped from a SceneLayer + DxrDepthPlane.
 */
data class DxrSceneObject(
    val id: String,
    val name: String,
    val assetId: String?,
    val parentId: String?,
    val planeId: String,
    val posX: Float,
    val posY: Float,
    val zDepth: Float,
    val rotationDeg: Float,
    val scaleX: Float,
    val scaleY: Float,
    val pivotX: Float,
    val pivotY: Float,
    val width: Float,
    val height: Float,
    val opacity: Float,
    val isVisible: Boolean,
    val isLocked: Boolean,
    val blendMode: DxrBlendMode,
    val renderOrder: Int,
    val puppetPart: PuppetPartType?,
) {
    companion object {
        fun fromLayer(layer: SceneLayer, plane: DxrDepthPlane?): DxrSceneObject = DxrSceneObject(
            id = layer.id,
            name = layer.name,
            assetId = layer.assetId,
            parentId = layer.parentId,
            planeId = plane?.id ?: layer.planeId,
            posX = layer.posX,
            posY = layer.posY,
            zDepth = (plane?.baseDepthZ ?: 0f) + layer.depthOffset,
            rotationDeg = layer.rotationDeg,
            scaleX = layer.scaleX,
            scaleY = layer.scaleY,
            pivotX = layer.pivotX,
            pivotY = layer.pivotY,
            width = layer.width,
            height = layer.height,
            opacity = layer.opacity,
            isVisible = layer.isVisible,
            isLocked = layer.isLocked,
            blendMode = layer.blendMode,
            renderOrder = layer.zOrder,
            puppetPart = layer.puppetPart,
        )
    }
}

/**
 * Complete UI-independent 2.5D scene container.
 */
data class DxrScene(
    val depthPlanes: List<DxrDepthPlane> = DxrDepthPlane.defaultPlanes(),
    val objects: List<DxrSceneObject> = emptyList(),
    val camera: DxrCamera = DxrCamera(),
    val cameraKeyframes: List<CameraKeyframe> = emptyList(),
    val depthEnabled: Boolean = true,
)

/**
 * Resolved renderable node produced deterministically by [DxrSceneEvaluator].
 */
data class ResolvedRenderNode(
    val layer: SceneLayer,
    val sceneObject: DxrSceneObject,
    val plane: DxrDepthPlane?,
    val effectiveZ: Float,
    val perspectiveScale: Float,
    val parallaxFactor: Float,
    val parallaxOffsetX: Float,
    val parallaxOffsetY: Float,
    val effectiveOpacity: Float,
    val isVisible: Boolean,
    val localMatrix: AffineMatrix2D,
    val worldMatrix2D: AffineMatrix2D,
    val projectedMatrix: AffineMatrix2D,
    val projectedPivotX: Float,
    val projectedPivotY: Float,
)

data class EvaluatedScene25D(
    val frame: Int,
    val camera: DxrCamera,
    val depthEnabled: Boolean,
    val planes: List<DxrDepthPlane>,
    val renderNodes: List<ResolvedRenderNode>, // Sorted back-to-front deterministically
)

object DxrPerspectiveEngine {
    const val MIN_SCALE = 0.2f
    const val MAX_SCALE = 3.5f
    const val MIN_DISTANCE_RATIO = 0.28f

    /**
     * Computes deterministic perspective scale factor for an object at [objectZ]
     * given [camera]. Safe against division by zero, sign flip, NaN, and extreme Z.
     */
    fun perspectiveScale(objectZ: Float, camera: DxrCamera): Float {
        val cam = camera.sanitized()
        if (!cam.scaleWithDepth || cam.perspectiveStrength <= 0f) return 1f
        val z = objectZ.takeIf { it.isFinite() } ?: 0f
        val focal = cam.focalDistance
        val relativeZ = z - cam.posZ
        val rawDist = focal - relativeZ
        val safeDist = max(rawDist, focal * MIN_DISTANCE_RATIO)
        val rawScale = focal / safeDist
        val blended = 1f + (rawScale - 1f) * cam.perspectiveStrength
        return blended.takeIf { it.isFinite() }?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 1f
    }
}

object DxrParallaxEngine {
    const val MIN_PARALLAX_FACTOR = 0.1f
    const val MAX_PARALLAX_FACTOR = 3.0f

    /**
     * Returns depth-dependent movement multiplier relative to midground (Z = 0):
     * - Background (Z < 0) -> factor < 1.0 (slower)
     * - Midground  (Z = 0) -> factor = 1.0 (neutral reference)
     * - Foreground (Z > 0) -> factor > 1.0 (stronger)
     */
    fun parallaxFactor(
        objectZ: Float,
        planeMultiplier: Float,
        camera: DxrCamera,
    ): Float {
        val cam = camera.sanitized()
        if (cam.parallaxStrength <= 0f) return 1f
        val z = objectZ.takeIf { it.isFinite() } ?: 0f
        val pMult = planeMultiplier.takeIf { it.isFinite() }?.coerceIn(0f, 3f) ?: 1f
        val normalizedDepth = z / cam.focalDistance
        val factor = 1f + normalizedDepth * pMult * cam.parallaxStrength
        return factor.takeIf { it.isFinite() }?.coerceIn(MIN_PARALLAX_FACTOR, MAX_PARALLAX_FACTOR) ?: 1f
    }

    /**
     * Computes the extra document-space shift applied to an object due to parallax
     * when the camera pans or manual parallax offsets are set.
     *
     * Note: the camera translation matrix itself shifts every object by (-cam.posX, -cam.posY).
     * Applying (factor - 1) * (-cam.posX, -cam.posY) produces a total perceived shift of
     * factor * (-cam.posX, -cam.posY): background moves slower, foreground moves faster!
     */
    fun parallaxShift(
        objectZ: Float,
        planeMultiplier: Float,
        camera: DxrCamera,
    ): Pair<Float, Float> {
        val cam = camera.sanitized()
        val factor = parallaxFactor(objectZ, planeMultiplier, cam)
        val delta = factor - 1f
        val dx = delta * (-cam.posX) + cam.manualParallaxOffsetX * delta
        val dy = delta * (-cam.posY) + cam.manualParallaxOffsetY * delta
        val safeDx = dx.takeIf { it.isFinite() } ?: 0f
        val safeDy = dy.takeIf { it.isFinite() } ?: 0f
        return safeDx to safeDy
    }
}

object DxrCameraController {
    fun applyPreset(current: DxrCamera, preset: DxrCameraPreset): DxrCamera = when (preset) {
        DxrCameraPreset.FRONT -> DxrCamera(
            posX = 0f,
            posY = 0f,
            posZ = 0f,
            zoom = 1f,
            rotationDeg = 0f,
            focalDistance = 1000f,
            perspectiveStrength = 0.75f,
            parallaxStrength = 0.85f,
            scaleWithDepth = true,
        )
        DxrCameraPreset.WIDE -> current.copy(
            posX = 0f,
            posY = 0f,
            posZ = -220f,
            zoom = 0.78f,
            rotationDeg = 0f,
            focalDistance = 850f,
            perspectiveStrength = 1.0f,
            parallaxStrength = 1.15f,
        ).sanitized()
        DxrCameraPreset.CLOSE_UP -> current.copy(
            posX = 0f,
            posY = -60f,
            posZ = 180f,
            zoom = 1.55f,
            rotationDeg = 0f,
            focalDistance = 1000f,
            perspectiveStrength = 0.85f,
            parallaxStrength = 0.9f,
        ).sanitized()
        DxrCameraPreset.PORTRAIT -> current.copy(
            posX = 0f,
            posY = -90f,
            posZ = 100f,
            zoom = 1.32f,
            rotationDeg = 0f,
            focalDistance = 1350f,
            perspectiveStrength = 0.5f,
            parallaxStrength = 0.65f,
        ).sanitized()
        DxrCameraPreset.CINEMATIC -> current.copy(
            posX = -70f,
            posY = -20f,
            posZ = 120f,
            zoom = 1.18f,
            rotationDeg = -2.5f,
            focalDistance = 900f,
            perspectiveStrength = 1.1f,
            parallaxStrength = 1.3f,
        ).sanitized()
    }

    fun pan(camera: DxrCamera, deltaX: Float, deltaY: Float): DxrCamera =
        camera.copy(posX = camera.posX + deltaX, posY = camera.posY + deltaY).sanitized()

    fun zoomBy(camera: DxrCamera, factor: Float): DxrCamera =
        camera.copy(zoom = camera.zoom * factor.takeIf { it.isFinite() }!!).sanitized()

    fun rotateBy(camera: DxrCamera, deltaDeg: Float): DxrCamera =
        camera.copy(rotationDeg = camera.rotationDeg + deltaDeg).sanitized()

    fun reset(): DxrCamera = DxrCamera()

    fun centerScene(camera: DxrCamera): DxrCamera =
        camera.copy(posX = 0f, posY = 0f, rotationDeg = 0f).sanitized()

    fun fitScene(
        camera: DxrCamera,
        docWidth: Float,
        docHeight: Float,
        objects: List<DxrSceneObject>,
    ): DxrCamera {
        if (objects.isEmpty()) return centerScene(camera).copy(zoom = 1f)
        val cx = docWidth / 2f
        val cy = docHeight / 2f
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        objects.filter { it.isVisible }.forEach { obj ->
            val hw = abs(obj.width * obj.scaleX) / 2f
            val hh = abs(obj.height * obj.scaleY) / 2f
            minX = minOf(minX, obj.posX - hw)
            maxX = maxOf(maxX, obj.posX + hw)
            minY = minOf(minY, obj.posY - hh)
            maxY = maxOf(maxY, obj.posY + hh)
        }
        if (!minX.isFinite() || !maxX.isFinite()) return centerScene(camera).copy(zoom = 1f)
        val spanW = (maxX - minX).coerceAtLeast(100f)
        val spanH = (maxY - minY).coerceAtLeast(100f)
        val fitZoom = minOf((docWidth * 0.85f) / spanW, (docHeight * 0.85f) / spanH).coerceIn(0.35f, 2.5f)
        val targetCx = (minX + maxX) / 2f - cx
        val targetCy = (minY + maxY) / 2f - cy
        return camera.copy(posX = targetCx, posY = targetCy, zoom = fitZoom, rotationDeg = 0f).sanitized()
    }

    /**
     * Builds the camera view transform around the document center.
     */
    fun cameraMatrix(camera: DxrCamera, docWidth: Float, docHeight: Float): AffineMatrix2D {
        val cam = camera.sanitized()
        val cx = docWidth / 2f
        val cy = docHeight / 2f
        return AffineMatrix2D.translation(cx, cy) *
            AffineMatrix2D.rotationDegrees(-cam.rotationDeg) *
            AffineMatrix2D.scale(cam.zoom, cam.zoom) *
            AffineMatrix2D.translation(-cam.posX, -cam.posY) *
            AffineMatrix2D.translation(-cx, -cy)
    }

    /**
     * Generates real editable [CameraKeyframe] entries for [preset] across [startFrame]..[endFrame].
     */
    fun generateMotionPresetKeyframes(
        preset: DxrCameraMotionPreset,
        baseCamera: DxrCamera,
        startFrame: Int,
        endFrame: Int,
    ): List<CameraKeyframe> {
        val s = startFrame.coerceAtLeast(0)
        val e = max(endFrame, s + 2)
        val mid = (s + e) / 2
        val cam = baseCamera.sanitized()

        fun kf(prop: CameraAnimatableProperty, frame: Int, value: Float, mode: InterpolationMode = InterpolationMode.EASE_IN_OUT) =
            CameraKeyframe(property = prop, frame = frame, value = value, interpolation = mode)

        return when (preset) {
            DxrCameraMotionPreset.SLOW_ZOOM_IN -> listOf(
                kf(CameraAnimatableProperty.ZOOM, s, cam.zoom),
                kf(CameraAnimatableProperty.ZOOM, e, (cam.zoom * 1.35f).coerceAtMost(3.5f)),
            )
            DxrCameraMotionPreset.SLOW_ZOOM_OUT -> listOf(
                kf(CameraAnimatableProperty.ZOOM, s, (cam.zoom * 1.35f).coerceAtMost(3.5f)),
                kf(CameraAnimatableProperty.ZOOM, e, cam.zoom.coerceAtLeast(0.5f)),
            )
            DxrCameraMotionPreset.HORIZONTAL_PAN -> listOf(
                kf(CameraAnimatableProperty.POS_X, s, cam.posX - 180f),
                kf(CameraAnimatableProperty.POS_X, e, cam.posX + 180f),
            )
            DxrCameraMotionPreset.VERTICAL_PAN -> listOf(
                kf(CameraAnimatableProperty.POS_Y, s, cam.posY + 120f),
                kf(CameraAnimatableProperty.POS_Y, e, cam.posY - 120f),
            )
            DxrCameraMotionPreset.PUSH_IN -> listOf(
                kf(CameraAnimatableProperty.ZOOM, s, cam.zoom.coerceAtLeast(0.8f), InterpolationMode.EASE_IN),
                kf(CameraAnimatableProperty.ZOOM, e, (cam.zoom * 1.55f).coerceAtMost(3.5f)),
                kf(CameraAnimatableProperty.PERSPECTIVE_STRENGTH, s, 0.5f, InterpolationMode.EASE_IN),
                kf(CameraAnimatableProperty.PERSPECTIVE_STRENGTH, e, 1.15f),
            )
            DxrCameraMotionPreset.PULL_OUT -> listOf(
                kf(CameraAnimatableProperty.ZOOM, s, (cam.zoom * 1.5f).coerceAtMost(3.5f), InterpolationMode.EASE_OUT),
                kf(CameraAnimatableProperty.ZOOM, e, (cam.zoom * 0.8f).coerceAtLeast(0.45f)),
                kf(CameraAnimatableProperty.PERSPECTIVE_STRENGTH, s, 1.1f, InterpolationMode.EASE_OUT),
                kf(CameraAnimatableProperty.PERSPECTIVE_STRENGTH, e, 0.55f),
            )
            DxrCameraMotionPreset.PARALLAX_REVEAL -> listOf(
                kf(CameraAnimatableProperty.POS_X, s, -220f),
                kf(CameraAnimatableProperty.POS_X, mid, 60f),
                kf(CameraAnimatableProperty.POS_X, e, 0f),
                kf(CameraAnimatableProperty.PARALLAX_STRENGTH, s, 1.35f),
                kf(CameraAnimatableProperty.PARALLAX_STRENGTH, e, 0.9f),
            )
            DxrCameraMotionPreset.CINEMATIC_TRACKING -> listOf(
                kf(CameraAnimatableProperty.POS_X, s, -160f),
                kf(CameraAnimatableProperty.POS_X, e, 160f),
                kf(CameraAnimatableProperty.POS_Y, s, 40f),
                kf(CameraAnimatableProperty.POS_Y, mid, -30f),
                kf(CameraAnimatableProperty.POS_Y, e, 0f),
                kf(CameraAnimatableProperty.ZOOM, s, 1.0f),
                kf(CameraAnimatableProperty.ZOOM, mid, 1.22f),
                kf(CameraAnimatableProperty.ZOOM, e, 1.12f),
                kf(CameraAnimatableProperty.ROTATION, s, -2.5f),
                kf(CameraAnimatableProperty.ROTATION, e, 2.0f),
            )
        }
    }

    fun valueOfProperty(camera: DxrCamera, property: CameraAnimatableProperty): Float = when (property) {
        CameraAnimatableProperty.POS_X -> camera.posX
        CameraAnimatableProperty.POS_Y -> camera.posY
        CameraAnimatableProperty.ZOOM -> camera.zoom
        CameraAnimatableProperty.ROTATION -> camera.rotationDeg
        CameraAnimatableProperty.PERSPECTIVE_STRENGTH -> camera.perspectiveStrength
        CameraAnimatableProperty.PARALLAX_STRENGTH -> camera.parallaxStrength
        CameraAnimatableProperty.FOCAL_DISTANCE -> camera.focalDistance
    }
}

object DxrSceneEvaluator {
    /**
     * Evaluates a camera's animated state at [frame] deterministically.
     */
    fun evaluateCameraAtFrame(
        baseCamera: DxrCamera,
        cameraKeyframes: List<CameraKeyframe>,
        frame: Int,
    ): DxrCamera {
        if (cameraKeyframes.isEmpty()) return baseCamera.sanitized()
        val byProp = cameraKeyframes.groupBy { it.property }

        fun eval(prop: CameraAnimatableProperty, defaultVal: Float): Float {
            val keys = byProp[prop] ?: return defaultVal
            val mapped = keys.map {
                PropertyKeyframe(
                    id = it.id,
                    layerId = "__camera__",
                    property = AnimatableProperty.POS_X, // Unused inside evaluateProperty
                    frame = it.frame,
                    value = it.value,
                    interpolation = it.interpolation,
                )
            }
            return InterpolationMath.evaluateProperty(
                keyframes = mapped,
                frame = frame,
                defaultValue = defaultVal,
                isRotation = prop.isRotation,
            )
        }

        return baseCamera.copy(
            posX = eval(CameraAnimatableProperty.POS_X, baseCamera.posX),
            posY = eval(CameraAnimatableProperty.POS_Y, baseCamera.posY),
            zoom = eval(CameraAnimatableProperty.ZOOM, baseCamera.zoom),
            rotationDeg = eval(CameraAnimatableProperty.ROTATION, baseCamera.rotationDeg),
            perspectiveStrength = eval(CameraAnimatableProperty.PERSPECTIVE_STRENGTH, baseCamera.perspectiveStrength),
            parallaxStrength = eval(CameraAnimatableProperty.PARALLAX_STRENGTH, baseCamera.parallaxStrength),
            focalDistance = eval(CameraAnimatableProperty.FOCAL_DISTANCE, baseCamera.focalDistance),
        ).sanitized()
    }

    /**
     * Full deterministic 2.5D scene evaluation at [frame].
     * Combines layer keyframes, camera keyframes, parent-child transforms, plane depth/visibility/opacity,
     * perspective scaling, depth parallax, and back-to-front depth sorting.
     */
    fun evaluateScene(
        scene: SceneData,
        frame: Int,
        docWidth: Float,
        docHeight: Float,
    ): EvaluatedScene25D {
        val evaluatedLayers = InterpolationMath.evaluateSceneAtFrame(scene, frame)
        val evaluatedCamera = evaluateCameraAtFrame(scene.camera, scene.cameraKeyframes, frame)
        val planes = if (scene.depthPlanes.isEmpty()) DxrDepthPlane.defaultPlanes() else scene.depthPlanes
        val planeById = planes.associateBy { it.id }
        val fallbackPlane = planes.firstOrNull { it.category == DepthPlaneCategory.MIDGROUND } ?: planes.first()
        val layerById = evaluatedLayers.associateBy { it.id }
        val cx = docWidth / 2f
        val cy = docHeight / 2f

        val camMatrix = if (scene.depthEnabled) {
            DxrCameraController.cameraMatrix(evaluatedCamera, docWidth, docHeight)
        } else {
            AffineMatrix2D.IDENTITY
        }

        val nodes = evaluatedLayers.map { layer ->
            val plane = planeById[layer.planeId] ?: fallbackPlane
            val obj = DxrSceneObject.fromLayer(layer, plane)
            val localMat = Transform2DMath.localMatrix(layer)
            val worldMat2D = Transform2DMath.worldMatrix(layer, layerById)

            val planeVisible = if (scene.depthEnabled) plane.isVisible else true
            val isVisible = planeVisible && Transform2DMath.effectiveVisibility(layer, layerById)
            val planeOpacity = if (scene.depthEnabled) plane.opacity.coerceIn(0f, 1f) else 1f
            val effOpacity = (Transform2DMath.effectiveOpacity(layer, layerById) * planeOpacity).coerceIn(0f, 1f)

            val effZ = obj.zDepth
            val perspScale = if (scene.depthEnabled) {
                DxrPerspectiveEngine.perspectiveScale(effZ, evaluatedCamera)
            } else 1f
            val parFactor = if (scene.depthEnabled) {
                DxrParallaxEngine.parallaxFactor(effZ, plane.parallaxMultiplier, evaluatedCamera)
            } else 1f
            val (parDx, parDy) = if (scene.depthEnabled) {
                DxrParallaxEngine.parallaxShift(effZ, plane.parallaxMultiplier, evaluatedCamera)
            } else 0f to 0f

            // Apply perspective scaling around the document center + parallax shift, then camera transform
            val projectedMatrix = if (scene.depthEnabled) {
                val depthMatrix = AffineMatrix2D.translation(cx + parDx, cy + parDy) *
                    AffineMatrix2D.scale(perspScale, perspScale) *
                    AffineMatrix2D.translation(-cx, -cy)
                camMatrix * depthMatrix * worldMat2D
            } else {
                worldMat2D
            }

            val (pvx, pvy) = projectedMatrix.mapPoint(layer.pivotX * layer.width, layer.pivotY * layer.height)

            ResolvedRenderNode(
                layer = layer,
                sceneObject = obj,
                plane = plane,
                effectiveZ = effZ,
                perspectiveScale = perspScale,
                parallaxFactor = parFactor,
                parallaxOffsetX = parDx,
                parallaxOffsetY = parDy,
                effectiveOpacity = effOpacity,
                isVisible = isVisible,
                localMatrix = localMat,
                worldMatrix2D = worldMat2D,
                projectedMatrix = projectedMatrix,
                projectedPivotX = pvx,
                projectedPivotY = pvy,
            )
        }

        val sorted = if (scene.depthEnabled) {
            nodes.sortedWith(
                compareBy<ResolvedRenderNode> { it.effectiveZ }
                    .thenBy { it.plane?.sortOrder ?: 0 }
                    .thenBy { it.layer.zOrder }
                    .thenBy { it.layer.id },
            )
        } else {
            nodes.sortedWith(
                compareBy<ResolvedRenderNode> { it.layer.zOrder }
                    .thenBy { it.layer.name },
            )
        }

        return EvaluatedScene25D(
            frame = frame,
            camera = evaluatedCamera,
            depthEnabled = scene.depthEnabled,
            planes = planes.sortedWith(compareBy<DxrDepthPlane> { it.baseDepthZ }.thenBy { it.sortOrder }),
            renderNodes = sorted,
        )
    }

    /**
     * Hit-tests the topmost rendered node in document space using projected 2.5D matrices.
     */
    fun hitTestProjected(evaluated: EvaluatedScene25D, docX: Float, docY: Float): ResolvedRenderNode? =
        evaluated.renderNodes
            .asReversed()
            .firstOrNull { node ->
                if (!node.isVisible) return@firstOrNull false
                val inv = node.projectedMatrix.invert() ?: return@firstOrNull false
                val (lx, ly) = inv.mapPoint(docX, docY)
                lx in 0f..node.layer.width && ly in 0f..node.layer.height
            }

    /**
     * Non-destructive helper that organizes existing puppet parts across depth offsets
     * without assuming every character has identical anatomy or deleting any layers.
     */
    fun suggestCharacterDepthSeparation(layers: List<SceneLayer>, planes: List<DxrDepthPlane>): List<SceneLayer> {
        val midId = planes.firstOrNull { it.category == DepthPlaneCategory.MIDGROUND }?.id
            ?: DxrDepthPlane.MIDGROUND_ID
        val fgId = planes.firstOrNull { it.category == DepthPlaneCategory.FOREGROUND }?.id ?: midId
        return layers.map { layer ->
            when (layer.puppetPart) {
                PuppetPartType.HAIR -> layer.copy(planeId = midId, depthOffset = 48f)
                PuppetPartType.LEFT_EYE,
                PuppetPartType.RIGHT_EYE,
                PuppetPartType.EYEBROWS,
                PuppetPartType.MOUTH,
                -> layer.copy(planeId = midId, depthOffset = 32f)
                PuppetPartType.HEAD -> layer.copy(planeId = midId, depthOffset = 20f)
                PuppetPartType.NECK -> layer.copy(planeId = midId, depthOffset = 8f)
                PuppetPartType.RIGHT_UPPER_ARM,
                PuppetPartType.RIGHT_LOWER_ARM,
                PuppetPartType.RIGHT_HAND,
                -> layer.copy(planeId = midId, depthOffset = 18f)
                PuppetPartType.LEFT_UPPER_ARM,
                PuppetPartType.LEFT_LOWER_ARM,
                PuppetPartType.LEFT_HAND,
                -> layer.copy(planeId = midId, depthOffset = -18f)
                PuppetPartType.TORSO -> layer.copy(planeId = midId, depthOffset = 0f)
                PuppetPartType.LEFT_UPPER_LEG,
                PuppetPartType.LEFT_LOWER_LEG,
                PuppetPartType.LEFT_FOOT,
                -> layer.copy(planeId = midId, depthOffset = -12f)
                PuppetPartType.RIGHT_UPPER_LEG,
                PuppetPartType.RIGHT_LOWER_LEG,
                PuppetPartType.RIGHT_FOOT,
                -> layer.copy(planeId = midId, depthOffset = 10f)
                PuppetPartType.ROOT -> layer.copy(planeId = midId, depthOffset = 0f)
                null -> if (layer.planeId == fgId) layer else layer
            }
        }
    }
}
