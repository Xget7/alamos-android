#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iterator>
#include <memory>
#include <string>
#include <utility>
#include <vector>

#include "alamos_wake/Cascade.h"
#include "alamos_wake/MicroWakeWordDetector.h"
#include "alamos_wake/OnnxVerifier.h"

namespace {
std::string readAll(const char* path) {
    std::ifstream file(path, std::ios::binary);
    return std::string(std::istreambuf_iterator<char>(file), {});
}

}

int main(int argc, char** argv) {
    if (argc != 5 && argc != 8) {
        std::fprintf(stderr, "usage: %s <detector.tflite> <feature step ms> <cutoff> <window>"
                             " [<verifier.onnx> <threshold> <runtime library>]\n", argv[0]);
        return 2;
    }
    const std::string detectorModel = readAll(argv[1]);
    std::unique_ptr<alamos_wake::Detector> detector = alamos_wake::createMicroWakeWordDetector(
            reinterpret_cast<const uint8_t*>(detectorModel.data()), detectorModel.size(),
            {std::atoi(argv[2]), static_cast<float>(std::atof(argv[3])), std::atoi(argv[4])});
    if (detector == nullptr) {
        std::fprintf(stderr, "The detector rejected the model or its settings\n");
        return 1;
    }
    std::unique_ptr<alamos_wake::Verifier> verifier;
    float threshold = 0.0f;
    if (argc == 8) {
        const std::string verifierModel = readAll(argv[5]);
        threshold = static_cast<float>(std::atof(argv[6]));
        verifier = alamos_wake::createOnnxVerifier(
                reinterpret_cast<const uint8_t*>(verifierModel.data()), verifierModel.size(), argv[7]);
        if (verifier == nullptr) {
            std::fprintf(stderr, "The verifier did not load\n");
            return 1;
        }
    }
    alamos_wake::Cascade cascade(std::move(detector), std::move(verifier),
                               {.stage2Threshold = threshold, .cooldownMs = 1500, .preRollMs = 2000});

    std::vector<int16_t> chunk(alamos_wake::kSampleRate / 100);
    while (std::fread(chunk.data(), sizeof(int16_t), chunk.size(), stdin) == chunk.size()) {
        const auto before = std::chrono::steady_clock::now();
        const alamos_wake::Activation activation = cascade.feed(chunk.data(), chunk.size());
        if (!activation.triggered) continue;
        const auto micros = std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - before).count();
        std::printf("%lld %d %.4f %lld\n", static_cast<long long>(activation.sampleIndex),
                    activation.fired ? 1 : 0, activation.stage2Score, static_cast<long long>(micros));
    }
    return 0;
}
