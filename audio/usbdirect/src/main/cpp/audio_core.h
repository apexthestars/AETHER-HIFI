// Pure audio and timing helpers. No Android, no USB, no threads: everything here is testable on a PC
// (see tools/run-native-tests.sh).
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <atomic>
#include <cstddef>
#include <cstring>
#include <string>
#include <vector>

namespace aether {

// Packets per second the endpoint accepts: one packet every 2^(bInterval-1) frames (full speed, 1 ms)
// or microframes (high speed and above, 125 us).
inline int packetsPerSecond(bool highSpeed, int bInterval) {
    const int base = highSpeed ? 8000 : 1000;
    const int exponent = std::clamp(bInterval - 1, 0, 15);
    return std::max(1, base >> exponent);
}

// Whole samples per packet for a rate that does not divide evenly (44100 Hz at 1000 packets/s is
// 44 or 45). Integer accumulator, so there is no drift: over `pps` packets the total is exactly `rate`.
class PacketClock {
public:
    PacketClock(int rate, int pps) : rate_(rate), pps_(pps) {}
    int next() {
        acc_ += rate_;
        const int n = static_cast<int>(acc_ / pps_);
        acc_ -= static_cast<int64_t>(n) * pps_;
        return n;
    }

private:
    int rate_;
    int pps_;
    int64_t acc_ = 0;
};

// x in [-1, 1] -> signed value left-aligned in 32 bits with only `bits` significant bits.
inline int32_t quantizeLeftAligned(double x, int bits) {
    const double clamped = std::clamp(x, -1.0, 1.0);
    const double scale = std::ldexp(1.0, bits - 1) - 1.0;
    const int64_t q = static_cast<int64_t>(std::llround(clamped * scale));
    return static_cast<int32_t>(q * (int64_t{1} << (32 - bits)));
}

// Writes the top `subslot` bytes of a left-aligned sample, little endian (USB Audio Class layout).
inline void packSample(int32_t value, int subslot, uint8_t* out) {
    const uint32_t u = static_cast<uint32_t>(value);
    for (int k = 0; k < subslot; ++k) {
        out[k] = static_cast<uint8_t>((u >> (8 * (4 - subslot + k))) & 0xFF);
    }
}

// Sine with a short fade in and out so starting and stopping never clicks.
class ToneGenerator {
public:
    ToneGenerator(int rate, int channels, int subslot, int bits, double levelDb, double freqHz)
        : channels_(channels), subslot_(subslot), bits_(bits),
          amplitude_(std::pow(10.0, std::min(levelDb, 0.0) / 20.0)),
          phaseStep_(2.0 * M_PI * freqHz / rate),
          fadeInStep_(1.0f / static_cast<float>(rate * 0.15)),
          fadeOutStep_(1.0f / static_cast<float>(rate * 0.12)) {}

    void fadeOut() { target_ = 0.0f; }
    bool silent() const { return target_ == 0.0f && gain_ == 0.0f; }

    // Writes `frames` frames of `channels * subslot` bytes each.
    void render(uint8_t* out, int frames) {
        for (int f = 0; f < frames; ++f) {
            if (gain_ < target_) gain_ = std::min(target_, gain_ + fadeInStep_);
            else if (gain_ > target_) gain_ = std::max(target_, gain_ - fadeOutStep_);
            const double x = std::sin(phase_) * amplitude_ * gain_;
            phase_ += phaseStep_;
            if (phase_ > 2.0 * M_PI) phase_ -= 2.0 * M_PI;
            const int32_t v = quantizeLeftAligned(x, bits_);
            for (int c = 0; c < channels_; ++c) {
                packSample(v, subslot_, out);
                out += subslot_;
            }
        }
    }

private:
    int channels_, subslot_, bits_;
    double amplitude_, phaseStep_, phase_ = 0.0;
    float gain_ = 0.0f, target_ = 1.0f, fadeInStep_, fadeOutStep_;
};

// ---- Feedback for asynchronous DACs ------------------------------------------------------------------
// An asynchronous DAC runs on its own clock and tells the host how many samples it really consumes per
// (micro)frame, as a Q16.16 number. Full speed devices send 3 bytes in 10.14 format, high speed devices
// 4 bytes in 16.16. Both become "samples per bus unit" in Q16.16 here.
inline bool feedbackToQ16(const uint8_t* data, int length, uint32_t& q16) {
    if (length == 3) {
        q16 = (static_cast<uint32_t>(data[0]) | (static_cast<uint32_t>(data[1]) << 8) |
               (static_cast<uint32_t>(data[2]) << 16)) << 2;  // 10.14 -> 16.16
        return true;
    }
    if (length == 4) {
        q16 = static_cast<uint32_t>(data[0]) | (static_cast<uint32_t>(data[1]) << 8) |
              (static_cast<uint32_t>(data[2]) << 16) | (static_cast<uint32_t>(data[3]) << 24);
        return true;
    }
    return false;
}

// Smooths the device's reports. Anything further than 25 % from the nominal rate is ignored as garbage.
class FeedbackTracker {
public:
    FeedbackTracker(int rate, int unitsPerSecond)
        : nominal_((static_cast<int64_t>(rate) << 16) / unitsPerSecond), unitsPerSecond_(unitsPerSecond) {
        estimate_ = nominal_ << kExtraBits;
    }

    bool update(uint32_t q16) {
        const int64_t v = q16;
        if (v < nominal_ - nominal_ / 4 || v > nominal_ + nominal_ / 4) { ++rejected_; return false; }
        // Slow average with 8 extra fractional bits, so integer division cannot stall short of the target.
        estimate_ += ((v << kExtraBits) - estimate_) / 8;
        ++accepted_;
        return true;
    }
    // Samples per packet in Q16.16, where one packet covers `unitsPerPacket` bus units.
    int64_t perPacketQ16(int unitsPerPacket) const { return (estimate_ * unitsPerPacket) >> kExtraBits; }
    double estimatedRateHz() const { return static_cast<double>(estimate_) / (1 << kExtraBits) * unitsPerSecond_ / 65536.0; }
    uint64_t accepted() const { return accepted_.load(std::memory_order_relaxed); }
    uint64_t rejected() const { return rejected_.load(std::memory_order_relaxed); }

private:
    static constexpr int kExtraBits = 8;
    int64_t nominal_;
    int64_t estimate_;  // Q16.16 with kExtraBits more fractional bits
    int unitsPerSecond_;
    std::atomic<uint64_t> accepted_{0}, rejected_{0};  // read from another thread for statistics
};

// Whole samples per packet from a Q16.16 rate. The fraction carries over, so nothing is lost.
class FractionalPacketClock {
public:
    int next(int64_t perPacketQ16) {
        acc_ += perPacketQ16;
        const int n = static_cast<int>(acc_ >> 16);
        acc_ &= 0xFFFF;
        return n;
    }

private:
    int64_t acc_ = 0;
};

// ---- Integrity hashing --------------------------------------------------------------------------------
inline uint64_t fnv1a64(uint64_t h, const uint8_t* data, size_t n) {
    for (size_t i = 0; i < n; ++i) { h ^= data[i]; h *= 1099511628211ULL; }
    return h;
}
constexpr uint64_t kFnvOffset = 14695981039346656037ULL;

// Hashes audio payload bytes in chunks of a fixed number of frames and keeps one hash per chunk. The decoder
// and the USB sender each build their own list, then the two lists are compared.
class ChunkHasher {
public:
    static constexpr int kFramesPerChunk = 4096;
    explicit ChunkHasher(int frameBytes) : frameBytes_(frameBytes) {}

    void add(const uint8_t* bytes, int frames) {
        while (frames > 0) {
            const int take = std::min(frames, kFramesPerChunk - framesInChunk_);
            hash_ = fnv1a64(hash_, bytes, static_cast<size_t>(take) * frameBytes_);
            bytes += static_cast<size_t>(take) * frameBytes_;
            frames -= take;
            framesInChunk_ += take;
            if (framesInChunk_ == kFramesPerChunk) {
                chunks_.push_back(hash_);
                hash_ = kFnvOffset;
                framesInChunk_ = 0;
            }
        }
    }
    const std::vector<uint64_t>& chunks() const { return chunks_; }

private:
    int frameBytes_;
    uint64_t hash_ = kFnvOffset;
    int framesInChunk_ = 0;
    std::vector<uint64_t> chunks_;
};

// ---- Single producer / single consumer ring of 32-bit samples ------------------------------------------
class SampleRing {
public:
    explicit SampleRing(size_t capacitySamples) : data_(capacitySamples), capacity_(capacitySamples) {}

    size_t readable() const { return write_.load(std::memory_order_acquire) - read_.load(std::memory_order_relaxed); }
    size_t writable() const { return capacity_ - (write_.load(std::memory_order_relaxed) - read_.load(std::memory_order_acquire)); }

    // Producer: all or nothing.
    bool push(const int32_t* src, size_t n) {
        if (writable() < n) return false;
        const size_t w = write_.load(std::memory_order_relaxed);
        for (size_t i = 0; i < n; ++i) data_[(w + i) % capacity_] = src[i];
        write_.store(w + n, std::memory_order_release);
        return true;
    }
    // Consumer: copies up to n samples, returns how many.
    size_t pop(int32_t* dst, size_t n) {
        const size_t r = read_.load(std::memory_order_relaxed);
        const size_t take = std::min(n, readable());
        for (size_t i = 0; i < take; ++i) dst[i] = data_[(r + i) % capacity_];
        read_.store(r + take, std::memory_order_release);
        return take;
    }
    size_t capacity() const { return capacity_; }

    // Throws everything away. Only safe while the consumer is not reading (it is parked) and the caller is the producer.
    void reset() { read_.store(write_.load(std::memory_order_relaxed), std::memory_order_release); }

private:
    std::vector<int32_t> data_;
    size_t capacity_;
    std::atomic<size_t> write_{0}, read_{0};
};

// ---- Why did the stream stop? --------------------------------------------------------------------------
// The kernel's ENODEV means the device is really gone. ESHUTDOWN only means "this endpoint was shut down", which
// also happens when something resets or reconfigures a device that is still attached, so it is told apart by asking
// the kernel whether the device is still attached (`attached`: 1 yes, 0 no, -1 could not ask).
enum class DisconnectKind { None, KernelRemoved, ShutdownStillAttached, ShutdownUnknown, DescriptorClosed, Other };

inline const char* disconnectKindName(DisconnectKind k) {
    switch (k) {
        case DisconnectKind::None: return "none";
        case DisconnectKind::KernelRemoved: return "kernel_removed";
        case DisconnectKind::ShutdownStillAttached: return "shutdown_attached";
        case DisconnectKind::ShutdownUnknown: return "shutdown_unknown";
        case DisconnectKind::DescriptorClosed: return "descriptor_closed";
        default: return "other";
    }
}

// `source` is where it was seen: "reap", "submit", "poll_hup", "poll_nval" or "urb_status". `code` is a positive errno.
inline DisconnectKind classifyDisconnect(const char* source, int code, int attached) {
    constexpr int kEnodev = 19, kEbadf = 9, kEshutdown = 108;
    if (std::strcmp(source, "poll_nval") == 0 || code == kEbadf) return DisconnectKind::DescriptorClosed;
    if (attached == 0 || code == kEnodev) return DisconnectKind::KernelRemoved;
    if (code == kEshutdown) return attached == 1 ? DisconnectKind::ShutdownStillAttached : DisconnectKind::ShutdownUnknown;
    if (std::strcmp(source, "poll_hup") == 0) return attached == 1 ? DisconnectKind::Other : DisconnectKind::KernelRemoved;
    return DisconnectKind::Other;
}

// Counts how often each status code was seen, for at most a few distinct codes (more are lumped into "other").
class StatusHistogram {
public:
    void add(int code) {
        for (int i = 0; i < used_; ++i) if (codes_[i] == code) { ++counts_[i]; return; }
        if (used_ < kMax) { codes_[used_] = code; counts_[used_] = 1; ++used_; }
        else ++other_;
    }
    // "-71x12,-75x3" (never contains spaces), or "none".
    std::string str() const {
        if (used_ == 0 && other_ == 0) return "none";
        std::string out;
        for (int i = 0; i < used_; ++i) {
            if (!out.empty()) out += ",";
            out += std::to_string(codes_[i]) + "x" + std::to_string(counts_[i]);
        }
        if (other_ > 0) out += (out.empty() ? "" : ",") + std::string("otherx") + std::to_string(other_);
        return out;
    }

private:
    static constexpr int kMax = 6;
    int codes_[kMax] = {};
    uint64_t counts_[kMax] = {};
    int used_ = 0;
    uint64_t other_ = 0;
};

}  // namespace aether
