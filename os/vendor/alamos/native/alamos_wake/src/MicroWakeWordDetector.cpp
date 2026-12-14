#include "alamos_wake/MicroWakeWordDetector.h"

#include <array>
#include <random>

#include "MicroWakeWordEngine.h"

namespace alamos_wake {
namespace {

class MicroWakeWordDetector : public Detector {
  public:
    MicroWakeWordDetector(const uint8_t* model, size_t modelSize, const MicroWakeWordConfig& config)
        : engine_(model, modelSize, kSampleRate, config.featureStepMs, config.probabilityCutoff,
                  config.slidingWindowSize) {}

    bool isInitialized() const { return engine_.isInitialized(); }

    // Feeds quiet-room noise until the engine is past its startup window, which it sizes from
    // the model's stride, so the first live audio can already activate.
    void prime(const MicroWakeWordConfig& config) {
        const int frames = engine_.warmUpFeatureFrames() + kPrimeMarginFrames;
        const int chunks = (frames * config.featureStepMs + kChunkMs - 1) / kChunkMs;
        std::mt19937 generator(42);
        std::normal_distribution<float> quietRoom(0.0f, 25.0f);
        std::array<int16_t, kSampleRate * kChunkMs / 1000> chunk{};
        for (int i = 0; i < chunks; ++i) {
            for (auto& sample : chunk) sample = static_cast<int16_t>(quietRoom(generator));
            (void)engine_.processAudio(chunk.data(), chunk.size());
        }
    }

    Detection process(const int16_t* pcm, size_t n) override {
        const bool fired = engine_.processAudio(pcm, n);
        return {fired, fired ? 1.0f : 0.0f};
    }

    void reset() override { engine_.reset(); }

  private:
    static constexpr int kChunkMs = 10;
    // The feature extractor emits its first frame one analysis window late; cover that and more.
    static constexpr int kPrimeMarginFrames = 100;

    MicroWakeWordEngine engine_;
};

} // namespace

std::unique_ptr<Detector> createMicroWakeWordDetector(const uint8_t* model, size_t modelSize,
                                                      const MicroWakeWordConfig& config) {
    if (model == nullptr || modelSize == 0) return nullptr;
    if (config.featureStepMs <= 0 || config.slidingWindowSize <= 0) return nullptr;
    if (!(config.probabilityCutoff > 0.0f && config.probabilityCutoff <= 1.0f)) return nullptr;
    auto detector = std::make_unique<MicroWakeWordDetector>(model, modelSize, config);
    if (!detector->isInitialized()) return nullptr;
    // Prime before the cascade sees any PCM so timestamps and pre-roll start at capture.
    detector->prime(config);
    return detector;
}

} // namespace alamos_wake
