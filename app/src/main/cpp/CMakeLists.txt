cmake_minimum_required(VERSION 3.22.1)
project(llama_android LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if (EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/CMakeLists.txt")
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)

    if (ANDROID_ABI STREQUAL "armeabi-v7a")
        set(GGML_F16C OFF CACHE BOOL "" FORCE)
        add_compile_options(-mfpu=neon -mfloat-abi=softfp)
    endif()

    add_subdirectory(llama.cpp)
    set(HAS_LLAMA_CPP TRUE)
else()
    set(HAS_LLAMA_CPP FALSE)
endif()

add_library(llama_android SHARED
    llama_android_jni.cpp
)

find_library(log-lib log)

if (HAS_LLAMA_CPP)
    target_compile_definitions(llama_android PRIVATE MIDAD_HAS_LLAMA_CPP=1)
    target_link_libraries(llama_android PRIVATE llama common ${log-lib})
else()
    target_compile_definitions(llama_android PRIVATE MIDAD_HAS_LLAMA_CPP=0)
    target_link_libraries(llama_android PRIVATE ${log-lib})
endif()
