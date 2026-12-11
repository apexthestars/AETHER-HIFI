// Build-chain smoke test. Nothing here touches USB or audio yet: it only proves that
// Gradle, CMake, the NDK, JNI and System.loadLibrary all work on the build machine.
#include <jni.h>

#include <cstdint>
#include <string>

#ifdef __ANDROID__
#include <android/log.h>
#define AETHER_LOG(...) __android_log_print(ANDROID_LOG_INFO, "AetherNative", __VA_ARGS__)
#else
#define AETHER_LOG(...) ((void)0)
#endif

namespace {

const char* abiName() {
#if defined(__aarch64__)
    return "arm64-v8a";
#elif defined(__arm__)
    return "armeabi-v7a";
#elif defined(__x86_64__)
    return "x86_64";
#elif defined(__i386__)
    return "x86";
#else
    return "unknown";
#endif
}

#ifdef __ANDROID__
constexpr int kTargetApi = __ANDROID_API__;
#else
constexpr int kTargetApi = 0;
#endif

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_aether_hifi_audio_usbdirect_NativeProbe_nativeInfo(JNIEnv* env, jobject /* this */) {
    std::string info = std::string("abi=") + abiName() + ", c++=" + std::to_string(__cplusplus) +
                       ", api=" + std::to_string(kTargetApi) + ", pointer=" +
                       std::to_string(sizeof(void*) * 8) + "-bit";
#if defined(__clang__)
    info += std::string(", clang=") + __clang_version__;
#elif defined(__GNUC__)
    info += std::string(", gcc=") + __VERSION__;
#endif
    AETHER_LOG("nativeInfo: %s", info.c_str());
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jint JNICALL
Java_com_aether_hifi_audio_usbdirect_NativeProbe_addInts(JNIEnv* /* env */, jobject /* this */, jint a, jint b) {
    // Unsigned arithmetic so a huge input wraps instead of being undefined behaviour.
    return static_cast<jint>(static_cast<uint32_t>(a) + static_cast<uint32_t>(b));
}

}  // extern "C"

// ---- Direct USB streaming (Phase 3b-2 / 3b-3) ----------------------------------------------------
#include <memory>
#include <mutex>
#include <vector>

#include "flac_source.h"
#include "tone_source.h"
#include "usb_stream.h"

namespace {
std::mutex gErrorMutex;
std::string gLastError;
void setLastError(const std::string& e) {
    std::lock_guard<std::mutex> lock(gErrorMutex);
    gLastError = e;
}

aether::StreamParams makeParams(jint fd, jint endpoint, jint maxPacket, jint bInterval, jint uacVersion, jint rate, jint channels,
                                jint subslot, jint feedbackEndpoint, jint feedbackMaxPacket, jint feedbackExponent) {
    aether::StreamParams p;
    p.fd = fd; p.endpoint = endpoint; p.maxPacket = maxPacket; p.bInterval = bInterval; p.uacVersion = uacVersion;
    p.rate = rate; p.channels = channels; p.subslot = subslot;
    p.feedbackEndpoint = feedbackEndpoint; p.feedbackMaxPacket = feedbackMaxPacket; p.feedbackExponent = feedbackExponent;
    return p;
}
}  // namespace

extern "C" {

// Test tone. Returns a stream handle, or 0 on failure (see nativeLastError).
JNIEXPORT jlong JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeStartTone(JNIEnv*, jobject, jint fd, jint endpoint, jint maxPacket,
                                                                  jint bInterval, jint uacVersion, jint rate, jint channels,
                                                                  jint subslot, jint bits, jdouble levelDb, jint feedbackEndpoint,
                                                                  jint feedbackMaxPacket, jint feedbackExponent) {
    const aether::StreamParams p = makeParams(fd, endpoint, maxPacket, bInterval, uacVersion, rate, channels, subslot,
                                              feedbackEndpoint, feedbackMaxPacket, feedbackExponent);
    if (bits < 8 || bits > subslot * 8) { setLastError("Invalid sample format."); return 0; }
    std::string error;
    aether::UsbStream* stream = aether::UsbStream::start(
        p, std::unique_ptr<aether::FrameSource>(new aether::ToneSource(rate, channels, subslot, bits, levelDb)), error);
    if (stream == nullptr) { setLastError(error); return 0; }
    return reinterpret_cast<jlong>(stream);
}

// Opens a FLAC file. Takes ownership of fd (closes it on failure). Returns a handle or 0.
JNIEXPORT jlong JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeFlacOpen(JNIEnv*, jobject, jint fd) {
    std::string error;
    aether::FlacSource* source = aether::FlacSource::open(fd, error);
    if (source == nullptr) { setLastError(error); return 0; }
    return reinterpret_cast<jlong>(source);
}

JNIEXPORT jstring JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeFlacInfo(JNIEnv* env, jobject, jlong handle) {
    if (handle == 0) return env->NewStringUTF("");
    const aether::FlacInfo& i = reinterpret_cast<aether::FlacSource*>(handle)->info();
    char buf[160];
    std::snprintf(buf, sizeof buf, "rate=%d channels=%d bits=%d total_frames=%llu md5_stored=%d", i.rate, i.channels, i.bits,
                  static_cast<unsigned long long>(i.totalFrames), i.md5Stored ? 1 : 0);
    return env->NewStringUTF(buf);
}

// Only for a handle that was NOT given to nativeStartFlac.
JNIEXPORT void JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeFlacClose(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<aether::FlacSource*>(handle);
}

// Always consumes the FLAC handle: on success the stream owns the source, on any failure it is destroyed here.
// The Kotlin caller must never use or close the handle after calling this.
JNIEXPORT jlong JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeStartFlac(JNIEnv* env, jobject, jint fd, jint endpoint, jint maxPacket,
                                                                  jint bInterval, jint uacVersion, jint rate, jint channels,
                                                                  jint subslot, jint feedbackEndpoint, jint feedbackMaxPacket,
                                                                  jint feedbackExponent, jlong flacHandle, jlongArray reference,
                                                                  jboolean referenceMd5Matched) {
    auto* source = reinterpret_cast<aether::FlacSource*>(flacHandle);
    if (source == nullptr) { setLastError("No FLAC file is open."); return 0; }
    if (source->info().rate != rate || source->info().channels != channels) {
        setLastError("The DAC format does not match the file (rate or channels).");
        delete source;
        return 0;
    }
    if (reference != nullptr) {
        const jsize n = env->GetArrayLength(reference);
        std::vector<uint64_t> chunks(static_cast<size_t>(n));
        if (n > 0) {
            std::vector<jlong> tmp(static_cast<size_t>(n));
            env->GetLongArrayRegion(reference, 0, n, tmp.data());
            for (jsize i = 0; i < n; ++i) chunks[static_cast<size_t>(i)] = static_cast<uint64_t>(tmp[static_cast<size_t>(i)]);
        }
        source->setReference(chunks, referenceMd5Matched == JNI_TRUE);
    }
    std::string error;
    if (!source->begin(subslot, error)) { setLastError(error); delete source; return 0; }
    const aether::StreamParams p = makeParams(fd, endpoint, maxPacket, bInterval, uacVersion, rate, channels, subslot,
                                              feedbackEndpoint, feedbackMaxPacket, feedbackExponent);
    aether::UsbStream* stream = aether::UsbStream::start(p, std::unique_ptr<aether::FrameSource>(source), error);
    if (stream == nullptr) {
        // UsbStream::start already destroyed the source.
        setLastError(error);
        return 0;
    }
    return reinterpret_cast<jlong>(stream);
}

// Decodes a whole file without sound and checks its MD5. Takes ownership of fd. Returns null on failure (see
// nativeLastError), else [md5Code, decodedFrames, totalFrames, elapsedMs, rate, channels, bits, blockFrames, hashes...]
// where md5Code is 1 match, 2 mismatch, 3 no MD5 stored, 4 decoded fewer frames than the header says.
JNIEXPORT jlongArray JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeVerifyFlac(JNIEnv* env, jobject, jint fd) {
    aether::FlacVerification v;
    std::string error;
    if (!aether::FlacSource::verify(fd, v, error)) { setLastError(error); return nullptr; }
    constexpr jsize kHeader = 8;
    std::vector<jlong> out(kHeader + v.chunks.size());
    out[0] = static_cast<jlong>(v.md5);
    out[1] = static_cast<jlong>(v.decodedFrames);
    out[2] = static_cast<jlong>(v.totalFrames);
    out[3] = v.elapsedMs;
    out[4] = v.info.rate;
    out[5] = v.info.channels;
    out[6] = v.info.bits;
    out[7] = aether::ChunkHasher::kFramesPerChunk;
    for (size_t i = 0; i < v.chunks.size(); ++i) out[kHeader + i] = static_cast<jlong>(v.chunks[i]);
    jlongArray result = env->NewLongArray(static_cast<jsize>(out.size()));
    if (result == nullptr) { setLastError("Out of memory."); return nullptr; }
    env->SetLongArrayRegion(result, 0, static_cast<jsize>(out.size()), out.data());
    return result;
}

// Resets the USB device (like unplugging it). Returns 0 or an errno.
JNIEXPORT jint JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeResetDevice(JNIEnv*, jobject, jint fd) {
    return aether::UsbStream::resetDevice(fd);
}

// Pause keeps the stream running with silence; resume continues exactly where it stopped.
JNIEXPORT void JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativePause(JNIEnv*, jobject, jlong handle, jboolean paused) {
    if (handle != 0) reinterpret_cast<aether::UsbStream*>(handle)->setPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeSeek(JNIEnv*, jobject, jlong handle, jlong frame) {
    if (handle != 0 && frame >= 0) reinterpret_cast<aether::UsbStream*>(handle)->seekTo(static_cast<uint64_t>(frame));
}

// Queues a FLAC source to follow the current one. Always consumes flacHandle (destroyed on failure).
// Returns 1 on success, 0 on failure (see nativeLastError).
JNIEXPORT jint JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeQueueNext(JNIEnv* env, jobject, jlong handle, jlong flacHandle,
                                                                  jlongArray reference, jboolean referenceMd5Matched,
                                                                  jboolean startRamp) {
    auto* source = reinterpret_cast<aether::FlacSource*>(flacHandle);
    if (source == nullptr) { setLastError("No FLAC file is open."); return 0; }
    if (handle == 0) { setLastError("No stream is running."); delete source; return 0; }
    auto* stream = reinterpret_cast<aether::UsbStream*>(handle);
    const aether::StreamParams& p = stream->params();
    if (source->info().rate != p.rate || source->info().channels != p.channels) {
        setLastError("The next file has another rate or channel count than the running stream.");
        delete source;
        return 0;
    }
    if (reference != nullptr) {
        const jsize n = env->GetArrayLength(reference);
        std::vector<uint64_t> chunks(static_cast<size_t>(n));
        if (n > 0) {
            std::vector<jlong> tmp(static_cast<size_t>(n));
            env->GetLongArrayRegion(reference, 0, n, tmp.data());
            for (jsize i = 0; i < n; ++i) chunks[static_cast<size_t>(i)] = static_cast<uint64_t>(tmp[static_cast<size_t>(i)]);
        }
        source->setReference(chunks, referenceMd5Matched == JNI_TRUE);
    }
    source->setStartRamp(startRamp == JNI_TRUE);
    std::string error;
    if (!source->begin(p.subslot, error)) { setLastError(error); delete source; return 0; }
    stream->queueNext(std::unique_ptr<aether::FrameSource>(source));
    return 1;
}

JNIEXPORT void JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeClearNext(JNIEnv*, jobject, jlong handle) {
    if (handle != 0) reinterpret_cast<aether::UsbStream*>(handle)->clearNext();
}

// The final statistics of the oldest finished track, or "" when none has finished since the last call.
JNIEXPORT jstring JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativePopFinished(JNIEnv* env, jobject, jlong handle) {
    const std::string s = handle != 0 ? reinterpret_cast<aether::UsbStream*>(handle)->popFinished() : std::string();
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT void JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeFadeOut(JNIEnv*, jobject, jlong handle) {
    if (handle != 0) reinterpret_cast<aether::UsbStream*>(handle)->fadeOut();
}

JNIEXPORT jstring JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeStats(JNIEnv* env, jobject, jlong handle) {
    const std::string s = handle != 0 ? reinterpret_cast<aether::UsbStream*>(handle)->stats() : std::string("no_stream=1");
    return env->NewStringUTF(s.c_str());
}

// Stops, frees and returns the final statistics. The handle is invalid afterwards.
JNIEXPORT jstring JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeStop(JNIEnv* env, jobject, jlong handle) {
    if (handle == 0) return env->NewStringUTF("no_stream=1");
    auto* stream = reinterpret_cast<aether::UsbStream*>(handle);
    const std::string s = stream->stop();
    delete stream;
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_aether_hifi_audio_usbdirect_DirectStream_nativeLastError(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(gErrorMutex);
    return env->NewStringUTF(gLastError.c_str());
}

}  // extern "C"
