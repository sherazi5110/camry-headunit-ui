# Builds libcompanion_llm.so: llama.cpp (static, CPU only) + the companion's JNI bridge.
cmake_minimum_required(VERSION 3.22.1)
if (POLICY CMP0135)
    cmake_policy(SET CMP0135 NEW)  # extracted files get the extraction time
endif()
project(companion_llm C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)   # static llama.cpp goes inside a shared library

include(FetchContent)
# Pinned: llama.cpp's C API changes often. llm_core.cpp is written for this tag.
set(LLAMA_CPP_TAG b13639)
FetchContent_Declare(llama_cpp
    URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/${LLAMA_CPP_TAG}.tar.gz)

# Only the library: no tools, server, tests, curl or OpenSSL.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
# Portable CPU code: the head unit's Snapdragon 625 (Cortex-A53) has no dotprod/i8mm.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)   # plain pthreads; nothing extra to package
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(llama_cpp)

add_library(companion_llm SHARED llm_core.cpp llama_jni.cpp)
target_link_libraries(companion_llm PRIVATE llama ggml)
if (NOT ANDROID)
    # Desktop build, for testing the bridge on a PC: cmake -S app/src/main/cpp -B build-host
    find_package(JNI REQUIRED)
    target_include_directories(companion_llm PRIVATE ${JNI_INCLUDE_DIRS})
endif()
if (ANDROID)
    target_link_libraries(companion_llm PRIVATE log)
    # Drop unused code and symbols: a smaller .so loads faster and uses less RAM.
    target_compile_options(companion_llm PRIVATE -ffunction-sections -fdata-sections)
    target_link_options(companion_llm PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif()
