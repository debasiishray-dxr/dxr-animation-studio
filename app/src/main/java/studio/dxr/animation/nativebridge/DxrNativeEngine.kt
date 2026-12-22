package studio.dxr.animation.nativebridge

/**
 * Kotlin-to-C++17 JNI bridge preparation.
 *
 * The native shared library ("dxr_native") is prepared under app/src/main/cpp/
 * and will be linked via CMake/NDK in a subsequent build phase.
 */
object DxrNativeEngine {
    val isNativeLoaded: Boolean = runCatching {
        System.loadLibrary("dxr_native")
        true
    }.getOrDefault(false)

    val statusLabel: String
        get() = if (isNativeLoaded) {
            "Native C++17 engine loaded"
        } else {
            "Prepared (CMake/NDK build disabled in Phase 1)"
        }

    external fun nativeEngineVersion(): String
    external fun nativeEvaluateLinearInterpolation(a: Float, b: Float, t: Float): Float

    fun safeEngineVersion(): String = if (isNativeLoaded) {
        runCatching { nativeEngineVersion() }.getOrDefault("Unavailable")
    } else {
        "C++17 Foundation Ready (Kotlin fallback active)"
    }
}
