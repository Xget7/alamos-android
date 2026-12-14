#include "alamos_wake/OnnxVerifier.h"

#include <dlfcn.h>
#ifdef __ANDROID__
#include <android/log.h>
#endif

#include <algorithm>
#include <array>
#include <cstdio>
#include <vector>

#include "onnxruntime_c_api.h"

namespace alamos_wake {
namespace {
constexpr char kInputName[] = "audio";
constexpr char kOutputName[] = "score";

void logFailure(const char* message) {
#ifdef __ANDROID__
    __android_log_print(ANDROID_LOG_ERROR, "AlamosWake", "verifier: %s", message);
#else
    std::fprintf(stderr, "verifier: %s\n", message);
#endif
}

void logLoadFailure() {
    const char* error = dlerror();
    logFailure(error != nullptr ? error : "the runtime library did not load");
}

const OrtApi* loadApi(const char* runtimeLibrary) {
    void* library = dlopen(runtimeLibrary, RTLD_NOW | RTLD_LOCAL);
    if (library == nullptr) {
        logLoadFailure();
        return nullptr;
    }
    using GetApiBase = const OrtApiBase* (*)();
    const auto getApiBase = reinterpret_cast<GetApiBase>(dlsym(library, "OrtGetApiBase"));
    if (getApiBase == nullptr) {
        logLoadFailure();
        return nullptr;
    }
    const OrtApi* api = getApiBase()->GetApi(ORT_API_VERSION);
    if (api == nullptr) logFailure("the runtime does not have the API version of this build");
    return api;
}

class OnnxVerifier : public Verifier {
  public:
    explicit OnnxVerifier(const OrtApi* api) : api_(api), audio_(kVerifierSamples) {}

    ~OnnxVerifier() override {
        if (input_ != nullptr) api_->ReleaseValue(input_);
        if (session_ != nullptr) api_->ReleaseSession(session_);
        if (env_ != nullptr) api_->ReleaseEnv(env_);
    }

    bool load(const uint8_t* model, size_t modelSize) {
        OrtSessionOptions* options = nullptr;
        OrtMemoryInfo* memory = nullptr;
        const bool loaded =
                ok(api_->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "alamos_wake", &env_)) &&
                ok(api_->CreateSessionOptions(&options)) &&
                ok(api_->SetIntraOpNumThreads(options, 1)) &&
                ok(api_->SetSessionGraphOptimizationLevel(options, ORT_ENABLE_ALL)) &&
                ok(api_->CreateSessionFromArray(env_, model, modelSize, options, &session_)) &&
                ok(api_->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memory)) &&
                ok(api_->CreateTensorWithDataAsOrtValue(
                        memory, audio_.data(), audio_.size() * sizeof(float), kShape.data(),
                        kShape.size(), ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &input_));
        if (memory != nullptr) api_->ReleaseMemoryInfo(memory);
        if (options != nullptr) api_->ReleaseSessionOptions(options);
        return loaded && run(nullptr);
    }

    float score(const int16_t* pcm, size_t n) override {
        const size_t used = std::min(n, audio_.size());
        const size_t lead = audio_.size() - used;
        std::fill_n(audio_.begin(), lead, 0.0f);
        const int16_t* newest = n == 0 ? nullptr : pcm + (n - used);
        for (size_t i = 0; i < used; i++) audio_[lead + i] = static_cast<float>(newest[i]) / 32768.0f;

        float result = 0.0f;
        return run(&result) ? result : 0.0f;
    }

  private:
    static constexpr std::array<int64_t, 2> kShape = {1, static_cast<int64_t>(kVerifierSamples)};

    bool ok(OrtStatus* status) const {
        if (status == nullptr) return true;
        logFailure(api_->GetErrorMessage(status));
        api_->ReleaseStatus(status);
        return false;
    }

    bool run(float* result) {
        const char* inputNames[] = {kInputName};
        const char* outputNames[] = {kOutputName};
        OrtValue* output = nullptr;
        if (!ok(api_->Run(session_, nullptr, inputNames, &input_, 1, outputNames, 1, &output))) {
            return false;
        }
        OrtTensorTypeAndShapeInfo* info = nullptr;
        size_t count = 0;
        ONNXTensorElementDataType type = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
        float* scores = nullptr;
        const bool described = ok(api_->GetTensorTypeAndShape(output, &info)) &&
                               ok(api_->GetTensorElementType(info, &type)) &&
                               ok(api_->GetTensorShapeElementCount(info, &count));
        const bool oneFloat =
                described && type == ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT && count == 1;
        if (described && !oneFloat) logFailure("the score output is not one float");
        const bool read = oneFloat && ok(api_->GetTensorMutableData(
                                              output, reinterpret_cast<void**>(&scores)));
        if (read && result != nullptr) *result = scores[0];
        if (info != nullptr) api_->ReleaseTensorTypeAndShapeInfo(info);
        api_->ReleaseValue(output);
        return read;
    }

    const OrtApi* api_;
    std::vector<float> audio_;
    OrtEnv* env_ = nullptr;
    OrtSession* session_ = nullptr;
    OrtValue* input_ = nullptr;
};

}

std::unique_ptr<Verifier> createOnnxVerifier(const uint8_t* model, size_t modelSize,
                                             const char* runtimeLibrary) {
    if (model == nullptr || modelSize == 0 || runtimeLibrary == nullptr) return nullptr;
    const OrtApi* api = loadApi(runtimeLibrary);
    if (api == nullptr) return nullptr;
    auto verifier = std::make_unique<OnnxVerifier>(api);
    if (!verifier->load(model, modelSize)) return nullptr;
    return verifier;
}

}
