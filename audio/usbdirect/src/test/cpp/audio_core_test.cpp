#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>

#include "../../main/cpp/audio_core.h"
#include "../../main/cpp/md5.h"

#include <string>

static int failures = 0;
#define CHECK(cond)                                                         \
    do {                                                                    \
        if (!(cond)) { std::printf("FAIL line %d: %s\n", __LINE__, #cond); ++failures; } \
    } while (0)

int main() {
    using namespace aether;

    // Timing: full speed is 1000 packets/s, high speed 8000, bInterval halves it each step.
    CHECK(packetsPerSecond(false, 1) == 1000);
    CHECK(packetsPerSecond(true, 1) == 8000);
    CHECK(packetsPerSecond(true, 4) == 1000);
    CHECK(packetsPerSecond(false, 99) >= 1);

    // 44.1 kHz at 1000 pps: 44 or 45 per packet, exactly 44100 per second, never drifting.
    {
        PacketClock c(44100, 1000);
        long total = 0; int lo = 99, hi = 0;
        for (int i = 0; i < 1000; ++i) { int n = c.next(); total += n; lo = std::min(lo, n); hi = std::max(hi, n); }
        CHECK(total == 44100); CHECK(lo == 44); CHECK(hi == 45);
        long more = 0;
        for (int i = 0; i < 9000; ++i) more += c.next();
        CHECK(more == 396900);  // 9 s of audio, still exact
    }
    // 48 kHz at 8000 pps is a constant 6.
    {
        PacketClock c(48000, 8000);
        for (int i = 0; i < 100; ++i) CHECK(c.next() == 6);
    }
    // 192 kHz at 1000 pps is a constant 192.
    {
        PacketClock c(192000, 1000);
        for (int i = 0; i < 10; ++i) CHECK(c.next() == 192);
    }

    // Packing: full scale 16-bit is 0x7FFF little endian, negative full scale 0x8001.
    {
        uint8_t b[4] = {};
        packSample(quantizeLeftAligned(1.0, 16), 2, b);
        CHECK(b[0] == 0xFF && b[1] == 0x7F);
        packSample(quantizeLeftAligned(-1.0, 16), 2, b);
        CHECK(b[0] == 0x01 && b[1] == 0x80);
        packSample(quantizeLeftAligned(0.0, 16), 2, b);
        CHECK(b[0] == 0 && b[1] == 0);
        // 24-bit in 3-byte slots.
        packSample(quantizeLeftAligned(1.0, 24), 3, b);
        CHECK(b[0] == 0xFF && b[1] == 0xFF && b[2] == 0x7F);
        // 24-bit in 4-byte slots is left aligned: the lowest byte stays zero.
        packSample(quantizeLeftAligned(1.0, 24), 4, b);
        CHECK(b[0] == 0x00 && b[1] == 0xFF && b[2] == 0xFF && b[3] == 0x7F);
        // 32-bit.
        packSample(quantizeLeftAligned(1.0, 32), 4, b);
        CHECK(b[3] == 0x7F && b[2] == 0xFF);
        // Out of range input is clamped, not wrapped.
        packSample(quantizeLeftAligned(5.0, 16), 2, b);
        CHECK(b[0] == 0xFF && b[1] == 0x7F);
    }

    // Tone: starts from silence, reaches the requested level, fades back to exact silence.
    {
        const int rate = 48000;
        ToneGenerator g(rate, 2, 2, 16, -20.0, 440.0);
        std::vector<uint8_t> buf(rate * 4);  // 1 s, stereo, 2 bytes
        g.render(buf.data(), rate);
        auto at = [&](int frame, int ch) {
            return static_cast<int16_t>(buf[frame * 4 + ch * 2] | (buf[frame * 4 + ch * 2 + 1] << 8));
        };
        CHECK(at(0, 0) == 0);                              // no click at the start
        int peak = 0;
        for (int f = rate / 2; f < rate; ++f) peak = std::max(peak, std::abs(static_cast<int>(at(f, 0))));
        const double expected = 32767 * 0.1;               // -20 dBFS
        CHECK(peak > expected * 0.98 && peak <= expected * 1.01);
        for (int f = 0; f < rate; ++f) CHECK(at(f, 0) == at(f, 1));  // both channels identical
        CHECK(!g.silent());
        g.fadeOut();
        g.render(buf.data(), rate / 4);                    // 250 ms is longer than the 120 ms fade
        CHECK(g.silent());
        g.render(buf.data(), 64);
        for (int i = 0; i < 64 * 4; ++i) CHECK(buf[i] == 0);
    }
    // A level above 0 dB is never louder than full scale.
    {
        ToneGenerator g(48000, 1, 2, 16, +12.0, 1000.0);
        std::vector<uint8_t> buf(48000 * 2);
        g.render(buf.data(), 48000);
        int peak = 0;
        for (int f = 0; f < 48000; ++f) peak = std::max(peak, std::abs(static_cast<int>(static_cast<int16_t>(buf[f * 2] | (buf[f * 2 + 1] << 8)))));
        CHECK(peak <= 32767);
    }


    // ---- Feedback for asynchronous DACs ----
    {
        uint32_t q = 0;
        // Full speed 10.14: 48.000 samples per frame is 48 * 2^14 = 786432 = 0x0C0000.
        const uint8_t fs[3] = {0x00, 0x00, 0x0C};
        CHECK(feedbackToQ16(fs, 3, q)); CHECK(q == (48u << 16));
        // High speed 16.16: 6.0 samples per microframe is 0x00060000.
        const uint8_t hs[4] = {0x00, 0x00, 0x06, 0x00};
        CHECK(feedbackToQ16(hs, 4, q)); CHECK(q == (6u << 16));
        const uint8_t bad[2] = {1, 2};
        CHECK(!feedbackToQ16(bad, 2, q));
    }
    {
        FeedbackTracker t(48000, 1000);
        CHECK(!t.update(0));                        // garbage is ignored
        CHECK(!t.update(100u << 16));
        CHECK(t.rejected() == 2 && t.accepted() == 0);
        CHECK(std::abs(t.estimatedRateHz() - 48000.0) < 0.01);
    }
    // A DAC whose clock runs 300 ppm fast. Without feedback the host drifts away from it; with feedback it follows.
    for (int speed = 0; speed < 2; ++speed) {
        const bool high = speed == 1;
        const int units = high ? 8000 : 1000;
        const double deviceRate = 48000.0 * (1.0 + 300e-6);
        const double seconds = 300.0;
        // What the DAC would report: samples per unit, quantised to its feedback format (10.14 or 16.16).
        const double perUnit = deviceRate / units;
        uint8_t fb[4];
        int fbLen;
        if (high) { const uint32_t v = static_cast<uint32_t>(std::llround(perUnit * 65536.0)); fb[0]=v&255; fb[1]=(v>>8)&255; fb[2]=(v>>16)&255; fb[3]=(v>>24)&255; fbLen = 4; }
        else { const uint32_t v = static_cast<uint32_t>(std::llround(perUnit * 16384.0)); fb[0]=v&255; fb[1]=(v>>8)&255; fb[2]=(v>>16)&255; fbLen = 3; }
        FeedbackTracker tracker(48000, units);
        FractionalPacketClock clock;
        PacketClock exact(48000, units);
        long long sentFollowing = 0, sentNominal = 0;
        const long long packets = static_cast<long long>(seconds * units);
        for (long long i = 0; i < packets; ++i) {
            if (i % 8 == 0) { uint32_t q; if (feedbackToQ16(fb, fbLen, q)) tracker.update(q); }
            sentFollowing += clock.next(tracker.perPacketQ16(1));
            sentNominal += exact.next();
        }
        const double consumed = deviceRate * seconds;
        CHECK(std::abs(sentFollowing - consumed) < 60.0);   // follows the DAC within a few dozen samples in 5 minutes
        CHECK(std::abs(sentNominal - consumed) > 3000.0);   // the nominal clock would have drifted by thousands
        CHECK(std::abs(tracker.estimatedRateHz() - deviceRate) < 0.05);
    }

    // ---- Hashing, MD5, ring ----
    {
        uint8_t d[16];
        Md5 m; m.finish(d);
        const uint8_t empty[16] = {0xd4,0x1d,0x8c,0xd9,0x8f,0x00,0xb2,0x04,0xe9,0x80,0x09,0x98,0xec,0xf8,0x42,0x7e};
        CHECK(std::memcmp(d, empty, 16) == 0);
        Md5 a; const std::string abc = "abc"; a.update(reinterpret_cast<const uint8_t*>(abc.data()), 3); a.finish(d);
        const uint8_t abcSum[16] = {0x90,0x01,0x50,0x98,0x3c,0xd2,0x4f,0xb0,0xd6,0x96,0x3f,0x7d,0x28,0xe1,0x7f,0x72};
        CHECK(std::memcmp(d, abcSum, 16) == 0);
        // A message longer than one block, fed in odd pieces, equals the same message fed at once.
        std::string big(1000, 'x');
        Md5 whole; whole.update(reinterpret_cast<const uint8_t*>(big.data()), big.size()); uint8_t w[16]; whole.finish(w);
        Md5 parts; for (size_t i = 0; i < big.size(); i += 37) parts.update(reinterpret_cast<const uint8_t*>(big.data()) + i, std::min<size_t>(37, big.size() - i));
        uint8_t q[16]; parts.finish(q);
        CHECK(std::memcmp(w, q, 16) == 0);
        const uint8_t a1 = 'a';
        CHECK(fnv1a64(kFnvOffset, &a1, 1) == 0xaf63dc4c8601ec8cULL);
    }
    {
        // Same bytes in different call sizes give the same chunk hashes; one flipped byte changes exactly its chunk.
        std::vector<uint8_t> bytes(ChunkHasher::kFramesPerChunk * 3 * 4 + 400);
        for (size_t i = 0; i < bytes.size(); ++i) bytes[i] = static_cast<uint8_t>(i * 31 + 7);
        const int frames = static_cast<int>(bytes.size() / 4);
        ChunkHasher a(4), b(4), c(4);
        a.add(bytes.data(), frames);
        for (int i = 0; i < frames; ) { const int n = std::min(frames - i, 1000); b.add(bytes.data() + static_cast<size_t>(i) * 4, n); i += n; }
        CHECK(a.chunks().size() == 3); CHECK(a.chunks() == b.chunks());
        bytes[ChunkHasher::kFramesPerChunk * 4 + 10] ^= 1;
        c.add(bytes.data(), frames);
        CHECK(c.chunks()[0] == a.chunks()[0]); CHECK(c.chunks()[1] != a.chunks()[1]); CHECK(c.chunks()[2] == a.chunks()[2]);
    }
    {
        SampleRing r(10);
        int32_t in[7] = {1,2,3,4,5,6,7}, out[10] = {};
        CHECK(r.push(in, 7)); CHECK(!r.push(in, 4));           // all or nothing
        CHECK(r.pop(out, 5) == 5); CHECK(out[0] == 1 && out[4] == 5);
        CHECK(r.push(in, 7));                                  // wraps around
        CHECK(r.readable() == 9);
        CHECK(r.pop(out, 10) == 9);
        CHECK(out[0] == 6 && out[1] == 7 && out[2] == 1 && out[8] == 7);
    }


    // ---- Why the stream stopped ----
    {
        // A real removal is ENODEV, or the kernel saying the device is gone.
        CHECK(classifyDisconnect("reap", 19, -1) == DisconnectKind::KernelRemoved);
        CHECK(classifyDisconnect("submit", 19, 1) == DisconnectKind::KernelRemoved);
        CHECK(classifyDisconnect("urb_status", 108, 0) == DisconnectKind::KernelRemoved);
        CHECK(classifyDisconnect("poll_hup", 0, -1) == DisconnectKind::KernelRemoved);
        // ESHUTDOWN while the kernel still lists the device is NOT a removal.
        CHECK(classifyDisconnect("urb_status", 108, 1) == DisconnectKind::ShutdownStillAttached);
        CHECK(classifyDisconnect("urb_status", 108, -1) == DisconnectKind::ShutdownUnknown);
        // A closed descriptor is the app's doing, not the DAC's.
        CHECK(classifyDisconnect("poll_nval", 9, 0) == DisconnectKind::DescriptorClosed);
        CHECK(classifyDisconnect("submit", 9, 1) == DisconnectKind::DescriptorClosed);
        CHECK(classifyDisconnect("submit", 22, 1) == DisconnectKind::Other);
        CHECK(std::strcmp(disconnectKindName(DisconnectKind::ShutdownStillAttached), "shutdown_attached") == 0);

        StatusHistogram h;
        CHECK(h.str() == "none");
        for (int i = 0; i < 12; ++i) h.add(-71);
        h.add(-75); h.add(-75); h.add(-75);
        CHECK(h.str() == "-71x12,-75x3");
        for (int c = 1; c <= 10; ++c) h.add(-c);        // more distinct codes than slots
        CHECK(h.str().find("otherx") != std::string::npos);
        CHECK(h.str().find(' ') == std::string::npos);   // safe inside a key=value list
    }

    std::printf(failures == 0 ? "all native tests passed\n" : "%d native test(s) FAILED\n", failures);
    return failures == 0 ? 0 : 1;
}
