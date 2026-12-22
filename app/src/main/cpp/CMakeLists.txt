cmake_minimum_required(VERSION 3.22.1)
project("dxr_native" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(
    dxr_native
    SHARED
    dxr_engine.cpp
    dxr_jni.cpp
)

target_include_directories(dxr_native PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

find_library(log-lib log)

target_link_libraries(
    dxr_native
    ${log-lib}
)
