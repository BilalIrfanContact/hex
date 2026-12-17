cmake_minimum_required(VERSION 3.22)
project(hexspeech LANGUAGES C CXX)

include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "Link Whisper and ggml into the JNI library" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "")
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "")
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "")
set(GGML_NATIVE OFF CACHE BOOL "")
set(GGML_OPENMP OFF CACHE BOOL "")
set(GGML_LLAMAFILE OFF CACHE BOOL "")
set(GGML_CPU_ARM_ARCH armv8-a CACHE STRING "")
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Interactive decoding needs optimized kernels even in the debuggable APK.
add_compile_options($<$<CONFIG:Debug>:-O2>)
# Only the JNI entry points (JNIEXPORT) are exported; unused code, such as ggml's backend loader, is dropped.
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)
add_compile_options(-fvisibility=hidden -ffunction-sections -fdata-sections)
# A keyboard's process should not carry code that forks, executes programs, sets a ptracer or loads shared objects from
# a path: the patch keeps ggml_abort's backtrace in process (stock ggml forks gdb or lldb). A bump it no longer fits fails.
# whisper-state-timings.patch reads a decode's encoder and decoder time from its own state, and whisper-threadpool.patch
# lets a decode's state run on a thread pool kept with the model, which dictation keeps and Labs › Diagnostics compares.
# whisper-language-choice.patch lets Labs › Automatic listens for the language pick a decode's language among a few, from
# the first window the decode encodes anyway. whisper-quick-detect.patch lets Hinglish dictation ask whisper.cpp for a
# clip's language with a short encoder window, and stop it midway.
find_program(PATCH_EXECUTABLE patch REQUIRED)
FetchContent_Declare(whisper_cpp
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/d1be6fde11ac6e0407606b4e42fe72d34add8037
    URL_HASH SHA256=645445da884df6dbd52b30f82d7be7c01d1767c938714e477e786b88d529e9f4
    TLS_VERIFY ON
    PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/ggml-no-debugger.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-state-timings.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-threadpool.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-language-choice.patch
          COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/whisper-quick-detect.patch)
FetchContent_MakeAvailable(whisper_cpp)

add_library(hexspeech SHARED hexspeech.cpp)
target_compile_features(hexspeech PRIVATE cxx_std_17)
target_link_libraries(hexspeech PRIVATE whisper android log)
target_link_options(hexspeech PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
add_custom_command(TARGET hexspeech POST_BUILD VERBATIM
    COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:hexspeech> -P ${CMAKE_CURRENT_LIST_DIR}/check-imports.cmake)

# transcribe.cpp at the commit desktop Hex pins, for the Labs models whisper.cpp can't run. It vendors its own ggml, which
# builds whisper.cpp's targets' names, so it is a separate CMake build. The same patch keeps ggml_abort in process;
# transcribe-one-family.patch leaves only HEX_FAMILY in its model registry, so the linker drops the other families;
# transcribe-canary-roman.patch is handy-computer/transcribe.cpp#245 (commit 0dc64924) without its converter: Roman-script
# output from the Hinglish model; transcribe-canary-abort.patch stops that model's encoder, nearly half of a decode, at
# once when the text is no longer wanted; and transcribe-canary-threadpool.patch clamps threads to the live fast cores
# and reuses one CPU threadpool per Canary run so per-token decoding doesn't spawn worker threads on every step or hold
# stale threads across Android cpuset shifts. One failing to apply fails the build.
include(ExternalProject)
ExternalProject_Add(transcribe_source
    URL https://codeload.github.com/anomalyco/transcribe.cpp/tar.gz/60bed89dab84f7c1fddc3a17ad7fa8a27ddfba19
    URL_HASH SHA256=45dbe23f9d061ba9182ff93770c61fa608cd53c8f3b6503c4efca1c9fd1045f6
    TLS_VERIFY ON
    DOWNLOAD_EXTRACT_TIMESTAMP ON
    PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/ggml-no-debugger.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/transcribe-one-family.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/transcribe-canary-roman.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/transcribe-canary-abort.patch
        COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/transcribe-canary-threadpool.patch
    CONFIGURE_COMMAND "" BUILD_COMMAND "" INSTALL_COMMAND "")
ExternalProject_Get_Property(transcribe_source SOURCE_DIR)
set(TRANSCRIBE_SOURCE ${SOURCE_DIR})

# One library for one model: transcribe.cpp with FAMILY alone, ggml's CPU code built for ARCH, and hextranscribe.cpp as
# the JNI side of the Kotlin object JNI_CLASS.
function(hex_transcribe_library LIBRARY JNI_CLASS FAMILY ARCH)
    set(FLAGS "-fvisibility=hidden -ffunction-sections -fdata-sections -DHEX_FAMILY=${FAMILY}")
    ExternalProject_Add(transcribe_${FAMILY}
        DEPENDS transcribe_source
        DOWNLOAD_COMMAND ""
        SOURCE_DIR ${TRANSCRIBE_SOURCE}
        CMAKE_ARGS -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE} -DANDROID_ABI=${ANDROID_ABI}
            -DANDROID_PLATFORM=${ANDROID_PLATFORM} -DANDROID_STL=${ANDROID_STL}
            -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=${ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES}
            -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM} -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON
            "-DCMAKE_C_FLAGS=${FLAGS}" "-DCMAKE_CXX_FLAGS=${FLAGS} -fvisibility-inlines-hidden"
            -DTRANSCRIBE_BUILD_TESTS=OFF -DTRANSCRIBE_BUILD_EXAMPLES=OFF -DTRANSCRIBE_BUILD_TOOLS=OFF -DTRANSCRIBE_METAL=OFF
            -DTRANSCRIBE_VULKAN=OFF -DTRANSCRIBE_USE_SYSTEM_BLAS=OFF -DTRANSCRIBE_USE_OPENMP=OFF -DTRANSCRIBE_BUILD_SHARED=OFF
            -DTRANSCRIBE_GGML_BACKEND_DL=OFF -DTRANSCRIBE_INSTALL=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF
            -DGGML_CPU_ARM_ARCH=${ARCH}
        INSTALL_COMMAND ""
        BUILD_BYPRODUCTS <BINARY_DIR>/src/libtranscribe.a <BINARY_DIR>/ggml/src/libggml.a
            <BINARY_DIR>/ggml/src/libggml-cpu.a <BINARY_DIR>/ggml/src/libggml-base.a)
    ExternalProject_Get_Property(transcribe_${FAMILY} BINARY_DIR)
    add_library(${LIBRARY} SHARED hextranscribe.cpp)
    add_dependencies(${LIBRARY} transcribe_${FAMILY})
    target_compile_features(${LIBRARY} PRIVATE cxx_std_17)
    target_compile_definitions(${LIBRARY} PRIVATE HEX_JNI_CLASS=${JNI_CLASS})
    target_include_directories(${LIBRARY} PRIVATE ${TRANSCRIBE_SOURCE}/include)
    target_link_libraries(${LIBRARY} PRIVATE -Wl,--start-group ${BINARY_DIR}/src/libtranscribe.a ${BINARY_DIR}/ggml/src/libggml.a
        ${BINARY_DIR}/ggml/src/libggml-cpu.a ${BINARY_DIR}/ggml/src/libggml-base.a -Wl,--end-group android log)
    target_link_options(${LIBRARY} PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
    add_custom_command(TARGET ${LIBRARY} POST_BUILD VERBATIM
        COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:${LIBRARY}> -P ${CMAKE_CURRENT_LIST_DIR}/check-imports.cmake)
endfunction()

# Faster English dictation (Labs), loaded only when that switch is on.
hex_transcribe_library(hexenglish Parakeet parakeet armv8-a)

# Hinglish dictation (Labs), loaded only when that switch is on and the phone's CPU has what this is built for
# (hinglishSupported checks): dot product and half-precision instructions nearly halve its decode time, given every fast core.
hex_transcribe_library(hexhinglish Hinglish canary armv8.2-a+dotprod+fp16)
