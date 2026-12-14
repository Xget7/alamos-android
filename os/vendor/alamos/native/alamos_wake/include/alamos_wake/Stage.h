#pragma once

#include <cstddef>
#include <cstdint>

namespace alamos_wake {

// All audio is 16-bit mono PCM at this rate.
inline constexpr int kSampleRate = 16000;

struct Detection {
    bool fired;
    float score;
};

// Stage 1: runs on every chunk of the live stream.
class Detector {
  public:
    virtual ~Detector() = default;
    virtual Detection process(const int16_t* pcm, size_t n) = 0;
    virtual void reset() = 0;
};

// Stage 2: scores the buffered audio once, when stage 1 fires.
class Verifier {
  public:
    virtual ~Verifier() = default;
    virtual float score(const int16_t* pcm, size_t n) = 0;
};

} // namespace alamos_wake
