# Mac builds of alamos_wake, for when the Ubuntu builder is unreachable: the host tests, and with
# the NDK toolchain the JNI library for a sideloaded APK.
# The Soong modules in os/vendor/alamos stay the source of truth: third-party sources are read
# from their Android.bp, and the flags below repeat alamos_tflite_micro_abi_defaults.
cmake_minimum_required(VERSION 3.24)
project(alamos_wake_mac LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

set(vendor "${CMAKE_CURRENT_LIST_DIR}/../../../os/vendor/alamos")
set(third "${vendor}/third_party")
set(wake "${vendor}/native/alamos_wake")
set(engine "${wake}/third_party/ha_microwakeword")

include(FetchContent)
FetchContent_Declare(gemmlowp
  URL https://codeload.github.com/google/gemmlowp/zip/719139ce755a0f31cbf1c37f7f98adcc7fc9f425
  URL_HASH SHA256=6869b5ffd38b299aa3ca39c584abd8d69d4a06be29180e37af3aa21d1ebf53fe SOURCE_SUBDIR headers_only)
FetchContent_Declare(ruy
  URL https://codeload.github.com/google/ruy/zip/d37128311b445e758136b8602d1bbd2a755e115d
  URL_HASH SHA256=525de68739faa23eeea674596607a3eea7ca4425be2962b26775158e084c1036 SOURCE_SUBDIR headers_only)
FetchContent_MakeAvailable(gemmlowp ruy)

file(STRINGS "${third}/Android.bp" source_lines REGEX "^[ ]+\"(tflite-micro|kissfft)/[^\"]+\\.(cc|c)\",")
foreach(line IN LISTS source_lines)
  string(REGEX MATCH "(tflite-micro|kissfft)/[^\"]+" source "${line}")
  list(APPEND third_party_sources "${third}/${source}")
endforeach()

add_library(alamos_wake_third_party STATIC ${third_party_sources}
  "${engine}/MicroFrontendWrapper.cpp" "${engine}/MicroWakeWordEngine.cpp")
target_include_directories(alamos_wake_third_party SYSTEM PUBLIC "${third}/tflite-micro" "${third}/kissfft"
  "${third}/flatbuffers/include" "${engine}" "${gemmlowp_SOURCE_DIR}" "${ruy_SOURCE_DIR}")
target_compile_definitions(alamos_wake_third_party PUBLIC
  TF_LITE_STATIC_MEMORY TF_LITE_DISABLE_X86_NEON FIXED_POINT=16)
target_compile_options(alamos_wake_third_party PRIVATE -w)

add_library(alamos_wake_core STATIC "${wake}/src/Cascade.cpp" "${wake}/src/MicroWakeWordDetector.cpp"
  "${wake}/src/OnnxVerifier.cpp")
target_include_directories(alamos_wake_core PUBLIC "${wake}/include")
target_include_directories(alamos_wake_core SYSTEM PRIVATE "${third}/onnxruntime/include")
target_link_libraries(alamos_wake_core PUBLIC alamos_wake_third_party ${CMAKE_DL_LIBS})
target_compile_options(alamos_wake_core PRIVATE -Wall -Wextra -Werror)

if(ANDROID)
  add_library(alamos_wake_jni SHARED "${wake}/src/alamos_wake_jni.cpp")
  target_link_libraries(alamos_wake_jni PRIVATE alamos_wake_core log)
  target_compile_options(alamos_wake_jni PRIVATE -Wall -Wextra -Werror)
  target_link_options(alamos_wake_jni PRIVATE
    "-Wl,--version-script=${wake}/libalamos_wake_jni.map.txt")
  return()
endif()

FetchContent_Declare(googletest
  URL https://github.com/google/googletest/archive/refs/tags/v1.15.2.tar.gz
  URL_HASH SHA256=7b42b4d6ed48810c5362c265a17faebe90dc2373c885e5216439d37927f02926)
FetchContent_MakeAvailable(googletest)

add_executable(alamos_wake_cascade_replay "${wake}/tools/cascade_replay.cpp")
target_link_libraries(alamos_wake_cascade_replay PRIVATE alamos_wake_core)
target_compile_options(alamos_wake_cascade_replay PRIVATE -Wall -Wextra -Werror)

file(GLOB tests "${wake}/tests/*.cpp")
add_executable(alamos_wake_tests ${tests})
target_include_directories(alamos_wake_tests PRIVATE "${CMAKE_CURRENT_LIST_DIR}/shim")
target_link_libraries(alamos_wake_tests PRIVATE alamos_wake_core GTest::gtest_main)
target_compile_options(alamos_wake_tests PRIVATE -Wall -Wextra -Werror)

# Fixtures sit beside the binary at the same relative paths Soong installs them to.
add_custom_command(TARGET alamos_wake_tests POST_BUILD
  COMMAND ${CMAKE_COMMAND} -E create_symlink "${wake}/tests" "$<TARGET_FILE_DIR:alamos_wake_tests>/tests"
  COMMAND ${CMAKE_COMMAND} -E create_symlink "${vendor}/apps/AlamosAgent/assets/wake"
          "$<TARGET_FILE_DIR:alamos_wake_tests>/wake")
