package studio.dxr.animation.d3

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.google.android.filament.Engine
import com.google.android.filament.utils.Utils
import studio.dxr.animation.video.EncoderCapabilityValidator
import studio.dxr.animation.video.ExportResolutionPreset
import java.io.File

data class ResolutionFpsSupport(
    val preset: ExportResolutionPreset,
    val fps: Int,
    val supported: Boolean,
    val encoderName: String? = null,
    val isHardwareAccelerated: Boolean = false,
)

data class DxrDeviceCapabilityReport(
    val deviceModel: String,
    val androidApiLevel: Int,
    val eglAvailable: Boolean,
    val eglVersion: String,
    val eglError: String? = null,
    val glesVersion: String,
    val glesRenderer: String,
    val glesVendor: String,
    val maxTextureSize: Int,
    val maxRenderbufferSize: Int,
    val filamentNativeAvailable: Boolean,
    val filamentStatus: String,
    val gpuMemoryNote: String,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val availableStorageMb: Long,
    val avcEncoderName: String?,
    val avcHardwareAccelerated: Boolean,
    val aacEncoderName: String?,
    val supportedProfiles: List<ResolutionFpsSupport>,
    val recommendedResolution: ExportResolutionPreset,
    val recommendedFps: Int,
    val warnings: List<String>,
) {
    val maxSupportedResolutionLabel: String
        get() = supportedProfiles
            .filter { it.supported }
            .maxByOrNull { it.preset.widthPx * it.preset.heightPx }
            ?.let { "${it.preset.name} @ ${it.fps} FPS" }
            ?: "None detected on this runtime"

    fun toReadableSummary(): String = buildString {
        appendLine("Device: $deviceModel (API $androidApiLevel)")
        appendLine("EGL: ${if (eglAvailable) "Ready ($eglVersion)" else "Unavailable${eglError?.let { " — $it" } ?: ""}"}")
        appendLine("GLES: $glesVersion${if (glesRenderer.isNotBlank()) " | $glesRenderer" else ""}")
        appendLine("Filament: $filamentStatus")
        appendLine("GPU Memory: $gpuMemoryNote")
        appendLine("RAM: ${availableRamMb} MB free / ${totalRamMb} MB total")
        appendLine("Storage: ${availableStorageMb} MB free")
        appendLine("H.264 Encoder: ${avcEncoderName ?: "Unavailable"}${if (avcHardwareAccelerated) " (HW)" else ""}")
        appendLine("AAC Encoder: ${aacEncoderName ?: "Unavailable"}")
        appendLine("Recommended Export: ${recommendedResolution.label} @ $recommendedFps FPS")
        if (warnings.isNotEmpty()) {
            warnings.forEach { appendLine("Note: $it") }
        }
    }.trim()
}

/**
 * Runtime hardware & codec capability probe for DXR Animation.
 * Probes EGL 1.4, OpenGL ES, Filament native initialization, MediaCodec encoders,
 * RAM, and available storage without assuming uniform device performance.
 */
object DxrRenderCapabilities {

    @Volatile
    private var cachedFilamentProbe: Pair<Boolean, String>? = null

    fun probe(context: Context): DxrDeviceCapabilityReport {
        val warnings = mutableListOf<String>()

        // 1. RAM & Storage
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)
        val availStorageMb = queryAvailableStorageMb(context.filesDir)

        if (totalRamMb in 1..3072) {
            warnings.add("Low device RAM (${totalRamMb} MB): avoid 1440p/4K exports to prevent OOM.")
        }
        if (availStorageMb in 1..256) {
            warnings.add("Low free storage (${availStorageMb} MB): free space before exporting long videos.")
        }

        // 2. EGL & OpenGL ES probe using a temporary tiny pbuffer (safely released immediately)
        val eglProbe = probeEglAndGles()
        if (!eglProbe.eglAvailable) {
            warnings.add("EGL/OpenGL ES offscreen context unavailable: 3D offscreen export cannot run on this runtime.")
        }

        // 3. Filament native library probe
        val (filamentOk, filamentMsg) = probeFilamentNative()
        if (!filamentOk) {
            warnings.add("Filament native runtime unavailable: $filamentMsg")
        }

        // 4. MediaCodec H.264 / AAC probe
        val codecList = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.getOrNull().orEmpty()
        val avcEncoders = codecList.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
        }
        val aacEncoder = codecList.firstOrNull { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true) }
        }
        val primaryAvc = avcEncoders.firstOrNull { isHardwareEncoder(it) } ?: avcEncoders.firstOrNull()
        val avcHw = primaryAvc?.let { isHardwareEncoder(it) } ?: false

        val matrix = mutableListOf<ResolutionFpsSupport>()
        for (preset in ExportResolutionPreset.entries) {
            val w = EncoderCapabilityValidator.ensureEven(preset.widthPx)
            val h = EncoderCapabilityValidator.ensureEven(preset.heightPx)
            for (fps in EncoderCapabilityValidator.supportedFps) {
                var matched: MediaCodecInfo? = null
                for (info in avcEncoders) {
                    val vCaps = runCatching {
                        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                    }.getOrNull() ?: continue
                    val sizeOk = vCaps.isSizeSupported(w, h)
                    val rateOk = runCatching { vCaps.areSizeAndRateSupported(w, h, fps.toDouble()) }.getOrDefault(true)
                    if (sizeOk && rateOk) {
                        matched = info
                        if (isHardwareEncoder(info)) break
                    }
                }
                matrix.add(
                    ResolutionFpsSupport(
                        preset = preset,
                        fps = fps,
                        supported = matched != null,
                        encoderName = matched?.name,
                        isHardwareAccelerated = matched?.let { isHardwareEncoder(it) } ?: false,
                    ),
                )
            }
        }

        if (primaryAvc == null) {
            warnings.add("No H.264 (video/avc) encoder reported by MediaCodecList.")
        }
        if (aacEncoder == null) {
            warnings.add("No AAC (audio/mp4a-latm) encoder reported by MediaCodecList.")
        }

        val (recRes, recFps) = chooseRecommendation(matrix, totalRamMb)

        return DxrDeviceCapabilityReport(
            deviceModel = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifEmpty { "Unknown Android" },
            androidApiLevel = Build.VERSION.SDK_INT,
            eglAvailable = eglProbe.eglAvailable,
            eglVersion = eglProbe.eglVersion,
            eglError = eglProbe.error,
            glesVersion = eglProbe.glesVersion,
            glesRenderer = eglProbe.glesRenderer,
            glesVendor = eglProbe.glesVendor,
            maxTextureSize = eglProbe.maxTextureSize,
            maxRenderbufferSize = eglProbe.maxRenderbufferSize,
            filamentNativeAvailable = filamentOk,
            filamentStatus = filamentMsg,
            gpuMemoryNote = "Not exposed by standard Android SDK (estimated by RAM/max texture)",
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            availableStorageMb = availStorageMb,
            avcEncoderName = primaryAvc?.name,
            avcHardwareAccelerated = avcHw,
            aacEncoderName = aacEncoder?.name,
            supportedProfiles = matrix,
            recommendedResolution = recRes,
            recommendedFps = recFps,
            warnings = warnings,
        )
    }

    fun probeFilamentNative(): Pair<Boolean, String> {
        cachedFilamentProbe?.let { return it }
        val result = try {
            Utils.init()
            // Confirm class metadata resolves cleanly; actual Engine.create() runs inside EGL context
            val backendClass = Engine.Backend.OPENGL.name
            true to "Filament 1.82.0 native libs loaded ($backendClass)"
        } catch (t: Throwable) {
            false to "Unavailable (${t::class.simpleName}: ${t.message ?: "native init failed"})"
        }
        cachedFilamentProbe = result
        return result
    }

    internal data class EglProbeResult(
        val eglAvailable: Boolean,
        val eglVersion: String,
        val glesVersion: String = "",
        val glesRenderer: String = "",
        val glesVendor: String = "",
        val maxTextureSize: Int = 0,
        val maxRenderbufferSize: Int = 0,
        val error: String? = null,
    )

    internal fun probeEglAndGles(): EglProbeResult {
        val mgr = DxrEglContextManager()
        return try {
            val init = mgr.initialize(widthPx = 16, heightPx = 16)
            if (init.isFailure) {
                return EglProbeResult(
                    eglAvailable = false,
                    eglVersion = "0.0",
                    error = init.exceptionOrNull()?.message ?: "EGL init failed",
                )
            }
            if (!mgr.makeCurrent()) {
                return EglProbeResult(
                    eglAvailable = false,
                    eglVersion = mgr.eglVersionLabel,
                    error = mgr.lastError ?: "eglMakeCurrent failed",
                )
            }
            val glesVer = runCatching { GLES20.glGetString(GLES20.GL_VERSION) }.getOrNull().orEmpty()
            val renderer = runCatching { GLES20.glGetString(GLES20.GL_RENDERER) }.getOrNull().orEmpty()
            val vendor = runCatching { GLES20.glGetString(GLES20.GL_VENDOR) }.getOrNull().orEmpty()
            val maxTex = IntArray(1)
            val maxRb = IntArray(1)
            runCatching { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0) }
            runCatching { GLES20.glGetIntegerv(GLES20.GL_MAX_RENDERBUFFER_SIZE, maxRb, 0) }
            EglProbeResult(
                eglAvailable = true,
                eglVersion = mgr.eglVersionLabel,
                glesVersion = glesVer,
                glesRenderer = renderer,
                glesVendor = vendor,
                maxTextureSize = maxTex[0],
                maxRenderbufferSize = maxRb[0],
            )
        } catch (t: Throwable) {
            EglProbeResult(
                eglAvailable = false,
                eglVersion = "0.0",
                error = t.message ?: t::class.simpleName ?: "EGL probe crashed",
            )
        } finally {
            mgr.release()
        }
    }

    private fun isHardwareEncoder(info: MediaCodecInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isHardwareAccelerated
        } else {
            val n = info.name.lowercase()
            !n.startsWith("omx.google.") && !n.startsWith("c2.android.") && !n.contains("sw")
        }
    }

    private fun queryAvailableStorageMb(dir: File?): Long {
        return runCatching {
            val path = dir?.takeIf { it.exists() }?.absolutePath
                ?: Environment.getDataDirectory().absolutePath
            val stat = StatFs(path)
            stat.availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)
    }

    private fun chooseRecommendation(
        matrix: List<ResolutionFpsSupport>,
        totalRamMb: Long,
    ): Pair<ExportResolutionPreset, Int> {
        val prefer1080 = totalRamMb == 0L || totalRamMb >= 3800L
        val preferredOrder = if (prefer1080) {
            listOf(
                ExportResolutionPreset.P1080 to 30,
                ExportResolutionPreset.P720 to 30,
                ExportResolutionPreset.P480 to 30,
                ExportResolutionPreset.P480 to 24,
            )
        } else {
            listOf(
                ExportResolutionPreset.P720 to 30,
                ExportResolutionPreset.P480 to 30,
                ExportResolutionPreset.P480 to 24,
            )
        }
        for ((preset, fps) in preferredOrder) {
            if (matrix.any { it.preset == preset && it.fps == fps && it.supported }) {
                return preset to fps
            }
        }
        val first = matrix.firstOrNull { it.supported }
        return if (first != null) first.preset to first.fps else ExportResolutionPreset.P720 to 30
    }

    @Suppress("unused")
    private fun unusedConfigKeep(): EGLConfig? = null
}
