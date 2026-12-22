#include "dxr_engine.h"
#include <algorithm>

namespace dxr {

std::string DxrEngine::version() {
    return "DXR-Native-0.1.0 (C++17 Foundation)";
}

float DxrEngine::lerp(float a, float b, float t) {
    const float clamped = std::clamp(t, 0.0f, 1.0f);
    return a + (b - a) * clamped;
}

} // namespace dxr
