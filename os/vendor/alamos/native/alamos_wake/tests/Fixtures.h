#pragma once

#include <android-base/file.h>
#include <gtest/gtest.h>

#include <algorithm>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <ostream>
#include <string>
#include <vector>

#include "alamos_wake/MicroWakeWordDetector.h"
#include "alamos_wake/Stage.h"

// Audio and file helpers shared by the detector tests.
namespace alamos_wake {
inline constexpr size_t kChunk = 160; // 10 ms

// Reads a file installed beside the test binary, by its path relative to that directory.
inline std::string readFile(const std::string& relativePath) {
    std::string bytes;
    const std::string path = android::base::GetExecutableDirectory() + "/" + relativePath;
    EXPECT_TRUE(android::base::ReadFileToString(path, &bytes)) << path;
    return bytes;
}

inline std::string readFixture(const std::string& name) {
    return readFile("tests/data/" + name);
}

inline std::string valueAfter(const std::string& json, const std::string& key) {
    const size_t at = json.find("\"" + key + "\"");
    if (at == std::string::npos) {
        ADD_FAILURE() << "manifest has no " << key;
        return {};
    }
    return json.substr(json.find_first_not_of(" \t\r\n\"", json.find(':', at) + 1));
}

inline double numberField(const std::string& json, const std::string& key) {
    return std::strtod(valueAfter(json, key).c_str(), nullptr);
}

inline std::string stringField(const std::string& json, const std::string& key) {
    const std::string value = valueAfter(json, key);
    return value.substr(0, value.find('"'));
}

inline constexpr char kHeyAlamos[] = "hey_alamos";
inline constexpr const char* kBundledPhrases[] = {kHeyAlamos};

struct PhraseClip {
    const char* phrase;
    const char* clip;
};

inline void PrintTo(const PhraseClip& param, std::ostream* out) {
    *out << param.phrase << " " << param.clip;
}

inline std::string bundledManifest(const std::string& phrase) {
    return readFile("wake/" + phrase + ".json");
}

inline std::unique_ptr<Detector> bundledDetector(const std::string& phrase, float probabilityCutoff,
                                                 int slidingWindowSize) {
    const std::string manifest = bundledManifest(phrase);
    const std::string model = readFile("wake/" + stringField(manifest, "model"));
    const MicroWakeWordConfig config = {
            .featureStepMs = static_cast<int>(numberField(manifest, "feature_step_size")),
            .probabilityCutoff = probabilityCutoff,
            .slidingWindowSize = slidingWindowSize};
    return createMicroWakeWordDetector(reinterpret_cast<const uint8_t*>(model.data()),
                                       model.size(), config);
}

inline std::unique_ptr<Detector> bundledDetector(const std::string& phrase) {
    const std::string manifest = bundledManifest(phrase);
    return bundledDetector(phrase, static_cast<float>(numberField(manifest, "probability_cutoff")),
                           static_cast<int>(numberField(manifest, "sliding_window_size")));
}

struct BundledVerifier {
    std::string model;
    float threshold;
    float detectorCutoff;
    int detectorWindow;
};

inline BundledVerifier readBundledVerifier(const std::string& phrase) {
    const std::string manifest = readFile("wake/" + phrase + "_verifier.json");
    return {.model = readFile("wake/" + stringField(manifest, "model")),
            .threshold = static_cast<float>(numberField(manifest, "threshold")),
            .detectorCutoff = static_cast<float>(numberField(manifest, "probability_cutoff")),
            .detectorWindow = static_cast<int>(numberField(manifest, "sliding_window_size"))};
}

inline std::string hostRuntimeLibrary() {
#ifdef __APPLE__
    const char name[] = "libonnxruntime.dylib";
#else
    const char name[] = "libonnxruntime.so";
#endif
    return android::base::GetExecutableDirectory() + "/tests/runtime/" + name;
}

// Returns the samples of a 16 kHz mono 16-bit WAV file, skipping any other chunk.
inline std::vector<int16_t> readWav(const std::string& name) {
    const std::string bytes = readFixture(name);
    size_t offset = 12; // "RIFF", size, "WAVE"
    while (offset + 8 <= bytes.size()) {
        uint32_t size;
        std::memcpy(&size, bytes.data() + offset + 4, sizeof(size));
        if (bytes.compare(offset, 4, "data") == 0) {
            std::vector<int16_t> pcm(std::min<size_t>(size, bytes.size() - offset - 8) / 2);
            std::memcpy(pcm.data(), bytes.data() + offset + 8, pcm.size() * 2);
            return pcm;
        }
        offset += 8 + size + (size % 2);
    }
    ADD_FAILURE() << "no data chunk in " << name;
    return {};
}

// Feeds the audio in 10 ms chunks and returns how many times the detector fired.
inline int countDetections(Detector& detector, const std::vector<int16_t>& pcm) {
    int detections = 0;
    for (size_t offset = 0; offset + kChunk <= pcm.size(); offset += kChunk) {
        if (detector.process(pcm.data() + offset, kChunk).fired) detections++;
    }
    return detections;
}

inline std::vector<int16_t> silence(int seconds) {
    return std::vector<int16_t>(static_cast<size_t>(seconds) * kSampleRate, 0);
}

// Uniform noise from a fixed-seed generator, so every run sees the same samples.
inline std::vector<int16_t> noise(int seconds, int amplitude) {
    std::vector<int16_t> pcm(static_cast<size_t>(seconds) * kSampleRate);
    uint32_t state = 12345;
    for (int16_t& sample : pcm) {
        state = state * 1664525u + 1013904223u;
        sample = static_cast<int16_t>(static_cast<int>(state >> 16) % (2 * amplitude) - amplitude);
    }
    return pcm;
}

// The engine cannot fire during its first 3 s, so the phrase follows 4 s of quiet room noise.
inline std::vector<int16_t> afterLeadIn(const std::vector<int16_t>& phrase) {
    std::vector<int16_t> pcm = noise(4, 30);
    pcm.insert(pcm.end(), phrase.begin(), phrase.end());
    const std::vector<int16_t> tail = noise(1, 30);
    pcm.insert(pcm.end(), tail.begin(), tail.end());
    return pcm;
}

} // namespace alamos_wake
