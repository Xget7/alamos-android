#include "alamos_wake/PcmRing.h"

#include <gtest/gtest.h>

#include <vector>

namespace alamos_wake {
namespace {

std::vector<int16_t> latest(const PcmRing& ring, size_t capacity) {
    std::vector<int16_t> out(capacity);
    out.resize(ring.copyLatest(out.data(), out.size()));
    return out;
}

TEST(PcmRingTest, EmptyRingReturnsNothing) {
    PcmRing ring(4);
    EXPECT_TRUE(latest(ring, 4).empty());
}

TEST(PcmRingTest, ReturnsEverythingBelowCapacityInOrder) {
    PcmRing ring(4);
    const int16_t pcm[] = {1, 2, 3};
    ring.push(pcm, 3);
    EXPECT_EQ(latest(ring, 4), (std::vector<int16_t>{1, 2, 3}));
}

TEST(PcmRingTest, KeepsTheNewestSamplesAcrossTheWrap) {
    PcmRing ring(4);
    const int16_t first[] = {1, 2, 3};
    const int16_t second[] = {4, 5, 6};
    ring.push(first, 3);
    ring.push(second, 3);
    EXPECT_EQ(latest(ring, 4), (std::vector<int16_t>{3, 4, 5, 6}));
}

TEST(PcmRingTest, SmallOutputGetsTheNewestSamples) {
    PcmRing ring(4);
    const int16_t pcm[] = {1, 2, 3, 4, 5};
    ring.push(pcm, 5);
    EXPECT_EQ(latest(ring, 2), (std::vector<int16_t>{4, 5}));
}

TEST(PcmRingTest, PushLargerThanCapacityKeepsItsTail) {
    PcmRing ring(3);
    const int16_t pcm[] = {1, 2, 3, 4, 5, 6, 7};
    ring.push(pcm, 7);
    EXPECT_EQ(latest(ring, 3), (std::vector<int16_t>{5, 6, 7}));
}

TEST(PcmRingTest, ZeroCapacityStoresNothing) {
    PcmRing ring(0);
    const int16_t pcm[] = {1, 2};
    ring.push(pcm, 2);
    EXPECT_TRUE(latest(ring, 2).empty());
}

} // namespace
} // namespace alamos_wake
