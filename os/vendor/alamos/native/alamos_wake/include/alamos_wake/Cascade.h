#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

#include "alamos_wake/PcmRing.h"
#include "alamos_wake/Stage.h"

namespace alamos_wake {
struct CascadeConfig {
    float stage2Threshold;
    int cooldownMs;
    int preRollMs;
};

struct Activation {
    bool fired;
    bool triggered;
    int64_t sampleIndex;
    float stage1Score;
    float stage2Score;
};

class Cascade {
  public:
    // A null verifier lets stage 1 decide alone; stage2Score then stays 0.
    Cascade(std::unique_ptr<Detector> detector, std::unique_ptr<Verifier> verifier,
            CascadeConfig config);

    Activation feed(const int16_t* pcm, size_t n);

    size_t copyPreRoll(int16_t* out, size_t capacity) const;

    bool hasVerifier() const { return verifier_ != nullptr; }

  private:
    std::unique_ptr<Detector> detector_;
    std::unique_ptr<Verifier> verifier_;
    CascadeConfig config_;
    PcmRing ring_;
    std::vector<int16_t> verifierInput_;
    int64_t consumed_ = 0;
    int64_t readyAt_ = 0;
    bool stage1Firing_ = false;
};

} // namespace alamos_wake
