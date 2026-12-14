#include "alamos_wake/Cascade.h"

#include <cmath>
#include <utility>

namespace alamos_wake {
namespace {

size_t samplesIn(int ms) {
    return static_cast<size_t>(ms) * kSampleRate / 1000;
}

} // namespace

Cascade::Cascade(std::unique_ptr<Detector> detector, std::unique_ptr<Verifier> verifier,
                 CascadeConfig config)
    : detector_(std::move(detector)),
      verifier_(std::move(verifier)),
      config_(config),
      ring_(samplesIn(config.preRollMs)),
      verifierInput_(verifier_ ? samplesIn(config.preRollMs) : 0) {}

Activation Cascade::feed(const int16_t* pcm, size_t n) {
    ring_.push(pcm, n);
    consumed_ += static_cast<int64_t>(n);

    const Detection detection = detector_->process(pcm, n);
    const bool startedFiring = detection.fired && !stage1Firing_;
    stage1Firing_ = detection.fired;

    Activation activation = {false, false, consumed_, detection.score, 0.0f};
    if (!startedFiring || consumed_ < readyAt_) return activation;
    activation.triggered = true;

    if (verifier_) {
        const size_t buffered = ring_.copyLatest(verifierInput_.data(), verifierInput_.size());
        activation.stage2Score = verifier_->score(verifierInput_.data(), buffered);
        if (!std::isfinite(activation.stage2Score) ||
            !(activation.stage2Score >= config_.stage2Threshold)) {
            return activation;
        }
    }

    activation.fired = true;
    readyAt_ = consumed_ + static_cast<int64_t>(samplesIn(config_.cooldownMs));
    return activation;
}

size_t Cascade::copyPreRoll(int16_t* out, size_t capacity) const {
    return ring_.copyLatest(out, capacity);
}

} // namespace alamos_wake
