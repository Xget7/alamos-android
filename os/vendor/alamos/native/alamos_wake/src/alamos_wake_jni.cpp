#include <android/log.h>
#include <jni.h>

#include <chrono>
#include <cmath>
#include <iterator>
#include <memory>
#include <utility>

#include "alamos_wake/Cascade.h"
#include "alamos_wake/MicroWakeWordDetector.h"
#include "alamos_wake/OnnxVerifier.h"

namespace {
using alamos_wake::Cascade;

constexpr char kRuntimeLibrary[] = "libonnxruntime.so";
constexpr char kLogTag[] = "AlamosWake";
constexpr char kEngineClass[] = "app/alamos/agent/platform/wake/WakeEngine";

Cascade* cascadeOf(jlong handle) {
    return reinterpret_cast<Cascade*>(handle);
}

void throwIllegalArgument(JNIEnv* env, const char* message) {
    jclass type = env->FindClass("java/lang/IllegalArgumentException");
    if (type == nullptr) return;
    env->ThrowNew(type, message);
    env->DeleteLocalRef(type);
}

jlong nativeCreate(
        JNIEnv* env, jclass, jobject model, jint featureStepMs, jfloat probabilityCutoff,
        jint slidingWindowSize, jint cooldownMs, jint preRollMs, jobject verifierModel,
        jfloat verifierThreshold) {
    const auto* bytes = static_cast<const uint8_t*>(env->GetDirectBufferAddress(model));
    const jlong size = env->GetDirectBufferCapacity(model);
    if (bytes == nullptr || size <= 0 || cooldownMs < 0 || preRollMs < 0) return 0;

    std::unique_ptr<alamos_wake::Detector> detector = alamos_wake::createMicroWakeWordDetector(
            bytes, static_cast<size_t>(size),
            {featureStepMs, probabilityCutoff, slidingWindowSize});
    if (detector == nullptr) return 0;

    std::unique_ptr<alamos_wake::Verifier> verifier;
    if (verifierModel != nullptr) {
        const auto* verifierBytes =
                static_cast<const uint8_t*>(env->GetDirectBufferAddress(verifierModel));
        const jlong verifierSize = env->GetDirectBufferCapacity(verifierModel);
        if (verifierBytes == nullptr || verifierSize <= 0 || !std::isfinite(verifierThreshold)) {
            return 0;
        }
        verifier = alamos_wake::createOnnxVerifier(verifierBytes, static_cast<size_t>(verifierSize),
                                                 kRuntimeLibrary);
        if (verifier == nullptr) return 0;
    }

    const alamos_wake::CascadeConfig config = {.stage2Threshold = verifierThreshold,
                                             .cooldownMs = cooldownMs,
                                             .preRollMs = preRollMs};
    return reinterpret_cast<jlong>(new Cascade(std::move(detector), std::move(verifier), config));
}

void nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete cascadeOf(handle);
}

jlong nativeFeed(JNIEnv* env, jclass, jlong handle, jobject pcm, jint sampleCount) {
    const auto* samples = static_cast<const int16_t*>(env->GetDirectBufferAddress(pcm));
    const jlong capacity = samples == nullptr ? 0 : env->GetDirectBufferCapacity(pcm);
    if (handle == 0 || sampleCount < 0 ||
        static_cast<jlong>(sampleCount) * static_cast<jlong>(sizeof(int16_t)) > capacity) {
        throwIllegalArgument(
                env, "feed needs a live engine and a direct buffer holding sampleCount samples");
        return -1;
    }
    const auto before = std::chrono::steady_clock::now();
    const alamos_wake::Activation activation =
            cascadeOf(handle)->feed(samples, static_cast<size_t>(sampleCount));
    if (activation.triggered && cascadeOf(handle)->hasVerifier()) {
        const std::chrono::duration<double, std::milli> elapsed =
                std::chrono::steady_clock::now() - before;
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "verifier %s score=%.3f feedMs=%.1f",
                            activation.fired ? "accepted" : "rejected", activation.stage2Score,
                            elapsed.count());
    }
    return activation.fired ? activation.sampleIndex : -1;
}

jint nativeCopyPreRoll(JNIEnv* env, jclass, jlong handle, jobject out) {
    auto* samples = static_cast<int16_t*>(env->GetDirectBufferAddress(out));
    if (handle == 0 || samples == nullptr) {
        throwIllegalArgument(env, "copyPreRoll needs a live engine and a direct buffer");
        return 0;
    }
    const auto capacity = static_cast<size_t>(env->GetDirectBufferCapacity(out)) / sizeof(int16_t);
    return static_cast<jint>(cascadeOf(handle)->copyPreRoll(samples, capacity));
}

const JNINativeMethod kMethods[] = {
        {"nativeCreate", "(Ljava/nio/ByteBuffer;IFIIILjava/nio/ByteBuffer;F)J",
         reinterpret_cast<void*>(nativeCreate)},
        {"nativeDestroy", "(J)V", reinterpret_cast<void*>(nativeDestroy)},
        {"nativeFeed", "(JLjava/nio/ByteBuffer;I)J", reinterpret_cast<void*>(nativeFeed)},
        {"nativeCopyPreRoll", "(JLjava/nio/ByteBuffer;)I",
         reinterpret_cast<void*>(nativeCopyPreRoll)},
};

}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass engine = env->FindClass(kEngineClass);
    if (engine == nullptr) return JNI_ERR;
    const jint registered = env->RegisterNatives(engine, kMethods, std::size(kMethods));
    env->DeleteLocalRef(engine);
    return registered == JNI_OK ? JNI_VERSION_1_6 : JNI_ERR;
}
