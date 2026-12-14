#include "alamos_wake/OnnxVerifier.h"

#include <gtest/gtest.h>

#include <memory>
#include <string>
#include <utility>
#include <vector>

#include "Fixtures.h"
#include "alamos_wake/Cascade.h"

namespace alamos_wake {
namespace {
std::unique_ptr<Verifier> bundledVerifier(const std::string& phrase) {
    const BundledVerifier bundled = readBundledVerifier(phrase);
    return createOnnxVerifier(reinterpret_cast<const uint8_t*>(bundled.model.data()),
                              bundled.model.size(), hostRuntimeLibrary().c_str());
}

Cascade bundledCascade(const std::string& phrase) {
    const BundledVerifier bundled = readBundledVerifier(phrase);
    std::unique_ptr<Verifier> verifier = bundledVerifier(phrase);
    EXPECT_NE(verifier, nullptr);
    return Cascade(bundledDetector(phrase, bundled.detectorCutoff, bundled.detectorWindow),
                   std::move(verifier),
                   {.stage2Threshold = bundled.threshold, .cooldownMs = 1500, .preRollMs = 2000});
}

int countActivations(Cascade& cascade, const std::vector<int16_t>& pcm) {
    int activations = 0;
    for (size_t offset = 0; offset + kChunk <= pcm.size(); offset += kChunk) {
        if (cascade.feed(pcm.data() + offset, kChunk).fired) activations++;
    }
    return activations;
}

TEST(OnnxVerifierTest, RejectsBytesThatAreNotAModel) {
    const std::string bytes = "not a model";

    EXPECT_EQ(createOnnxVerifier(reinterpret_cast<const uint8_t*>(bytes.data()), bytes.size(),
                                 hostRuntimeLibrary().c_str()),
              nullptr);
}

class BundledVerifierTest : public ::testing::TestWithParam<const char*> {};

TEST_P(BundledVerifierTest, ReturnsNullWithoutTheRuntimeLibrary) {
    const BundledVerifier bundled = readBundledVerifier(GetParam());

    EXPECT_EQ(createOnnxVerifier(reinterpret_cast<const uint8_t*>(bundled.model.data()),
                                 bundled.model.size(), "libalamos-no-such-runtime.so"),
              nullptr);
}

TEST_P(BundledVerifierTest, ScoresSilenceAndShortAudioBelowTheThreshold) {
    std::unique_ptr<Verifier> verifier = bundledVerifier(GetParam());
    ASSERT_NE(verifier, nullptr);
    const float threshold = readBundledVerifier(GetParam()).threshold;

    EXPECT_LT(verifier->score(silence(2).data(), kVerifierSamples), threshold);
    EXPECT_LT(verifier->score(noise(1, 30).data(), kSampleRate), threshold);
    EXPECT_LT(verifier->score(nullptr, 0), threshold);
}

TEST_P(BundledVerifierTest, ScoresTheNewestTwoSecondsOfLongerAudio) {
    std::unique_ptr<Verifier> verifier = bundledVerifier(GetParam());
    ASSERT_NE(verifier, nullptr);
    std::vector<int16_t> tail = noise(2, 900);
    std::vector<int16_t> longer = noise(1, 9000);
    longer.insert(longer.end(), tail.begin(), tail.end());

    EXPECT_FLOAT_EQ(verifier->score(longer.data(), longer.size()),
                    verifier->score(tail.data(), tail.size()));
}

INSTANTIATE_TEST_SUITE_P(Phrases, BundledVerifierTest, ::testing::ValuesIn(kBundledPhrases));

class BundledCascadeWakeTest : public ::testing::TestWithParam<PhraseClip> {};

TEST_P(BundledCascadeWakeTest, ActivatesOnceOnItsPhrase) {
    Cascade cascade = bundledCascade(GetParam().phrase);

    EXPECT_EQ(countActivations(cascade, afterLeadIn(readWav(GetParam().clip))), 1);
}

INSTANTIATE_TEST_SUITE_P(Voices, BundledCascadeWakeTest,
                         ::testing::Values(PhraseClip{kHeyAlamos, "hey_alamos_samantha.wav"},
                                           PhraseClip{kHeyAlamos, "hey_alamos_karen.wav"}));

class BundledCascadeQuietTest : public ::testing::TestWithParam<PhraseClip> {};

TEST_P(BundledCascadeQuietTest, StaysQuietOnOtherSpeech) {
    Cascade cascade = bundledCascade(GetParam().phrase);

    EXPECT_EQ(countActivations(cascade, afterLeadIn(readWav(GetParam().clip))), 0);
}

INSTANTIATE_TEST_SUITE_P(Clips, BundledCascadeQuietTest,
                         ::testing::Values(PhraseClip{kHeyAlamos, "hey_lou_samantha.wav"},
                                           PhraseClip{kHeyAlamos, "unrelated_samantha.wav"}));

class BundledCascadeTest : public ::testing::TestWithParam<const char*> {};

TEST_P(BundledCascadeTest, StaysQuietOnSilenceAndLoudNoise) {
    Cascade cascade = bundledCascade(GetParam());

    EXPECT_EQ(countActivations(cascade, silence(60)), 0);
    EXPECT_EQ(countActivations(cascade, noise(60, 8000)), 0);
}

INSTANTIATE_TEST_SUITE_P(Phrases, BundledCascadeTest, ::testing::ValuesIn(kBundledPhrases));

}
}
