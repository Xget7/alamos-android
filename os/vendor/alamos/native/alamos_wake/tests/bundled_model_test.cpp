#include "alamos_wake/MicroWakeWordDetector.h"

#include <gtest/gtest.h>

#include <memory>
#include <string>

#include "Fixtures.h"

namespace alamos_wake {
namespace {
class BundledModelTest : public ::testing::TestWithParam<const char*> {};

TEST_P(BundledModelTest, ManifestDescribesAMicroWakeWordV2Model) {
    const std::string manifest = bundledManifest(GetParam());

    EXPECT_EQ(stringField(manifest, "type"), "micro");
    EXPECT_EQ(numberField(manifest, "version"), 2);
}

class BundledModelPhraseTest : public ::testing::TestWithParam<PhraseClip> {};

TEST_P(BundledModelPhraseTest, FiresOnceOnItsPhraseImmediatelyAfterCreation) {
    std::unique_ptr<Detector> detector = bundledDetector(GetParam().phrase);
    ASSERT_NE(detector, nullptr);

    EXPECT_EQ(countDetections(*detector, readWav(GetParam().clip)), 1);
}

INSTANTIATE_TEST_SUITE_P(Voices, BundledModelPhraseTest,
                         ::testing::Values(PhraseClip{kHeyAlamos, "hey_alamos_samantha.wav"},
                                           PhraseClip{kHeyAlamos, "hey_alamos_karen.wav"}));

class BundledModelStreamTest : public ::testing::TestWithParam<PhraseClip> {};

TEST_P(BundledModelStreamTest, DetectsSixPhrasesTwoSecondsApartOnOneStream) {
    auto detector = bundledDetector(GetParam().phrase);
    ASSERT_NE(detector, nullptr);
    auto phrase = readWav(GetParam().clip);
    const size_t twoSeconds = 2 * kSampleRate;
    ASSERT_LT(phrase.size(), twoSeconds);
    phrase.resize(twoSeconds);
    EXPECT_EQ(countDetections(*detector, noise(4, 30)), 0);
    for (int repeat = 0; repeat < 6; ++repeat) {
        EXPECT_EQ(countDetections(*detector, phrase), 1) << repeat;
    }
}

INSTANTIATE_TEST_SUITE_P(Voices, BundledModelStreamTest,
                         ::testing::Values(PhraseClip{kHeyAlamos, "hey_alamos_samantha.wav"}));

class BundledModelQuietTest : public ::testing::TestWithParam<PhraseClip> {};

TEST_P(BundledModelQuietTest, StaysQuietOnOtherSpeech) {
    std::unique_ptr<Detector> detector = bundledDetector(GetParam().phrase);
    ASSERT_NE(detector, nullptr);

    EXPECT_EQ(countDetections(*detector, afterLeadIn(readWav(GetParam().clip))), 0);
}

INSTANTIATE_TEST_SUITE_P(Clips, BundledModelQuietTest,
                         ::testing::Values(PhraseClip{kHeyAlamos, "unrelated_samantha.wav"}));

TEST_P(BundledModelTest, StaysQuietOnSilenceAndLoudNoise) {
    std::unique_ptr<Detector> detector = bundledDetector(GetParam());
    ASSERT_NE(detector, nullptr);

    EXPECT_EQ(countDetections(*detector, silence(60)), 0);
    EXPECT_EQ(countDetections(*detector, noise(60, 8000)), 0);
}

INSTANTIATE_TEST_SUITE_P(Phrases, BundledModelTest, ::testing::ValuesIn(kBundledPhrases));

} // namespace
} // namespace alamos_wake
