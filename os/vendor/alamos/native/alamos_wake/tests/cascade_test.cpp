#include "alamos_wake/Cascade.h"

#include <gtest/gtest.h>

#include <limits>
#include <memory>
#include <set>
#include <utility>
#include <vector>

#include "Fixtures.h"

namespace alamos_wake {
namespace {

// Fires on the chunk numbers it is given, counting from zero.
class ScriptedDetector : public Detector {
  public:
    explicit ScriptedDetector(std::set<int> firingChunks) : firingChunks_(std::move(firingChunks)) {}

    Detection process(const int16_t*, size_t) override {
        const bool fired = firingChunks_.count(chunk_++) > 0;
        return {fired, fired ? 0.9f : 0.1f};
    }

    void reset() override {}

  private:
    std::set<int> firingChunks_;
    int chunk_ = 0;
};

struct VerifierLog {
    int calls = 0;
    std::vector<int16_t> lastInput;
};

class ScriptedVerifier : public Verifier {
  public:
    ScriptedVerifier(float score, VerifierLog* log) : score_(score), log_(log) {}

    float score(const int16_t* pcm, size_t n) override {
        log_->calls++;
        log_->lastInput.assign(pcm, pcm + n);
        return score_;
    }

  private:
    float score_;
    VerifierLog* log_;
};

class CascadeTest : public ::testing::Test {
  protected:
    Cascade make(std::set<int> firingChunks, float verifierScore, CascadeConfig config) {
        return Cascade(std::make_unique<ScriptedDetector>(std::move(firingChunks)),
                       std::make_unique<ScriptedVerifier>(verifierScore, &log_), config);
    }

    // Feeds chunks whose samples count up from zero and returns every activation.
    std::vector<Activation> feedChunks(Cascade& cascade, int chunks) {
        std::vector<Activation> fired;
        std::vector<int16_t> pcm(kChunk);
        for (int c = 0; c < chunks; c++) {
            for (int16_t& sample : pcm) sample = static_cast<int16_t>(next_++ % 30000);
            const Activation activation = cascade.feed(pcm.data(), pcm.size());
            if (activation.fired) fired.push_back(activation);
        }
        return fired;
    }

    VerifierLog log_;
    int64_t next_ = 0;
};

const CascadeConfig kConfig = {.stage2Threshold = 0.5f, .cooldownMs = 1500, .preRollMs = 2000};

TEST_F(CascadeTest, FiresWhenStage1FiresAndStage2Passes) {
    Cascade cascade = make({10}, 0.8f, kConfig);

    const std::vector<Activation> fired = feedChunks(cascade, 20);

    ASSERT_EQ(fired.size(), 1u);
    EXPECT_EQ(fired[0].sampleIndex, 11 * static_cast<int64_t>(kChunk));
    EXPECT_FLOAT_EQ(fired[0].stage1Score, 0.9f);
    EXPECT_FLOAT_EQ(fired[0].stage2Score, 0.8f);
}

TEST_F(CascadeTest, DoesNotFireWhenStage2Rejects) {
    Cascade cascade = make({10}, 0.2f, kConfig);

    EXPECT_TRUE(feedChunks(cascade, 20).empty());
    EXPECT_EQ(log_.calls, 1);
}

TEST_F(CascadeTest, ReportsARejectedTriggerWithItsScore) {
    Cascade cascade = make({1}, 0.2f, kConfig);
    std::vector<int16_t> pcm(kChunk);

    const Activation quiet = cascade.feed(pcm.data(), pcm.size());
    const Activation rejected = cascade.feed(pcm.data(), pcm.size());

    EXPECT_FALSE(quiet.triggered);
    EXPECT_TRUE(rejected.triggered);
    EXPECT_FALSE(rejected.fired);
    EXPECT_FLOAT_EQ(rejected.stage2Score, 0.2f);
}

TEST_F(CascadeTest, DoesNotRunStage2WhileStage1IsQuiet) {
    Cascade cascade = make({}, 0.8f, kConfig);

    EXPECT_TRUE(feedChunks(cascade, 50).empty());
    EXPECT_EQ(log_.calls, 0);
}

TEST_F(CascadeTest, Stage1DecidesAloneWithoutAVerifier) {
    Cascade cascade(std::make_unique<ScriptedDetector>(std::set<int>{10, 60, 200}), nullptr,
                    kConfig);

    const std::vector<Activation> fired = feedChunks(cascade, 220);

    ASSERT_EQ(fired.size(), 2u);
    EXPECT_EQ(fired[0].sampleIndex, 11 * static_cast<int64_t>(kChunk));
    EXPECT_EQ(fired[1].sampleIndex, 201 * static_cast<int64_t>(kChunk));
    EXPECT_FLOAT_EQ(fired[0].stage2Score, 0.0f);
}

TEST_F(CascadeTest, ScoreAtTheThresholdPasses) {
    Cascade cascade = make({10}, 0.5f, kConfig);

    EXPECT_EQ(feedChunks(cascade, 20).size(), 1u);
}

TEST_F(CascadeTest, ScoreThatIsNotANumberIsRejected) {
    Cascade cascade = make({10}, std::numeric_limits<float>::quiet_NaN(), kConfig);

    EXPECT_TRUE(feedChunks(cascade, 20).empty());
    EXPECT_EQ(log_.calls, 1);
}

TEST_F(CascadeTest, ScoreThatIsInfiniteIsRejected) {
    Cascade cascade = make({10}, std::numeric_limits<float>::infinity(), kConfig);

    EXPECT_TRUE(feedChunks(cascade, 20).empty());
}

TEST_F(CascadeTest, ThresholdThatIsNotANumberRejectsEveryScore) {
    CascadeConfig config = kConfig;
    config.stage2Threshold = std::numeric_limits<float>::quiet_NaN();
    Cascade cascade = make({10}, 0.99f, config);

    EXPECT_TRUE(feedChunks(cascade, 20).empty());
}

TEST_F(CascadeTest, Stage2SeesTheNewestPreRollInOrder) {
    const CascadeConfig config = {.stage2Threshold = 0.5f, .cooldownMs = 1500, .preRollMs = 100};
    Cascade cascade = make({20}, 0.8f, config);

    feedChunks(cascade, 21);

    ASSERT_EQ(log_.lastInput.size(), 1600u);
    EXPECT_EQ(log_.lastInput.front(), 21 * 160 - 1600);
    EXPECT_EQ(log_.lastInput.back(), 21 * 160 - 1);
}

TEST_F(CascadeTest, Stage2GetsOnlyWhatExistsWhenStage1FiresEarly) {
    Cascade cascade = make({2}, 0.8f, kConfig);

    feedChunks(cascade, 3);

    EXPECT_EQ(log_.lastInput.size(), 3 * kChunk);
}

TEST_F(CascadeTest, Stage2RunsOncePerStage1Episode) {
    Cascade cascade = make({10, 11, 12, 13, 14}, 0.2f, kConfig);

    feedChunks(cascade, 30);

    EXPECT_EQ(log_.calls, 1);
}

TEST_F(CascadeTest, SecondPhraseInsideTheCooldownIsIgnored) {
    Cascade cascade = make({10, 60, 200}, 0.8f, kConfig);

    const std::vector<Activation> fired = feedChunks(cascade, 220);

    ASSERT_EQ(fired.size(), 2u);
    EXPECT_EQ(fired[0].sampleIndex, 11 * static_cast<int64_t>(kChunk));
    EXPECT_EQ(fired[1].sampleIndex, 201 * static_cast<int64_t>(kChunk));
    EXPECT_EQ(log_.calls, 2);
}

TEST_F(CascadeTest, PhraseRightAfterTheCooldownFires) {
    // 1500 ms of cooldown is 150 chunks, counted from the end of chunk 10.
    Cascade cascade = make({10, 160}, 0.8f, kConfig);

    EXPECT_EQ(feedChunks(cascade, 170).size(), 2u);
}

TEST_F(CascadeTest, CopyPreRollReturnsTheNewestAudio) {
    const CascadeConfig config = {.stage2Threshold = 0.5f, .cooldownMs = 1500, .preRollMs = 100};
    Cascade cascade = make({}, 0.8f, config);
    feedChunks(cascade, 30);

    std::vector<int16_t> out(4000);
    out.resize(cascade.copyPreRoll(out.data(), out.size()));

    ASSERT_EQ(out.size(), 1600u);
    EXPECT_EQ(out.front(), 30 * 160 - 1600);
    EXPECT_EQ(out.back(), 30 * 160 - 1);
}

} // namespace
} // namespace alamos_wake
