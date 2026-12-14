#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

#include "alamos_wake/Stage.h"

namespace alamos_wake {
std::unique_ptr<Verifier> createOnnxVerifier(const uint8_t* model, size_t modelSize,
                                             const char* runtimeLibrary);

inline constexpr size_t kVerifierSamples = 2 * kSampleRate;

}
