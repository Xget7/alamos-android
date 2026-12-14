#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace alamos_wake {

// Keeps the most recent `capacity` samples of a PCM stream.
class PcmRing {
  public:
    explicit PcmRing(size_t capacity) : buffer_(capacity) {}

    void push(const int16_t* pcm, size_t n) {
        const size_t capacity = buffer_.size();
        if (capacity == 0) return;
        if (n >= capacity) {
            std::copy_n(pcm + (n - capacity), capacity, buffer_.begin());
            next_ = 0;
            size_ = capacity;
            return;
        }
        const size_t untilEnd = std::min(n, capacity - next_);
        std::copy_n(pcm, untilEnd, buffer_.begin() + next_);
        std::copy_n(pcm + untilEnd, n - untilEnd, buffer_.begin());
        next_ = (next_ + n) % capacity;
        size_ = std::min(size_ + n, capacity);
    }

    // Copies the newest samples, oldest first, and returns how many were copied.
    size_t copyLatest(int16_t* out, size_t capacity) const {
        const size_t n = std::min(size_, capacity);
        if (n == 0) return 0;
        const size_t start = (next_ + buffer_.size() - n) % buffer_.size();
        const size_t untilEnd = std::min(n, buffer_.size() - start);
        std::copy_n(buffer_.begin() + start, untilEnd, out);
        std::copy_n(buffer_.begin(), n - untilEnd, out + untilEnd);
        return n;
    }

  private:
    std::vector<int16_t> buffer_;
    size_t next_ = 0;
    size_t size_ = 0;
};

} // namespace alamos_wake
