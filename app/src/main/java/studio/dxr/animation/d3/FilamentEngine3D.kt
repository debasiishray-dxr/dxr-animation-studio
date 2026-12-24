package studio.dxr.animation.d3

import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.Camera
import com.google.android.filament.Colors
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.dxr.animation.core.WorkspaceMode
import studio.dxr.animation.rendering.GlbModelDescriptor
import studio.dxr.animation.rendering.Renderer3D
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class FilamentTelemetry(
    val fps: Float = 0f,
    val frameTimeMs: Float = 0f,
    val renderWidthPx: Int = 0,
    val renderHeightPx: Int = 0,
    val loadedObjectCount: Int = 0,
    val totalVertices: Int = 0,
    val backendStatus: String = "Initializing…",
    val isReady: Boolean = false,
    val lastError: String? = null,
)

/**
 * Real-time Google Filament PBR 3D rendering engine implementing [Renderer3D].
 *
 * Manages native Filament lifecycle cleanly, loads real GLB/glTF 2.0 assets off the main thread,
 * updates node/bone transforms, morph-target weights, PBR materials & textures, directional/point/spot
 * lights, shadows, perspective/orthographic camera, and adaptive resolution scaling.
 */
class FilamentEngine3D : Renderer3D {

    override val mode: WorkspaceMode = WorkspaceMode.MODE_3D
    override val evaluatedEngineName: String = "Google Filament 1.82.0"

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var swapChain: SwapChain? = null
    private var uiHelper: UiHelper? = null
    private var materialProvider: UbershaderProvider? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var indirectLight: IndirectLight? = null
    private var skybox: Skybox? = null
    private var floorAsset: FilamentAsset? = null

    private val loadedAssets = linkedMapOf<String, LoadedObjectHandle>()
    private val lightEntities = mutableListOf<Int>()
    private val textureCache = mutableMapOf<String, Texture>()
    private var lastLightHash: Int = 0
    private var lastEnvHash: Int = 0
    private var currentQuality: Dxr3DQualityPreset = Dxr3DQualityPreset.BALANCED
    private var viewportW: Int = 1
    private var viewportH: Int = 1
    private var lastFrameNano: Long = 0L
    private var smoothedFps: Float = 0f
    private var lastErrorMessage: String? = null
    private var initAttempted: Boolean = false
    private var ready: Boolean = false

    private data class LoadedObjectHandle(
        val filePath: String,
        val asset: FilamentAsset,
        val boneEntityMap: Map<HumanoidBone, Int>,
        val baseLocalTransforms: Map<Int, FloatArray>,
        val appliedMaterialHashes: MutableMap<Int, Int> = mutableMapOf(),
        val morphTargetNames: List<String>,
        val vertexCount: Int,
        val isBuiltInMannequin: Boolean,
    )

    override val isBackendReady: Boolean
        get() = ready && engine != null && swapChain != null

    fun attachSurface(
        surfaceView: SurfaceView,
        onTelemetry: (FilamentTelemetry) -> Unit = {},
    ) {
        if (!initAttempted) {
            initAttempted = true
            try {
                Utils.init()
                val eng = Engine.create()
                val rend = eng.createRenderer()
                val scn = eng.createScene()
                val vw = eng.createView()
                val camEnt = EntityManager.get().create()
                val cam = eng.createCamera(camEnt)
                val provider = UbershaderProvider(eng)
                val loader = AssetLoader(eng, provider, EntityManager.get())
                val resLoader = ResourceLoader(eng)

                vw.scene = scn
                vw.camera = cam
                vw.isShadowingEnabled = true
                vw.antiAliasing = View.AntiAliasing.FXAA

                // Procedural studio 3-band spherical harmonics environment lighting (zero external KTX needed)
                val sh = floatArrayOf(
                    0.55f, 0.57f, 0.65f,
                    0.08f, 0.10f, 0.14f,
                    0.02f, 0.03f, 0.06f,
                    -0.06f, -0.02f, 0.04f,
                    0.04f, 0.04f, 0.05f,
                    0.01f, 0.02f, 0.04f,
                    0.05f, 0.02f, 0.01f,
                    0.03f, 0.02f, 0.02f,
                    0.02f, 0.02f, 0.03f,
                )
                val ibl = IndirectLight.Builder()
                    .irradiance(3, sh)
                    .intensity(26_000f)
                    .build(eng)
                scn.indirectLight = ibl

                val sb = Skybox.Builder()
                    .color(0.05f, 0.06f, 0.10f, 1.0f)
                    .build(eng)
                scn.skybox = sb

                engine = eng
                renderer = rend
                scene = scn
                view = vw
                camera = cam
                cameraEntity = camEnt
                materialProvider = provider
                assetLoader = loader
                resourceLoader = resLoader
                indirectLight = ibl
                skybox = sb

                createStudioFloor(loader, resLoader, scn)
                ready = true
                lastErrorMessage = null
            } catch (t: Throwable) {
                ready = false
                lastErrorMessage = t.message ?: t::class.simpleName ?: "Filament initialization failed"
                onTelemetry(currentTelemetry())
                return
            }
        }

        val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
        helper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                val eng = engine ?: return
                swapChain?.let { eng.destroySwapChain(it) }
                swapChain = eng.createSwapChain(surface)
                onTelemetry(currentTelemetry())
            }

            override fun onDetachedFromSurface() {
                val eng = engine ?: return
                swapChain?.let {
                    eng.destroySwapChain(it)
                    swapChain = null
                }
            }

            override fun onResized(width: Int, height: Int) {
                resize(width, height)
                onTelemetry(currentTelemetry())
            }
        }
        helper.attachTo(surfaceView)
        uiHelper = helper
    }

    private fun createStudioFloor(loader: AssetLoader, resLoader: ResourceLoader, scn: Scene) {
        runCatching {
            val floorBytes = buildFloorGlbBytes()
            val buf = ByteBuffer.allocateDirect(floorBytes.size).apply {
                put(floorBytes)
                flip()
            }
            val asset = loader.createAsset(buf) ?: return
            resLoader.loadResources(asset)
            asset.releaseSourceData()
            scn.addEntities(asset.entities)
            floorAsset = asset
        }
    }

    override fun initialize(widthPx: Int, heightPx: Int) {
        resize(widthPx, heightPx)
    }

    override fun resize(widthPx: Int, heightPx: Int) {
        viewportW = widthPx.coerceAtLeast(1)
        viewportH = heightPx.coerceAtLeast(1)
        val scale = currentQuality.resolutionScale
        val rw = (viewportW * scale).toInt().coerceAtLeast(1)
        val rh = (viewportH * scale).toInt().coerceAtLeast(1)
        view?.viewport = Viewport(0, 0, viewportW, viewportH)
        uiHelper?.setDesiredSize(rw, rh)
    }

    override suspend fun loadGlbModel(model: GlbModelDescriptor): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val path = model.uriString.removePrefix("file://")
            val file = File(path)
            if (!file.exists()) error("Model file missing: $path")
            val bytes = file.readBytes()
            GlbGltfParser.parse(model.name, bytes).getOrThrow()
            Unit
        }
    }

    override fun setLightingRig(presetName: String) {
        val lights = when (presetName.lowercase()) {
            "dramatic" -> listOf(
                Dxr3DLight(name = "Key", type = Dxr3DLightType.DIRECTIONAL, colorHex = 0xFFFFD8B0, intensity = 120_000f),
                Dxr3DLight(name = "Rim", type = Dxr3DLightType.SPOT, colorHex = 0xFF00E5FF, intensity = 70_000f, posX = -2.5f, posY = 2.8f, posZ = -2.2f),
            )
            else -> Dxr3DLight.defaultLights()
        }
        applyLights(lights, Dxr3DEnvironment())
    }

    override fun setCameraPose(yawDeg: Float, pitchDeg: Float, distance: Float) {
        applyCamera(Dxr3DCamera(yawDeg = yawDeg, pitchDeg = pitchDeg, distance = distance))
    }

    /**
     * Synchronizes the full [Dxr3DScene] and evaluated frame state into native Filament entities.
     */
    fun syncAndRender(
        sceneState: Dxr3DScene,
        evaluatedFrame: Evaluated3DFrame,
        frameTimeNano: Long,
        onTelemetry: (FilamentTelemetry) -> Unit,
    ) {
        val eng = engine ?: return
        val rend = renderer ?: return
        val vw = view ?: return
        val sc = swapChain ?: return
        val scn = scene ?: return

        // Quality / resolution scaling
        if (currentQuality != sceneState.qualityPreset) {
            currentQuality = sceneState.qualityPreset
            vw.antiAliasing = if (currentQuality.antiAliasingEnabled) View.AntiAliasing.FXAA else View.AntiAliasing.NONE
            resize(viewportW, viewportH)
        }

        // Remove deleted objects from Filament Scene
        val activeIds = sceneState.objects.map { it.id }.toSet()
        val removed = loadedAssets.keys.filterNot { it in activeIds }
        for (id in removed) {
            loadedAssets.remove(id)?.let { handle ->
                scn.removeEntities(handle.asset.entities)
                assetLoader?.destroyAsset(handle.asset)
            }
        }

        // Ensure floor visibility matches environment setting
        floorAsset?.let { floor ->
            if (sceneState.environment.gridVisible) {
                scn.addEntities(floor.entities)
            } else {
                scn.removeEntities(floor.entities)
            }
        }

        // Sync loaded objects & load new GLB/glTF files on demand
        for (obj in sceneState.objects) {
            val path = obj.localFilePath ?: continue
            var handle = loadedAssets[obj.id]
            if (handle == null || handle.filePath != path) {
                handle?.let { old ->
                    scn.removeEntities(old.asset.entities)
                    assetLoader?.destroyAsset(old.asset)
                }
                handle = loadObjectIntoFilament(obj, path, eng, scn)
                if (handle != null) loadedAssets[obj.id] = handle
            }
            if (handle != null) {
                applyObjectState(eng, scn, obj, handle, sceneState, evaluatedFrame, frameTimeNano)
            }
        }

        // Sync environment & lights when changed
        val envHash = sceneState.environment.hashCode()
        val lightHash = sceneState.lights.hashCode() xor envHash
        if (lightHash != lastLightHash) {
            applyLights(sceneState.lights, sceneState.environment)
            lastLightHash = lightHash
        }
        if (envHash != lastEnvHash) {
            applyEnvironment(eng, scn, sceneState.environment)
            lastEnvHash = envHash
        }

        // Sync camera
        applyCamera(evaluatedFrame.camera)

        // Render frame
        if (rend.beginFrame(sc, frameTimeNano)) {
            rend.render(vw)
            rend.endFrame()
        }

        // FPS telemetry
        if (lastFrameNano != 0L && frameTimeNano > lastFrameNano) {
            val dtMs = (frameTimeNano - lastFrameNano) / 1_000_000f
            val instFps = if (dtMs > 0.1f) (1000f / dtMs) else 0f
            smoothedFps = if (smoothedFps == 0f) instFps else (smoothedFps * 0.85f + instFps * 0.15f)
            if (frameTimeNano % 5L == 0L || smoothedFps < 1f) {
                onTelemetry(currentTelemetry(dtMs))
            }
        }
        lastFrameNano = frameTimeNano
    }

    override fun renderFrame(frameIndex: Int) {
        val rend = renderer ?: return
        val vw = view ?: return
        val sc = swapChain ?: return
        val now = System.nanoTime()
        if (rend.beginFrame(sc, now)) {
            rend.render(vw)
            rend.endFrame()
        }
    }

    private fun loadObjectIntoFilament(
        obj: Dxr3DSceneObject,
        path: String,
        eng: Engine,
        scn: Scene,
    ): LoadedObjectHandle? {
        val loader = assetLoader ?: return null
        val resLoader = resourceLoader ?: return null
        return runCatching {
            val file = File(path)
            if (!file.exists()) return null
            val bytes = file.readBytes()
            val buf = ByteBuffer.allocateDirect(bytes.size).apply {
                put(bytes)
                flip()
            }
            val asset = loader.createAsset(buf) ?: error("Filament AssetLoader rejected \"$path\"")
            // Support external textures located adjacent to .gltf files
            for (uri in asset.resourceUris) {
                val resFile = File(file.parentFile, uri)
                if (resFile.exists()) {
                    val resBytes = resFile.readBytes()
                    val resBuf = ByteBuffer.allocateDirect(resBytes.size).apply { put(resBytes); flip() }
                    resLoader.addResourceData(uri, resBuf)
                }
            }
            resLoader.loadResources(asset)
            asset.releaseSourceData()
            scn.addEntities(asset.entities)

            val tm = eng.transformManager
            val baseTransforms = mutableMapOf<Int, FloatArray>()
            val boneMap = mutableMapOf<HumanoidBone, Int>()
            for (entity in asset.entities) {
                val name = asset.getName(entity) ?: continue
                val bone = DxrHumanoidRig.matchHumanoidBone(name)
                if (bone != null && bone !in boneMap) {
                    boneMap[bone] = entity
                }
                val inst = tm.getInstance(entity)
                if (inst != 0) {
                    val arr = FloatArray(16)
                    tm.getTransform(inst, arr)
                    baseTransforms[entity] = arr
                }
            }
            val morphNames = asset.entities.flatMap { e ->
                runCatching { asset.getMorphTargetNames(e).toList() }.getOrDefault(emptyList())
            }.distinct()

            LoadedObjectHandle(
                filePath = path,
                asset = asset,
                boneEntityMap = boneMap,
                baseLocalTransforms = baseTransforms,
                morphTargetNames = morphNames.ifEmpty { obj.morphTargetNames },
                vertexCount = obj.vertexCount,
                isBuiltInMannequin = obj.isBuiltInMannequin,
            )
        }.onFailure { err ->
            lastErrorMessage = err.message ?: "Failed to load ${obj.name} in Filament"
        }.getOrNull()
    }

    private fun applyObjectState(
        eng: Engine,
        scn: Scene,
        obj: Dxr3DSceneObject,
        handle: LoadedObjectHandle,
        sceneState: Dxr3DScene,
        evaluatedFrame: Evaluated3DFrame,
        frameTimeNano: Long,
    ) {
        if (!obj.isVisible) {
            scn.removeEntities(handle.asset.entities)
            return
        }
        scn.addEntities(handle.asset.entities)

        val tm = eng.transformManager
        val rootInst = tm.getInstance(handle.asset.root)
        if (rootInst != 0) {
            tm.setTransform(rootInst, obj.worldMatrix().m)
        }

        // Play imported glTF animation clip when explicitly selected
        val importedIdx = obj.activeImportedClipIndex
        val animator = handle.asset.instance.animator
        if (importedIdx != null && importedIdx in 0 until animator.animationCount) {
            val dur = animator.getAnimationDuration(importedIdx).coerceAtLeast(0.01f)
            val tSec = ((frameTimeNano / 1_000_000_000.0) % dur.toDouble()).toFloat()
            animator.applyAnimation(importedIdx, tSec)
            animator.updateBoneMatrices()
        } else {
            // Apply live DXR skeleton pose directly to actual Filament bone/node transforms
            val poseToApply = if (obj.id == sceneState.selectedObject?.id) evaluatedFrame.pose else obj.skeletonPose
            for ((bone, entity) in handle.boneEntityMap) {
                val inst = tm.getInstance(entity)
                if (inst == 0) continue
                val base = handle.baseLocalTransforms[entity] ?: continue
                val bt = poseToApply.transformFor(bone)
                val delta = Mat4.trsEulerDeg(bt.position(), bt.rotationDeg(), bt.scale())
                val combined = Mat4(base) * delta
                tm.setTransform(inst, combined.m)
            }
            if (handle.boneEntityMap.isNotEmpty()) {
                animator.updateBoneMatrices()
            }
        }

        // Apply real morph target weights when imported blendshapes exist
        val facialToApply = if (obj.id == sceneState.selectedObject?.id) evaluatedFrame.facialState else obj.facialState
        if (handle.morphTargetNames.isNotEmpty()) {
            val weights = DxrFacialController.computeMorphWeightArray(facialToApply, handle.morphTargetNames)
            val rm = eng.renderableManager
            for (entity in handle.asset.entities) {
                val ri = rm.getInstance(entity)
                if (ri != 0 && rm.getMorphTargetCount(ri) > 0) {
                    val count = rm.getMorphTargetCount(ri)
                    val slice = if (weights.size >= count) weights.copyOf(count) else weights + FloatArray(count - weights.size)
                    runCatching { rm.setMorphWeights(ri, slice, 0) }
                }
            }
        }

        // Apply live PBR material overrides
        val rm = eng.renderableManager
        for (entity in handle.asset.entities) {
            val ri = rm.getInstance(entity)
            if (ri == 0) continue
            val primCount = rm.getPrimitiveCount(ri)
            for (p in 0 until primCount) {
                val matInst = rm.getMaterialInstanceAt(ri, p)
                val override = obj.materialOverrides.firstOrNull { it.materialName == matInst.name }
                    ?: obj.materialOverrides.getOrNull(p)
                    ?: continue
                val hash = override.hashCode()
                val key = entity * 31 + p
                if (handle.appliedMaterialHashes[key] == hash) continue
                runCatching {
                    val c = override.baseColorHex
                    val r = Color.red(c.toInt()) / 255f
                    val g = Color.green(c.toInt()) / 255f
                    val b = Color.blue(c.toInt()) / 255f
                    matInst.setParameter("baseColorFactor", r, g, b, override.opacity.coerceIn(0f, 1f))
                }
                runCatching { matInst.setParameter("metallicFactor", override.metallic.coerceIn(0f, 1f)) }
                runCatching { matInst.setParameter("roughnessFactor", override.roughness.coerceIn(0.04f, 1f)) }
                runCatching {
                    val e = override.emissiveColorHex.toInt()
                    val s = override.emissiveStrength.coerceIn(0f, 4f)
                    matInst.setParameter(
                        "emissiveFactor",
                        (Color.red(e) / 255f) * s,
                        (Color.green(e) / 255f) * s,
                        (Color.blue(e) / 255f) * s,
                    )
                }
                override.overrideBaseColorTexturePath?.let { texPath ->
                    val tex = getOrLoadTexture(eng, texPath)
                    if (tex != null) {
                        runCatching {
                            matInst.setParameter("baseColorMap", tex, com.google.android.filament.TextureSampler())
                        }
                    }
                }
                handle.appliedMaterialHashes[key] = hash
            }
        }
    }

    private fun getOrLoadTexture(eng: Engine, path: String): Texture? {
        textureCache[path]?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
            val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
            val tex = Texture.Builder()
                .width(bmp.width)
                .height(bmp.height)
                .levels(1)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .format(Texture.InternalFormat.SRGB8_A8)
                .build(eng)
            TextureHelper.setBitmap(eng, tex, 0, bmp)
            bmp.recycle()
            textureCache[path] = tex
            tex
        }.getOrNull()
    }

    private fun applyLights(lights: List<Dxr3DLight>, env: Dxr3DEnvironment) {
        val eng = engine ?: return
        val scn = scene ?: return
        for (entity in lightEntities) {
            scn.remove(entity)
            eng.destroyEntity(entity)
            EntityManager.get().destroy(entity)
        }
        lightEntities.clear()

        for (light in lights) {
            if (!light.enabled) continue
            val entity = EntityManager.get().create()
            val c = light.colorHex.toInt()
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            val linear = Colors.toLinear(Colors.RgbType.SRGB, r, g, b, FloatArray(3))
            val lmType = when (light.type) {
                Dxr3DLightType.DIRECTIONAL -> LightManager.Type.DIRECTIONAL
                Dxr3DLightType.POINT -> LightManager.Type.POINT
                Dxr3DLightType.SPOT -> LightManager.Type.SPOT
            }
            val builder = LightManager.Builder(lmType)
                .color(linear[0], linear[1], linear[2])
                .intensity(light.intensity.coerceAtLeast(100f))
                .position(light.posX, light.posY, light.posZ)
                .direction(light.dirX, light.dirY, light.dirZ)
                .castShadows(env.shadowsEnabled && light.castShadows)
            if (light.type == Dxr3DLightType.POINT || light.type == Dxr3DLightType.SPOT) {
                builder.falloff(light.falloffRadius.coerceAtLeast(1f))
            }
            if (light.type == Dxr3DLightType.SPOT) {
                val inner = (light.spotInnerConeDeg * (PI / 180.0)).toFloat()
                val outer = (light.spotOuterConeDeg.coerceAtLeast(light.spotInnerConeDeg + 1f) * (PI / 180.0)).toFloat()
                builder.spotLightCone(inner, outer)
            }
            builder.build(eng, entity)
            scn.addEntity(entity)
            lightEntities.add(entity)
        }
    }

    private var transparentBackgroundEnabled: Boolean = false

    fun setTransparentBackground(enabled: Boolean) {
        transparentBackgroundEnabled = enabled
        val vw = view ?: return
        val scn = scene ?: return
        val rend = renderer ?: return
        if (enabled) {
            vw.blendMode = View.BlendMode.TRANSLUCENT
            scn.skybox = null
            val opts = rend.clearOptions
            opts.clear = true
            opts.clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
            rend.clearOptions = opts
        } else {
            vw.blendMode = View.BlendMode.OPAQUE
            scn.skybox = skybox
            val opts = rend.clearOptions
            opts.clear = true
            opts.clearColor = doubleArrayOf(0.05, 0.06, 0.10, 1.0)
            rend.clearOptions = opts
        }
    }

    private fun applyEnvironment(eng: Engine, scn: Scene, env: Dxr3DEnvironment) {
        view?.isShadowingEnabled = env.shadowsEnabled
        indirectLight?.intensity = env.ambientIntensity.coerceAtLeast(1_000f)
        skybox?.let { scn.skybox = null; eng.destroySkybox(it) }
        val c = env.skyColorHex.toInt()
        val sb = Skybox.Builder()
            .color(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, 1f)
            .build(eng)
        skybox = sb
        if (!transparentBackgroundEnabled) {
            scn.skybox = sb
        }
        setTransparentBackground(transparentBackgroundEnabled)
        camera?.setExposure(16f, 1f / 125f, 100f * Math.pow(2.0, env.exposure.toDouble()).toFloat())
    }

    private fun applyCamera(camState: Dxr3DCamera) {
        val cam = camera ?: return
        val aspect = (viewportW.toFloat() / viewportH.toFloat().coerceAtLeast(1f)).coerceAtLeast(0.1f)
        when (camState.mode) {
            Dxr3DCameraMode.PERSPECTIVE -> cam.setProjection(
                camState.fovDeg.toDouble().coerceIn(15.0, 110.0),
                aspect.toDouble(),
                camState.nearPlane.toDouble(),
                camState.farPlane.toDouble(),
                Camera.Fov.VERTICAL,
            )
            Dxr3DCameraMode.ORTHOGRAPHIC -> {
                val h = camState.orthoHalfHeight.toDouble().coerceIn(0.25, 20.0)
                val w = h * aspect
                cam.setProjection(Camera.Projection.ORTHO, -w, w, -h, h, camState.nearPlane.toDouble(), camState.farPlane.toDouble())
            }
        }
        val eye = camState.eyePosition()
        val target = camState.targetPosition()
        cam.lookAt(
            eye.x.toDouble(), eye.y.toDouble(), eye.z.toDouble(),
            target.x.toDouble(), target.y.toDouble(), target.z.toDouble(),
            0.0, 1.0, 0.0,
        )
    }

    fun currentTelemetry(frameTimeMs: Float = 0f): FilamentTelemetry = FilamentTelemetry(
        fps = smoothedFps,
        frameTimeMs = frameTimeMs,
        renderWidthPx = (viewportW * currentQuality.resolutionScale).toInt(),
        renderHeightPx = (viewportH * currentQuality.resolutionScale).toInt(),
        loadedObjectCount = loadedAssets.size,
        totalVertices = loadedAssets.values.sumOf { it.vertexCount },
        backendStatus = when {
            isBackendReady -> "Filament PBR Active"
            lastErrorMessage != null -> "Unavailable: $lastErrorMessage"
            else -> "Waiting for GL surface"
        },
        isReady = isBackendReady,
        lastError = lastErrorMessage,
    )

    override fun release() {
        val eng = engine ?: run {
            uiHelper?.detach()
            uiHelper = null
            return
        }
        val scn = scene
        loadedAssets.values.forEach { h ->
            scn?.removeEntities(h.asset.entities)
            assetLoader?.destroyAsset(h.asset)
        }
        loadedAssets.clear()
        floorAsset?.let { floor ->
            scn?.removeEntities(floor.entities)
            assetLoader?.destroyAsset(floor)
            floorAsset = null
        }
        textureCache.values.forEach { eng.destroyTexture(it) }
        textureCache.clear()
        lightEntities.forEach { ent ->
            scn?.remove(ent)
            eng.destroyEntity(ent)
            EntityManager.get().destroy(ent)
        }
        lightEntities.clear()
        indirectLight?.let { eng.destroyIndirectLight(it); indirectLight = null }
        skybox?.let { eng.destroySkybox(it); skybox = null }
        resourceLoader?.destroy(); resourceLoader = null
        assetLoader?.destroy(); assetLoader = null
        materialProvider?.destroyMaterials()
        materialProvider?.destroy(); materialProvider = null
        swapChain?.let { eng.destroySwapChain(it); swapChain = null }
        uiHelper?.detach(); uiHelper = null
        view?.let { eng.destroyView(it); view = null }
        renderer?.let { eng.destroyRenderer(it); renderer = null }
        scene?.let { eng.destroyScene(it); scene = null }
        if (cameraEntity != 0) {
            eng.destroyCameraComponent(cameraEntity)
            EntityManager.get().destroy(cameraEntity)
            cameraEntity = 0
            camera = null
        }
        eng.destroy()
        engine = null
        ready = false
    }

    /**
     * Generates a minimal valid GLB v2 studio ground plane (8m × 8m) so Filament casts real
     * shadows underneath characters without requiring external compiled `.mat` files.
     */
    private fun buildFloorGlbBytes(): ByteArray {
        val s = 4.5f
        val positions = floatArrayOf(-s, 0f, s, s, 0f, s, s, 0f, -s, -s, 0f, -s)
        val normals = floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f)
        val indices = shortArrayOf(0, 1, 2, 0, 2, 3)

        val bin = ByteArrayOutputStream()
        val pBuf = ByteBuffer.allocate(positions.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { positions.forEach(::putFloat) }
        bin.write(pBuf.array())
        val nBuf = ByteBuffer.allocate(normals.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { normals.forEach(::putFloat) }
        bin.write(nBuf.array())
        val iBuf = ByteBuffer.allocate(indices.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { indices.forEach(::putShort) }
        bin.write(iBuf.array())
        while (bin.size() % 4 != 0) bin.write(0)
        val binBytes = bin.toByteArray()

        val json = """{"asset":{"version":"2.0","generator":"DXR Floor"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"name":"StudioFloor","mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":1},"indices":2,"material":0}]}],"materials":[{"name":"FloorDark","pbrMetallicRoughness":{"baseColorFactor":[0.08,0.09,0.13,1.0],"metallicFactor":0.15,"roughnessFactor":0.72}}],"accessors":[{"bufferView":0,"componentType":5126,"count":4,"type":"VEC3","min":[-4.5,0,-4.5],"max":[4.5,0,4.5]},{"bufferView":1,"componentType":5126,"count":4,"type":"VEC3"},{"bufferView":2,"componentType":5123,"count":6,"type":"SCALAR"}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":48,"target":34962},{"buffer":0,"byteOffset":48,"byteLength":48,"target":34962},{"buffer":0,"byteOffset":96,"byteLength":12,"target":34963}],"buffers":[{"byteLength":${binBytes.size}}]}"""
        var jBytes = json.toByteArray(Charsets.UTF_8)
        val pad = (4 - (jBytes.size % 4)) % 4
        if (pad > 0) jBytes += ByteArray(pad) { 0x20.toByte() }
        val total = 12 + 8 + jBytes.size + 8 + binBytes.size
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x46546C67); putInt(2); putInt(total)
            putInt(jBytes.size); putInt(0x4E4F534A); put(jBytes)
            putInt(binBytes.size); putInt(0x004E4942); put(binBytes)
        }.array()
    }
}
