#include "alamos_wake/MicroWakeWordDetector.h"

#include <gtest/gtest.h>

#include <memory>
#include <string>
#include <vector>

#include "Fixtures.h"

namespace alamos_wake {
namespace {

std::string heyAlamosModel() {
    return readFile("wake/" + stringField(bundledManifest(kHeyAlamos), "model"));
}

MicroWakeWordConfig heyAlamosConfig() {
    const std::string manifest = bundledManifest(kHeyAlamos);
    return {.featureStepMs = static_cast<int>(numberField(manifest, "feature_step_size")),
            .probabilityCutoff = static_cast<float>(numberField(manifest, "probability_cutoff")),
            .slidingWindowSize = static_cast<int>(numberField(manifest, "sliding_window_size"))};
}

TEST(MicroWakeWordDetectorTest, FiresAgainAfterReset) {
    std::unique_ptr<Detector> detector = bundledDetector(kHeyAlamos);
    ASSERT_NE(detector, nullptr);
    const std::vector<int16_t> pcm = afterLeadIn(readWav("hey_alamos_samantha.wav"));

    EXPECT_EQ(countDetections(*detector, pcm), 1);
    detector->reset();
    EXPECT_EQ(countDetections(*detector, pcm), 1);
}

TEST(MicroWakeWordDetectorTest, RejectsATruncatedModel) {
    const std::string model = heyAlamosModel();

    EXPECT_EQ(createMicroWakeWordDetector(reinterpret_cast<const uint8_t*>(model.data()),
                                          model.size() / 2, heyAlamosConfig()),
              nullptr);
}

TEST(MicroWakeWordDetectorTest, RejectsBytesThatAreNotAModel) {
    const std::vector<uint8_t> garbage(4096, 0x5a);

    EXPECT_EQ(createMicroWakeWordDetector(garbage.data(), garbage.size(), heyAlamosConfig()),
              nullptr);
}

TEST(MicroWakeWordDetectorTest, RejectsAConfigOutOfRange) {
    const std::string model = heyAlamosModel();
    const auto* bytes = reinterpret_cast<const uint8_t*>(model.data());
    const MicroWakeWordConfig valid = heyAlamosConfig();

    ASSERT_NE(createMicroWakeWordDetector(bytes, model.size(), valid), nullptr);
    for (const MicroWakeWordConfig& config :
         {MicroWakeWordConfig{0, valid.probabilityCutoff, valid.slidingWindowSize},
          MicroWakeWordConfig{valid.featureStepMs, 0.0f, valid.slidingWindowSize},
          MicroWakeWordConfig{valid.featureStepMs, 1.5f, valid.slidingWindowSize},
          MicroWakeWordConfig{valid.featureStepMs, valid.probabilityCutoff, 0}}) {
        EXPECT_EQ(createMicroWakeWordDetector(bytes, model.size(), config), nullptr);
    }
}

TEST(MicroWakeWordDetectorTest, RejectsAnEmptyModel) {
    EXPECT_EQ(createMicroWakeWordDetector(nullptr, 0, heyAlamosConfig()), nullptr);
}

} // namespace
} // namespace alamos_wake
