#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

#include "alamos_wake/Stage.h"

namespace alamos_wake {

// Values from the "micro" block of a microWakeWord v2 model manifest.
struct MicroWakeWordConfig {
    int featureStepMs;
    float probabilityCutoff;
    int slidingWindowSize;
};

// Stage 1 backed by a microWakeWord v2 streaming model. The model bytes are copied.
// Returns null when the model is not a valid model of that format or the config is out of range.
// The engine reports only whether it fired, so Detection::score is 1 or 0.
std::unique_ptr<Detector> createMicroWakeWordDetector(const uint8_t* model, size_t modelSize,
                                                      const MicroWakeWordConfig& config);

} // namespace alamos_wake
