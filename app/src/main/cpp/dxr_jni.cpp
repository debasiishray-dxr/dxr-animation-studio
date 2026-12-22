#include <jni.h>
#include "dxr_engine.h"

extern "C" JNIEXPORT jstring JNICALL
Java_studio_dxr_animation_nativebridge_DxrNativeEngine_nativeEngineVersion(
    JNIEnv* env,
    jobject /* thiz */
) {
    const std::string ver = dxr::DxrEngine::version();
    return env->NewStringUTF(ver.c_str());
}

extern "C" JNIEXPORT jfloat JNICALL
Java_studio_dxr_animation_nativebridge_DxrNativeEngine_nativeEvaluateLinearInterpolation(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jfloat a,
    jfloat b,
    jfloat t
) {
    return dxr::DxrEngine::lerp(a, b, t);
}
