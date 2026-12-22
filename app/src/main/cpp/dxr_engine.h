#pragma once

#include <string>

namespace dxr {

/**
 * Core C++17 native engine foundation for future high-performance
 * image processing, mesh geometry, and animation curve evaluation.
 */
class DxrEngine {
public:
    static std::string version();
    static float lerp(float a, float b, float t);
};

} // namespace dxr
