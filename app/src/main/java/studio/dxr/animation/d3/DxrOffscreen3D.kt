package studio.dxr.animation.d3

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import com.google.android.filament.Camera
import com.google.android.filament.Colors
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.PixelBufferDescriptor
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Utils
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.TimelineMath
import studio.dxr.animation.facial.EvaluatedFacialFrame
import studio.dxr.animation.video.Offscreen3DFrameProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.pow

/**
 * Manages a real EGL 1.4 display, OpenGL ES 3.0 (fallback 2.0) context, and offscreen pbuffer surface.
 * Enforces explicit thread ownership and safe cleanup on failure or context loss.
 */
class DxrEglContextManager {
    private var display: EGLDisplay? = null
    private var config: EGLConfig? = null
    private var context: EGLContext? = null
    private var surface: EGLSurface? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var ownerThreadId: Long = -1L

    var eglVersionLabel: String = "0.0"
        private set
    var glesMajorVersion: Int = 0
        private set
    var lastError: String? = null
        private set

    val isInitialized: Boolean
        get() = isValidDisplay(display) &&
            isValidContext(context) &&
            isValidSurface(surface)

    val eglContextHandle: EGLContext?
        get() = context

    private fun isValidDisplay(d: EGLDisplay?): Boolean = d != null && d != EGL14.EGL_NO_DISPLAY
    private fun isValidContext(c: EGLContext?): Boolean = c != null && c != EGL14.EGL_NO_CONTEXT
    private fun isValidSurface(s: EGLSurface?): Boolean = s != null && s != EGL14.EGL_NO_SURFACE

    fun initialize(widthPx: Int, heightPx: Int): Result<Unit> {
        release()
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        return try {
            val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (dpy == null || dpy == EGL14.EGL_NO_DISPLAY) {
                return failInit("EGL14.eglGetDisplay returned EGL_NO_DISPLAY")
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(dpy, version, 0, version, 1)) {
                return failInit("eglInitialize failed: ${eglErrorName(EGL14.eglGetError())}")
            }
            display = dpy
            eglVersionLabel = "${version[0]}.${version[1]}"

            // Prefer OpenGL ES 3.0 (required by Filament), fallback to ES 2.0 strictly for diagnostics
            val es3Config = choosePbufferConfig(dpy, renderableType = EGL_OPENGL_ES3_BIT_KHR)
            val chosenConfig: EGLConfig
            val ctxMajor: Int
            if (es3Config != null) {
                chosenConfig = es3Config
                ctxMajor = 3
            } else {
                val es2Config = choosePbufferConfig(dpy, renderableType = EGL14.EGL_OPENGL_ES2_BIT)
                    ?: return failInit("No RGBA8888 pbuffer EGLConfig supporting ES 3.0 or ES 2.0")
                chosenConfig = es2Config
                ctxMajor = 2
            }
            config = chosenConfig

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, ctxMajor, EGL14.EGL_NONE)
            val ctx = EGL14.eglCreateContext(dpy, chosenConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
                return failInit("eglCreateContext(ES $ctxMajor) failed: ${eglErrorName(EGL14.eglGetError())}")
            }
            context = ctx
            glesMajorVersion = ctxMajor

            val pbuf = createPbuffer(dpy, chosenConfig, w, h)
                ?: return failInit("eglCreatePbufferSurface(${w}x${h}) failed: ${eglErrorName(EGL14.eglGetError())}")
            surface = pbuf
            surfaceWidth = w
            surfaceHeight = h
            ownerThreadId = Thread.currentThread().id
            lastError = null
            Result.success(Unit)
        } catch (t: Throwable) {
            release()
            lastError = t.message ?: t::class.simpleName ?: "EGL initialization threw exception"
            Result.failure(IllegalStateException(lastError, t))
        }
    }

    fun resizePbuffer(widthPx: Int, heightPx: Int): Boolean {
        val dpy = display ?: return false
        if (!isInitialized) return false
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        if (w == surfaceWidth && h == surfaceHeight) return true
        val cfg = config ?: return false
        val next = createPbuffer(dpy, cfg, w, h) ?: run {
            lastError = "eglCreatePbufferSurface resize(${w}x${h}) failed: ${eglErrorName(EGL14.eglGetError())}"
            return false
        }
        val old = surface
        surface = next
        surfaceWidth = w
        surfaceHeight = h
        if (isCurrentOnCallingThread()) {
            makeCurrent()
        }
        if (isValidSurface(old)) {
            runCatching { EGL14.eglDestroySurface(dpy, old) }
        }
        return true
    }

    fun makeCurrent(): Boolean {
        val dpy = display ?: return false
        val surf = surface ?: return false
        val ctx = context ?: return false
        if (!isInitialized) return false
        val ok = runCatching { EGL14.eglMakeCurrent(dpy, surf, surf, ctx) }.getOrDefault(false)
        if (!ok) {
            lastError = "eglMakeCurrent failed: ${eglErrorName(EGL14.eglGetError())}"
            return false
        }
        ownerThreadId = Thread.currentThread().id
        return true
    }

    fun releaseCurrent() {
        val dpy = display
        if (isValidDisplay(dpy)) {
            runCatching {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
        }
    }

    fun isCurrentOnCallingThread(): Boolean {
        val ctx = context ?: return false
        if (!isInitialized) return false
        return runCatching { EGL14.eglGetCurrentContext() == ctx && ownerThreadId == Thread.currentThread().id }
            .getOrDefault(false)
    }

    fun isContextLost(): Boolean {
        if (!isInitialized) return true
        val err = runCatching { EGL14.eglGetError() }.getOrDefault(EGL14.EGL_CONTEXT_LOST)
        return err == EGL14.EGL_CONTEXT_LOST
    }

    fun release() {
        val dpy = display
        if (isValidDisplay(dpy)) {
            runCatching {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            val surf = surface
            if (isValidSurface(surf)) {
                runCatching { EGL14.eglDestroySurface(dpy, surf) }
            }
            val ctx = context
            if (isValidContext(ctx)) {
                runCatching { EGL14.eglDestroyContext(dpy, ctx) }
            }
            runCatching { EGL14.eglTerminate(dpy) }
        }
        display = null
        config = null
        context = null
        surface = null
        surfaceWidth = 0
        surfaceHeight = 0
        ownerThreadId = -1L
    }

    private fun failInit(msg: String): Result<Unit> {
        release()
        lastError = msg
        return Result.failure(IllegalStateException(msg))
    }

    private fun choosePbufferConfig(dpy: EGLDisplay, renderableType: Int): EGLConfig? {
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, renderableType,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        val ok = EGL14.eglChooseConfig(dpy, attribs, 0, configs, 0, 1, num, 0)
        return if (ok && num[0] > 0) configs[0] else null
    }

    private fun createPbuffer(dpy: EGLDisplay, cfg: EGLConfig, w: Int, h: Int): EGLSurface? {
        val attribs = intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE)
        val surf = EGL14.eglCreatePbufferSurface(dpy, cfg, attribs, 0)
        return if (surf != null && surf != EGL14.EGL_NO_SURFACE) surf else null
    }

    companion object {
        private const val EGL_OPENGL_ES3_BIT_KHR = 0x0040

        fun eglErrorName(err: Int): String = when (err) {
            EGL14.EGL_SUCCESS -> "EGL_SUCCESS"
            EGL14.EGL_NOT_INITIALIZED -> "EGL_NOT_INITIALIZED"
            EGL14.EGL_BAD_ACCESS -> "EGL_BAD_ACCESS"
            EGL14.EGL_BAD_ALLOC -> "EGL_BAD_ALLOC"
            EGL14.EGL_BAD_ATTRIBUTE -> "EGL_BAD_ATTRIBUTE"
            EGL14.EGL_BAD_CONFIG -> "EGL_BAD_CONFIG"
            EGL14.EGL_BAD_CONTEXT -> "EGL_BAD_CONTEXT"
            EGL14.EGL_BAD_CURRENT_SURFACE -> "EGL_BAD_CURRENT_SURFACE"
            EGL14.EGL_BAD_DISPLAY -> "EGL_BAD_DISPLAY"
            EGL14.EGL_BAD_MATCH -> "EGL_BAD_MATCH"
            EGL14.EGL_BAD_NATIVE_PIXMAP -> "EGL_BAD_NATIVE_PIXMAP"
            EGL14.EGL_BAD_NATIVE_WINDOW -> "EGL_BAD_NATIVE_WINDOW"
            EGL14.EGL_BAD_PARAMETER -> "EGL_BAD_PARAMETER"
            EGL14.EGL_BAD_SURFACE -> "EGL_BAD_SURFACE"
            EGL14.EGL_CONTEXT_LOST -> "EGL_CONTEXT_LOST"
            else -> "EGL_ERROR(0x${err.toString(16)})"
        }
    }
}

/**
 * Manages an offscreen OpenGL ES framebuffer object (color texture + depth renderbuffer),
 * completeness checks, and vertically flipped pixel readback into reused buffers.
 */
class DxrFramebufferManager {
    private var fboId: Int = 0
    private var colorTexId: Int = 0
    private var depthRbId: Int = 0
    var widthPx: Int = 0
        private set
    var heightPx: Int = 0
        private set
    var lastError: String? = null
        private set

    private var readbackBuffer: ByteBuffer? = null
    private var rowScratch: IntArray? = null

    val isReady: Boolean get() = fboId != 0 && colorTexId != 0 && depthRbId != 0

    fun ensureAllocated(w: Int, h: Int): Boolean {
        val safeW = w.coerceAtLeast(1)
        val safeH = h.coerceAtLeast(1)
        if (isReady && widthPx == safeW && heightPx == safeH) return true
        release()
        return try {
            val fbos = IntArray(1)
            val texs = IntArray(1)
            val rbs = IntArray(1)
            GLES20.glGenFramebuffers(1, fbos, 0)
            GLES20.glGenTextures(1, texs, 0)
            GLES20.glGenRenderbuffers(1, rbs, 0)
            if (fbos[0] == 0 || texs[0] == 0 || rbs[0] == 0) {
                lastError = "glGen* returned 0 handle"
                release()
                return false
            }
            fboId = fbos[0]
            colorTexId = texs[0]
            depthRbId = rbs[0]

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, colorTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                safeW,
                safeH,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null,
            )

            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depthRbId)
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, safeW, safeH)

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                colorTexId,
                0,
            )
            GLES20.glFramebufferRenderbuffer(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_DEPTH_ATTACHMENT,
                GLES20.GL_RENDERBUFFER,
                depthRbId,
            )

            val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                lastError = "Framebuffer incomplete: 0x${status.toString(16)}"
                release()
                return false
            }

            widthPx = safeW
            heightPx = safeH
            readbackBuffer = ByteBuffer.allocateDirect(safeW * safeH * 4).order(ByteOrder.nativeOrder())
            rowScratch = IntArray(safeW * safeH)
            lastError = null
            true
        } catch (t: Throwable) {
            lastError = t.message ?: t::class.simpleName ?: "Framebuffer allocation error"
            release()
            false
        }
    }

    fun bind() {
        if (fboId != 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
            GLES20.glViewport(0, 0, widthPx, heightPx)
        }
    }

    fun unbind() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    fun readIntoBitmap(target: Bitmap): Boolean {
        val buf = readbackBuffer ?: return false
        val pixels = rowScratch ?: return false
        if (!isReady || target.width != widthPx || target.height != heightPx) return false
        return try {
            buf.clear()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4)
            GLES20.glReadPixels(0, 0, widthPx, heightPx, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            unpackRgbaFlippedToArgb(buf, widthPx, heightPx, pixels)
            target.setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
            true
        } catch (t: Throwable) {
            lastError = t.message ?: "glReadPixels failed"
            false
        }
    }

    fun release() {
        runCatching {
            if (fboId != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            if (colorTexId != 0) GLES20.glDeleteTextures(1, intArrayOf(colorTexId), 0)
            if (depthRbId != 0) GLES20.glDeleteRenderbuffers(1, intArrayOf(depthRbId), 0)
        }
        fboId = 0
        colorTexId = 0
        depthRbId = 0
        widthPx = 0
        heightPx = 0
        readbackBuffer = null
        rowScratch = null
    }
}

/**
 * Tracks a headless offscreen render surface descriptor (dimensions, transparency flag, and active handle).
 */
data class DxrRenderSurface(
    val widthPx: Int,
    val heightPx: Int,
    val transparent: Boolean,
    val swapChain: SwapChain? = null,
)

/**
 * Bounded GPU resource registry for Filament offscreen assets & PBR textures.
 * Prevents re-decoding unchanged GLBs or leaking native handles across exported frames.
 */
class DxrGpuResourceManager {
    data class OffscreenAssetHandle(
        val filePath: String,
        val asset: FilamentAsset,
        val boneEntityMap: Map<HumanoidBone, Int>,
        val baseLocalTransforms: Map<Int, FloatArray>,
        val appliedMaterialHashes: MutableMap<Int, Int> = mutableMapOf(),
        val morphTargetNames: List<String>,
    )

    val loadedAssets = linkedMapOf<String, OffscreenAssetHandle>()
    val textureCache = linkedMapOf<String, Texture>()
    val lightEntities = mutableListOf<Int>()

    fun getOrLoadTexture(eng: Engine, path: String): Texture? {
        textureCache[path]?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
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
            if (textureCache.size >= MAX_CACHED_TEXTURES) {
                val oldestKey = textureCache.keys.firstOrNull()
                if (oldestKey != null) {
                    textureCache.remove(oldestKey)?.let { eng.destroyTexture(it) }
                }
            }
            textureCache[path] = tex
            tex
        }.getOrNull()
    }

    fun evictMissingObjects(scn: Scene, loader: AssetLoader?, activeIds: Set<String>) {
        val removed = loadedAssets.keys.filterNot { it in activeIds }
        for (id in removed) {
            loadedAssets.remove(id)?.let { h ->
                scn.removeEntities(h.asset.entities)
                loader?.destroyAsset(h.asset)
            }
        }
    }

    fun releaseAll(eng: Engine, scn: Scene?, loader: AssetLoader?) {
        loadedAssets.values.forEach { h ->
            scn?.removeEntities(h.asset.entities)
            loader?.destroyAsset(h.asset)
        }
        loadedAssets.clear()
        textureCache.values.forEach { eng.destroyTexture(it) }
        textureCache.clear()
        lightEntities.forEach { ent ->
            scn?.remove(ent)
            eng.destroyEntity(ent)
            EntityManager.get().destroy(ent)
        }
        lightEntities.clear()
    }

    companion object {
        private const val MAX_CACHED_TEXTURES = 24
    }
}

/**
 * Genuine headless Google Filament offscreen renderer using a readable offscreen SwapChain
 * (`SwapChainFlags.CONFIG_READABLE`) backed by Filament's OpenGL ES backend and deterministic
 * `Renderer.readPixels(...)` + `Engine.flushAndWait()` readback.
 */
class DxrFilamentOffscreenEngine {
    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var renderSurface: DxrRenderSurface? = null
    private var materialProvider: UbershaderProvider? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var indirectLight: IndirectLight? = null
    private var skybox: Skybox? = null
    private val gpuResources = DxrGpuResourceManager()

    private var lastLightHash: Int = 0
    private var lastEnvHash: Int = 0
    private var readbackBytes: ByteBuffer? = null
    private var readbackPixels: IntArray? = null
    private var reusableBitmap: Bitmap? = null

    var lastError: String? = null
        private set

    val isReady: Boolean
        get() = engine != null && renderer != null && scene != null && view != null && camera != null

    fun initialize(widthPx: Int, heightPx: Int, transparent: Boolean = true): Result<Unit> {
        release()
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        return try {
            Utils.init()
            val eng = Engine.create(Engine.Backend.OPENGL)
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
            vw.viewport = Viewport(0, 0, w, h)
            vw.blendMode = if (transparent) View.BlendMode.TRANSLUCENT else View.BlendMode.OPAQUE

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
            val ibl = IndirectLight.Builder().irradiance(3, sh).intensity(26_000f).build(eng)
            scn.indirectLight = ibl

            if (!transparent) {
                val sb = Skybox.Builder().color(0.05f, 0.06f, 0.10f, 1.0f).build(eng)
                scn.skybox = sb
                skybox = sb
            } else {
                rend.clearOptions = Renderer.ClearOptions().apply {
                    clear = true
                    clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
                }
            }

            val flags = SwapChainFlags.CONFIG_READABLE or (if (transparent) SwapChainFlags.CONFIG_TRANSPARENT else 0L)
            val sc = eng.createSwapChain(w, h, flags)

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
            renderSurface = DxrRenderSurface(w, h, transparent, sc)
            allocateReadbackBuffers(w, h)
            lastError = null
            Result.success(Unit)
        } catch (t: Throwable) {
            release()
            lastError = "Filament offscreen init failed: ${t.message ?: t::class.simpleName}"
            Result.failure(IllegalStateException(lastError, t))
        }
    }

    fun ensureSurface(widthPx: Int, heightPx: Int, transparent: Boolean): Result<Unit> {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        if (!isReady) return initialize(w, h, transparent)
        val eng = engine ?: return Result.failure(IllegalStateException("Filament engine missing"))
        val cur = renderSurface
        if (cur != null && cur.widthPx == w && cur.heightPx == h && cur.transparent == transparent && cur.swapChain != null) {
            return Result.success(Unit)
        }
        return try {
            cur?.swapChain?.let { eng.destroySwapChain(it) }
            val flags = SwapChainFlags.CONFIG_READABLE or (if (transparent) SwapChainFlags.CONFIG_TRANSPARENT else 0L)
            val sc = eng.createSwapChain(w, h, flags)
            renderSurface = DxrRenderSurface(w, h, transparent, sc)
            view?.viewport = Viewport(0, 0, w, h)
            view?.blendMode = if (transparent) View.BlendMode.TRANSLUCENT else View.BlendMode.OPAQUE
            if (transparent) {
                skybox?.let { scene?.skybox = null; eng.destroySkybox(it); skybox = null }
                renderer?.clearOptions = Renderer.ClearOptions().apply {
                    clear = true
                    clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
                }
            }
            allocateReadbackBuffers(w, h)
            Result.success(Unit)
        } catch (t: Throwable) {
            lastError = "Offscreen SwapChain resize failed: ${t.message ?: t::class.simpleName}"
            Result.failure(IllegalStateException(lastError, t))
        }
    }

    fun renderFrameAtTimestamp(
        widthPx: Int,
        heightPx: Int,
        sceneData: SceneData,
        frameIndex: Int,
        timestampMs: Long,
        fps: Int,
        facial: EvaluatedFacialFrame?,
        transparentBackground: Boolean,
    ): Result<Bitmap> {
        val surfReady = ensureSurface(widthPx, heightPx, transparentBackground)
        if (surfReady.isFailure) return Result.failure(surfReady.exceptionOrNull()!!)

        val eng = engine ?: return Result.failure(IllegalStateException("Filament Engine is null"))
        val rend = renderer ?: return Result.failure(IllegalStateException("Filament Renderer is null"))
        val scn = scene ?: return Result.failure(IllegalStateException("Filament Scene is null"))
        val vw = view ?: return Result.failure(IllegalStateException("Filament View is null"))
        val sc = renderSurface?.swapChain ?: return Result.failure(IllegalStateException("Offscreen SwapChain is null"))
        val buf = readbackBytes ?: return Result.failure(IllegalStateException("Readback buffer not allocated"))
        val pixels = readbackPixels ?: return Result.failure(IllegalStateException("Pixel buffer not allocated"))
        val outBmp = reusableBitmap ?: return Result.failure(IllegalStateException("Reusable bitmap not allocated"))

        val scene3D = sceneData.scene3D
        val visibleObjs = scene3D.objects.filter { it.isVisible }
        if (visibleObjs.isEmpty()) {
            return Result.failure(IllegalStateException("3D scene has no visible 3D objects to render."))
        }

        // Validate & load all visible 3D assets cleanly (fail honestly instead of silently skipping!)
        gpuResources.evictMissingObjects(scn, assetLoader, scene3D.objects.map { it.id }.toSet())
        for (obj in visibleObjs) {
            val path = obj.localFilePath
            if (path.isNullOrBlank()) {
                return Result.failure(IllegalStateException("3D object \"${obj.name}\" has no GLB/glTF file path."))
            }
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) {
                return Result.failure(IllegalStateException("3D asset file missing or empty for \"${obj.name}\": $path"))
            }
            var handle = gpuResources.loadedAssets[obj.id]
            if (handle == null || handle.filePath != path) {
                handle?.let { old ->
                    scn.removeEntities(old.asset.entities)
                    assetLoader?.destroyAsset(old.asset)
                }
                val loaded = loadObject(obj, file, eng, scn)
                    ?: return Result.failure(
                        IllegalStateException(lastError ?: "Filament rejected 3D asset \"${obj.name}\""),
                    )
                gpuResources.loadedAssets[obj.id] = loaded
                handle = loaded
            }
            val animFrame = TimelineMath.msToFrame(timestampMs, fps.coerceAtLeast(1))
            val evaluated3D = Dxr3DAnimationEvaluator.evaluateClipAtFrame(
                clip = scene3D.activeClip,
                basePose = obj.skeletonPose,
                baseFacial = facial?.toFacialState3D(obj.facialState, handle.morphTargetNames.isNotEmpty()) ?: obj.facialState,
                baseCamera = scene3D.camera,
                frame = animFrame,
            )
            applyObjectState(eng, scn, obj, handle, scene3D, evaluated3D, timestampMs)
        }

        // Lights & environment
        val envHash = scene3D.environment.hashCode() xor if (transparentBackground) 0x5A5A else 0
        val lightHash = scene3D.lights.hashCode() xor envHash
        if (lightHash != lastLightHash) {
            applyLights(eng, scn, scene3D.lights, scene3D.environment)
            lastLightHash = lightHash
        }
        if (envHash != lastEnvHash) {
            vw.isShadowingEnabled = scene3D.environment.shadowsEnabled
            indirectLight?.intensity = scene3D.environment.ambientIntensity.coerceAtLeast(1_000f)
            if (!transparentBackground) {
                skybox?.let { scn.skybox = null; eng.destroySkybox(it) }
                val c = scene3D.environment.skyColorHex.toInt()
                val sb = Skybox.Builder()
                    .color(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, 1f)
                    .build(eng)
                skybox = sb
                scn.skybox = sb
            }
            camera?.setExposure(16f, 1f / 125f, 100f * 2.0.pow(scene3D.environment.exposure.toDouble()).toFloat())
            lastEnvHash = envHash
        }

        val animFrame = TimelineMath.msToFrame(timestampMs, fps.coerceAtLeast(1))
        val camEval = Dxr3DAnimationEvaluator.evaluateClipAtFrame(
            clip = scene3D.activeClip,
            basePose = scene3D.selectedObject?.skeletonPose ?: SkeletonPose(),
            baseFacial = scene3D.selectedObject?.facialState ?: FacialAnimationState3D(),
            baseCamera = scene3D.camera,
            frame = animFrame,
        ).camera
        applyCamera(camEval, widthPx, heightPx)

        // Render offscreen & perform synchronous pixel readback
        val frameTimeNano = timestampMs.coerceAtLeast(0L) * 1_000_000L + frameIndex.coerceAtLeast(0)
        buf.clear()
        val pbd = PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE)
        if (!rend.beginFrame(sc, frameTimeNano)) {
            return Result.failure(IllegalStateException("Filament Renderer.beginFrame returned false at ${timestampMs}ms"))
        }
        rend.render(vw)
        rend.readPixels(0, 0, widthPx, heightPx, pbd)
        rend.endFrame()
        eng.flushAndWait()

        unpackRgbaFlippedToArgb(buf, widthPx, heightPx, pixels)
        outBmp.setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
        return Result.success(outBmp)
    }

    private fun loadObject(
        obj: Dxr3DSceneObject,
        file: File,
        eng: Engine,
        scn: Scene,
    ): DxrGpuResourceManager.OffscreenAssetHandle? {
        val loader = assetLoader ?: return null
        val resLoader = resourceLoader ?: return null
        return runCatching {
            val bytes = file.readBytes()
            val bb = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); flip() }
            val asset = loader.createAsset(bb) ?: error("AssetLoader rejected \"${file.name}\"")
            for (uri in asset.resourceUris) {
                val resFile = File(file.parentFile, uri)
                if (resFile.exists()) {
                    val resBytes = resFile.readBytes()
                    val rBuf = ByteBuffer.allocateDirect(resBytes.size).apply { put(resBytes); flip() }
                    resLoader.addResourceData(uri, rBuf)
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
                if (bone != null && bone !in boneMap) boneMap[bone] = entity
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

            DxrGpuResourceManager.OffscreenAssetHandle(
                filePath = file.absolutePath,
                asset = asset,
                boneEntityMap = boneMap,
                baseLocalTransforms = baseTransforms,
                morphTargetNames = morphNames.ifEmpty { obj.morphTargetNames },
            )
        }.onFailure { err ->
            lastError = "Failed to load GLB/glTF \"${obj.name}\": ${err.message}"
        }.getOrNull()
    }

    private fun applyObjectState(
        eng: Engine,
        scn: Scene,
        obj: Dxr3DSceneObject,
        handle: DxrGpuResourceManager.OffscreenAssetHandle,
        scene3D: Dxr3DScene,
        evaluatedFrame: Evaluated3DFrame,
        timestampMs: Long,
    ) {
        scn.addEntities(handle.asset.entities)
        val tm = eng.transformManager
        val rootInst = tm.getInstance(handle.asset.root)
        if (rootInst != 0) tm.setTransform(rootInst, obj.worldMatrix().m)

        val importedIdx = obj.activeImportedClipIndex
        val animator = handle.asset.instance.animator
        if (importedIdx != null && importedIdx in 0 until animator.animationCount) {
            val dur = animator.getAnimationDuration(importedIdx).coerceAtLeast(0.01f)
            val tSec = ((timestampMs.coerceAtLeast(0L) / 1000.0) % dur.toDouble()).toFloat()
            animator.applyAnimation(importedIdx, tSec)
            animator.updateBoneMatrices()
        } else {
            val poseToApply = if (obj.id == scene3D.selectedObject?.id) evaluatedFrame.pose else obj.skeletonPose
            for ((bone, entity) in handle.boneEntityMap) {
                val inst = tm.getInstance(entity)
                if (inst == 0) continue
                val base = handle.baseLocalTransforms[entity] ?: continue
                val bt = poseToApply.transformFor(bone)
                val delta = Mat4.trsEulerDeg(bt.position(), bt.rotationDeg(), bt.scale())
                tm.setTransform(inst, (Mat4(base) * delta).m)
            }
            if (handle.boneEntityMap.isNotEmpty()) animator.updateBoneMatrices()
        }

        val facialToApply = if (obj.id == scene3D.selectedObject?.id) evaluatedFrame.facialState else obj.facialState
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

        val rm = eng.renderableManager
        for (entity in handle.asset.entities) {
            val ri = rm.getInstance(entity)
            if (ri == 0) continue
            val primCount = rm.getPrimitiveCount(ri)
            for (p in 0 until primCount) {
                val matInst = rm.getMaterialInstanceAt(ri, p)
                val override = obj.materialOverrides.firstOrNull { it.materialName == matInst.name }
                    ?: obj.materialOverrides.getOrNull(p) ?: continue
                val hash = override.hashCode()
                val key = entity * 31 + p
                if (handle.appliedMaterialHashes[key] == hash) continue
                runCatching {
                    val c = override.baseColorHex.toInt()
                    matInst.setParameter("baseColorFactor", Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, override.opacity.coerceIn(0f, 1f))
                }
                runCatching { matInst.setParameter("metallicFactor", override.metallic.coerceIn(0f, 1f)) }
                runCatching { matInst.setParameter("roughnessFactor", override.roughness.coerceIn(0.04f, 1f)) }
                override.overrideBaseColorTexturePath?.let { texPath ->
                    gpuResources.getOrLoadTexture(eng, texPath)?.let { tex ->
                        runCatching { matInst.setParameter("baseColorMap", tex, TextureSampler()) }
                    }
                }
                handle.appliedMaterialHashes[key] = hash
            }
        }
    }

    private fun applyLights(eng: Engine, scn: Scene, lights: List<Dxr3DLight>, env: Dxr3DEnvironment) {
        for (entity in gpuResources.lightEntities) {
            scn.remove(entity)
            eng.destroyEntity(entity)
            EntityManager.get().destroy(entity)
        }
        gpuResources.lightEntities.clear()
        for (light in lights) {
            if (!light.enabled) continue
            val entity = EntityManager.get().create()
            val c = light.colorHex.toInt()
            val linear = Colors.toLinear(Colors.RgbType.SRGB, Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, FloatArray(3))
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
            if (light.type != Dxr3DLightType.DIRECTIONAL) {
                builder.falloff(light.falloffRadius.coerceAtLeast(1f))
            }
            if (light.type == Dxr3DLightType.SPOT) {
                val inner = (light.spotInnerConeDeg * (PI / 180.0)).toFloat()
                val outer = (light.spotOuterConeDeg.coerceAtLeast(light.spotInnerConeDeg + 1f) * (PI / 180.0)).toFloat()
                builder.spotLightCone(inner, outer)
            }
            builder.build(eng, entity)
            scn.addEntity(entity)
            gpuResources.lightEntities.add(entity)
        }
    }

    private fun applyCamera(camState: Dxr3DCamera, w: Int, h: Int) {
        val cam = camera ?: return
        val aspect = (w.toFloat() / h.toFloat().coerceAtLeast(1f)).coerceAtLeast(0.1f)
        when (camState.mode) {
            Dxr3DCameraMode.PERSPECTIVE -> cam.setProjection(
                camState.fovDeg.toDouble().coerceIn(15.0, 110.0),
                aspect.toDouble(),
                camState.nearPlane.toDouble(),
                camState.farPlane.toDouble(),
                Camera.Fov.VERTICAL,
            )
            Dxr3DCameraMode.ORTHOGRAPHIC -> {
                val hh = camState.orthoHalfHeight.toDouble().coerceIn(0.25, 20.0)
                val hw = hh * aspect
                cam.setProjection(Camera.Projection.ORTHO, -hw, hw, -hh, hh, camState.nearPlane.toDouble(), camState.farPlane.toDouble())
            }
        }
        val eye = camState.eyePosition()
        val target = camState.targetPosition()
        cam.lookAt(eye.x.toDouble(), eye.y.toDouble(), eye.z.toDouble(), target.x.toDouble(), target.y.toDouble(), target.z.toDouble(), 0.0, 1.0, 0.0)
    }

    private fun allocateReadbackBuffers(w: Int, h: Int) {
        val neededBytes = w * h * 4
        if (readbackBytes == null || readbackBytes!!.capacity() != neededBytes) {
            readbackBytes = ByteBuffer.allocateDirect(neededBytes).order(ByteOrder.nativeOrder())
        }
        if (readbackPixels == null || readbackPixels!!.size != w * h) {
            readbackPixels = IntArray(w * h)
        }
        val bmp = reusableBitmap
        if (bmp == null || bmp.isRecycled || bmp.width != w || bmp.height != h) {
            bmp?.takeIf { !it.isRecycled }?.recycle()
            reusableBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }
    }

    fun release() {
        val eng = engine ?: run {
            reusableBitmap?.takeIf { !it.isRecycled }?.recycle()
            reusableBitmap = null
            readbackBytes = null
            readbackPixels = null
            return
        }
        gpuResources.releaseAll(eng, scene, assetLoader)
        indirectLight?.let { eng.destroyIndirectLight(it); indirectLight = null }
        skybox?.let { eng.destroySkybox(it); skybox = null }
        resourceLoader?.destroy(); resourceLoader = null
        assetLoader?.destroy(); assetLoader = null
        materialProvider?.destroyMaterials()
        materialProvider?.destroy(); materialProvider = null
        renderSurface?.swapChain?.let { eng.destroySwapChain(it) }
        renderSurface = null
        view?.let { eng.destroyView(it); view = null }
        renderer?.let { eng.destroyRenderer(it); renderer = null }
        scene?.let { eng.destroyScene(it); scene = null }
        if (cameraEntity != 0) {
            eng.destroyCameraComponent(cameraEntity)
            EntityManager.get().destroy(cameraEntity)
            cameraEntity = 0
            camera = null
        }
        runCatching { eng.destroy() }
        engine = null
        reusableBitmap?.takeIf { !it.isRecycled }?.recycle()
        reusableBitmap = null
        readbackBytes = null
        readbackPixels = null
        lastLightHash = 0
        lastEnvHash = 0
    }
}

/**
 * Unified Phase 7 offscreen 3D rendering backend implementing [Offscreen3DFrameProvider].
 * Coordinates EGL capability probing, Filament headless offscreen rendering, and safe error
 * reporting. Strictly refuses to substitute blank frames or screenshots.
 */
class DxrOffscreenRenderer(
    private val eglManager: DxrEglContextManager = DxrEglContextManager(),
    private val filamentEngine: DxrFilamentOffscreenEngine = DxrFilamentOffscreenEngine(),
) : Offscreen3DFrameProvider {

    private var initAttempted: Boolean = false
    private var initSucceeded: Boolean = false
    var lastError: String? = null
        private set

    override val isAvailable: Boolean
        get() {
            if (!initAttempted) ensureInitialized(16, 16, transparent = true)
            return initSucceeded && filamentEngine.isReady
        }

    fun ensureInitialized(widthPx: Int, heightPx: Int, transparent: Boolean = true): Result<Unit> {
        if (initAttempted && initSucceeded && filamentEngine.isReady) {
            return filamentEngine.ensureSurface(widthPx, heightPx, transparent)
        }
        initAttempted = true
        val eglRes = eglManager.initialize(widthPx, heightPx)
        if (eglRes.isFailure) {
            initSucceeded = false
            lastError = "EGL unavailable: ${eglRes.exceptionOrNull()?.message}"
            return Result.failure(IllegalStateException(lastError))
        }
        if (!eglManager.makeCurrent()) {
            initSucceeded = false
            lastError = eglManager.lastError ?: "Could not bind EGL context"
            eglManager.release()
            return Result.failure(IllegalStateException(lastError))
        }
        val filRes = filamentEngine.initialize(widthPx, heightPx, transparent)
        if (filRes.isFailure) {
            initSucceeded = false
            lastError = filRes.exceptionOrNull()?.message ?: "Filament offscreen engine init failed"
            eglManager.release()
            return Result.failure(IllegalStateException(lastError))
        }
        initSucceeded = true
        lastError = null
        return Result.success(Unit)
    }

    override fun render3DFrame(
        widthPx: Int,
        heightPx: Int,
        scene: SceneData,
        frameIndex: Int,
        timestampMs: Long,
    ): Result<Bitmap> = render3DFrameAtTimestamp(
        widthPx = widthPx,
        heightPx = heightPx,
        scene = scene,
        frameIndex = frameIndex,
        timestampMs = timestampMs,
        fps = 30,
        facial = null,
        transparentBackground = true,
    )

    override fun render3DFrameAtTimestamp(
        widthPx: Int,
        heightPx: Int,
        scene: SceneData,
        frameIndex: Int,
        timestampMs: Long,
        fps: Int,
        facial: EvaluatedFacialFrame?,
        transparentBackground: Boolean,
    ): Result<Bitmap> {
        val init = ensureInitialized(widthPx, heightPx, transparentBackground)
        if (init.isFailure) {
            return Result.failure(init.exceptionOrNull()!!)
        }
        if (eglManager.isContextLost()) {
            initAttempted = false
            initSucceeded = false
            val reinit = ensureInitialized(widthPx, heightPx, transparentBackground)
            if (reinit.isFailure) return Result.failure(reinit.exceptionOrNull()!!)
        }
        if (!eglManager.makeCurrent()) {
            return Result.failure(IllegalStateException(eglManager.lastError ?: "Lost EGL context ownership"))
        }
        val res = filamentEngine.renderFrameAtTimestamp(
            widthPx = widthPx,
            heightPx = heightPx,
            sceneData = scene,
            frameIndex = frameIndex,
            timestampMs = timestampMs,
            fps = fps,
            facial = facial,
            transparentBackground = transparentBackground,
        )
        res.onFailure { lastError = it.message }
        return res
    }

    override fun release() {
        runCatching { filamentEngine.release() }
        runCatching { eglManager.release() }
        initAttempted = false
        initSucceeded = false
    }
}

/**
 * Converts OpenGL bottom-left RGBA byte buffer to Android top-left ARGB_8888 IntArray.
 * Pure Kotlin & directly unit-testable on JVM.
 */
internal fun unpackRgbaFlippedToArgb(buf: ByteBuffer, width: Int, height: Int, outArgb: IntArray) {
    val rowBytes = width * 4
    buf.position(0)
    for (y in 0 until height) {
        val srcRow = (height - 1 - y) * rowBytes
        val dstRow = y * width
        for (x in 0 until width) {
            val i = srcRow + x * 4
            if (i + 3 >= buf.limit()) continue
            val r = buf.get(i).toInt() and 0xFF
            val g = buf.get(i + 1).toInt() and 0xFF
            val b = buf.get(i + 2).toInt() and 0xFF
            val a = buf.get(i + 3).toInt() and 0xFF
            outArgb[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
