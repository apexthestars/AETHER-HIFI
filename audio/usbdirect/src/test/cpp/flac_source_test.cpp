// Runs FlacSource against real FLAC files made by the reference `flac` encoder.
// usage: flac_source_test <fixture dir>   (see tools/run-native-tests.sh)
#include <fcntl.h>
#include <unistd.h>

#include <chrono>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include <thread>
#include <vector>

#include "../../main/cpp/flac_source.h"
#include "../../main/cpp/source_sequencer.h"

using namespace aether;

static int failures = 0;
#define CHECK(cond)                                                                       \
    do {                                                                                  \
        if (!(cond)) { std::printf("  FAIL line %d: %s\n", __LINE__, #cond); ++failures; } \
    } while (0)

static std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream f(path, std::ios::binary);
    return std::vector<uint8_t>((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
}

static std::string stat(const std::string& stats, const std::string& key) {
    const std::string k = key + "=";
    size_t p = stats.find(k);
    while (p != std::string::npos && p != 0 && stats[p - 1] != ' ') p = stats.find(k, p + 1);
    if (p == std::string::npos) return "";
    const size_t start = p + k.size();
    return stats.substr(start, stats.find(' ', start) - start);
}

// What the DAC slots should contain for `raw` (little endian, bytesPerSample each): the sample's bytes at the top of the slot.
static std::vector<uint8_t> expectedPayload(const std::vector<uint8_t>& raw, int bytesPerSample, int subslot) {
    std::vector<uint8_t> out;
    out.reserve(raw.size() / bytesPerSample * subslot);
    for (size_t i = 0; i + bytesPerSample <= raw.size(); i += bytesPerSample) {
        for (int z = 0; z < subslot - bytesPerSample; ++z) out.push_back(0);
        for (int b = 0; b < bytesPerSample; ++b) out.push_back(raw[i + b]);
    }
    return out;
}

// Plays the whole file through the source the way the USB sender does: packet by packet at 1000 packets/s.
static std::vector<uint8_t> playAll(FlacSource& src, int rate, int frameBytes, int maxMillis = 20000) {
    std::vector<uint8_t> payload;
    PacketClock clock(rate, 1000);
    std::vector<uint8_t> packet(static_cast<size_t>(rate / 1000 + 2) * frameBytes);
    const auto start = std::chrono::steady_clock::now();
    while (!src.finished()) {
        const int want = clock.next();
        int got = src.read(packet.data(), want);
        payload.insert(payload.end(), packet.begin(), packet.begin() + static_cast<size_t>(got) * frameBytes);
        if (got < want) std::this_thread::sleep_for(std::chrono::milliseconds(1));  // decoder still catching up
        if (std::chrono::steady_clock::now() - start > std::chrono::milliseconds(maxMillis)) break;
    }
    return payload;
}

struct Case { const char* name; int rate, bits, channels; };

int main(int argc, char** argv) {
    if (argc < 2) { std::printf("usage: flac_source_test <dir>\n"); return 2; }
    const std::string dir = argv[1];
    const Case cases[] = {{"s16_44k", 44100, 16, 2}, {"s24_96k", 96000, 24, 2}, {"s24_192k", 192000, 24, 2}};

    for (const Case& c : cases) {
        const int bytesPerSample = c.bits / 8;
        const auto raw = readFile(dir + "/" + c.name + ".raw");
        for (int subslot = bytesPerSample; subslot <= 4; ++subslot) {
            std::printf("%s into %d-byte slots\n", c.name, subslot);
            const int fd = ::open((dir + "/" + std::string(c.name) + ".flac").c_str(), O_RDONLY);
            std::string err;
            FlacSource* src = FlacSource::open(fd, err);
            CHECK(src != nullptr);
            if (!src) continue;
            CHECK(src->info().rate == c.rate); CHECK(src->info().bits == c.bits); CHECK(src->info().channels == c.channels);
            CHECK(src->info().md5Stored);
            CHECK(src->begin(subslot, err));
            const auto payload = playAll(*src, c.rate, c.channels * subslot);
            const auto expected = expectedPayload(raw, bytesPerSample, subslot);
            CHECK(payload.size() == expected.size());
            CHECK(payload == expected);                    // the bytes sent are exactly the decoded samples
            const std::string st = src->stats();
            CHECK(stat(st, "md5") == "match");             // the decode equals the MD5 inside the file
            const unsigned long long total = std::stoull(stat(st, "total_frames"));
            CHECK(std::stoull(stat(st, "sent_frames")) == total);
            CHECK(std::stoull(stat(st, "chunks_compared")) == total / 4096);
            CHECK(stat(st, "chunks_compared") == stat(st, "chunks_matched"));
            CHECK(stat(st, "first_mismatch") == "-1");
            delete src;
        }
    }

    {   // Stopping part-way: fades out to silence, ends, and the chunks sent before the fade still match.
        std::printf("fade-out on stop\n");
        const int fd = ::open((dir + "/s24_96k.flac").c_str(), O_RDONLY);
        std::string err;
        FlacSource* src = FlacSource::open(fd, err);
        CHECK(src && src->begin(3, err));
        if (src) {
            std::vector<uint8_t> buf(200 * 6);
            for (int i = 0; i < 100; ++i) { src->read(buf.data(), 96); std::this_thread::sleep_for(std::chrono::milliseconds(1)); }
            src->requestStop();
            std::vector<uint8_t> tail;
            for (int i = 0; i < 200 && !src->finished(); ++i) {
                const int got = src->read(buf.data(), 96);
                tail.insert(tail.end(), buf.begin(), buf.begin() + got * 6);
            }
            CHECK(src->finished());
            for (int i = 0; i < 20; ++i) {                 // after the fade the output is silence
                const int got = src->read(buf.data(), 96);
                for (int b = 0; b < got * 6; ++b) CHECK(buf[b] == 0);
            }
            const std::string st = src->stats();
            CHECK(stat(st, "user_stop") == "1");
            CHECK(stat(st, "chunks_compared") == stat(st, "chunks_matched"));
            delete src;
        }
    }

    {   // A damaged file must not be reported as verified.
        std::printf("damaged file\n");
        auto bytes = readFile(dir + "/s16_44k.flac");
        for (size_t i = bytes.size() / 2; i < bytes.size() / 2 + 64; ++i) bytes[i] ^= 0x5A;
        const std::string path = dir + "/damaged.flac";
        { std::ofstream f(path, std::ios::binary); f.write(reinterpret_cast<const char*>(bytes.data()), bytes.size()); }
        const int fd = ::open(path.c_str(), O_RDONLY);
        std::string err;
        FlacSource* src = FlacSource::open(fd, err);
        CHECK(src != nullptr);
        if (src && src->begin(2, err)) {
            playAll(*src, 44100, 4, 8000);
            CHECK(stat(src->stats(), "md5") != "match");
        }
        delete src;
    }

    {   // Not a FLAC file.
        std::printf("not a FLAC file\n");
        const std::string path = dir + "/not.flac";
        { std::ofstream f(path); f << "this is plain text, not audio"; }
        const int fd = ::open(path.c_str(), O_RDONLY);
        std::string err;
        FlacSource* src = FlacSource::open(fd, err);
        CHECK(src == nullptr);
        CHECK(!err.empty());
    }


    // ---- Checking a file without playing it ----
    for (const Case& c : cases) {
        std::printf("verify %s without sound\n", c.name);
        const int fd = ::open((dir + "/" + std::string(c.name) + ".flac").c_str(), O_RDONLY);
        FlacVerification v;
        std::string err;
        CHECK(FlacSource::verify(fd, v, err));
        CHECK(v.md5 == FlacVerification::Md5::Match);
        CHECK(v.decodedFrames == v.totalFrames && v.totalFrames > 0);
        CHECK(v.chunks.size() == v.totalFrames / ChunkHasher::kFramesPerChunk);
        CHECK(v.info.rate == c.rate && v.info.bits == c.bits);

        // Play only the first part with the verified file as reference: every decoded block must equal the verified one.
        const int pfd = ::open((dir + "/" + std::string(c.name) + ".flac").c_str(), O_RDONLY);
        FlacSource* src = FlacSource::open(pfd, err);
        CHECK(src != nullptr);
        if (!src) continue;
        src->setReference(v.chunks, v.md5 == FlacVerification::Md5::Match);
        CHECK(src->begin(3 + (c.bits > 24 ? 1 : 0), err));
        std::vector<uint8_t> buf(static_cast<size_t>(c.rate / 1000 + 2) * 8);
        PacketClock clock(c.rate, 1000);
        for (int i = 0; i < 1200; ++i) { src->read(buf.data(), clock.next()); std::this_thread::sleep_for(std::chrono::microseconds(300)); }
        // Let the decoder run a little ahead, then stop early (this is the "stopped before the end" case).
        std::this_thread::sleep_for(std::chrono::milliseconds(150));
        const std::string st = src->stats();
        CHECK(stat(st, "ref_md5") == "match");
        CHECK(std::stoull(stat(st, "ref_chunks_compared")) > 0);
        CHECK(stat(st, "ref_chunks_compared") == stat(st, "ref_chunks_matched"));
        CHECK(stat(st, "ref_first_mismatch") == "-1");
        delete src;
    }

    {   // A damaged copy fails the check; and a damaged copy played against the good file's reference shows a difference.
        std::printf("verify damaged and truncated files\n");
        std::string err;
        FlacVerification good;
        CHECK(FlacSource::verify(::open((dir + "/s16_44k.flac").c_str(), O_RDONLY), good, err));
        FlacVerification bad;
        CHECK(FlacSource::verify(::open((dir + "/damaged.flac").c_str(), O_RDONLY), bad, err));
        CHECK(bad.md5 != FlacVerification::Md5::Match);

        auto bytes = readFile(dir + "/s16_44k.flac");
        bytes.resize(bytes.size() / 2);
        const std::string tpath = dir + "/truncated.flac";
        { std::ofstream f(tpath, std::ios::binary); f.write(reinterpret_cast<const char*>(bytes.data()), bytes.size()); }
        FlacVerification cut;
        CHECK(FlacSource::verify(::open(tpath.c_str(), O_RDONLY), cut, err));
        CHECK(cut.md5 != FlacVerification::Md5::Match);
        CHECK(cut.decodedFrames < cut.totalFrames);

        FlacSource* src = FlacSource::open(::open((dir + "/damaged.flac").c_str(), O_RDONLY), err);
        CHECK(src != nullptr);
        if (src) {
            src->setReference(good.chunks, true);
            if (src->begin(2, err)) {
                playAll(*src, 44100, 4, 8000);
                const std::string st = stat(src->stats(), "ref_first_mismatch");
                CHECK(st != "-1" || std::stoull(stat(src->stats(), "ref_chunks_compared")) < good.chunks.size());
            }
            delete src;
        }
    }

    {   // verify() on something that is not FLAC fails cleanly.
        std::string err;
        FlacVerification v;
        CHECK(!FlacSource::verify(::open((dir + "/not.flac").c_str(), O_RDONLY), v, err));
        CHECK(!err.empty());
    }


    // ---- Pause, resume, seek, gapless and skip ----
    {
        const int rate = 96000, subslot = 3, frameBytes = 6;
        const auto raw = readFile(dir + "/s24_96k.raw");
        const auto expected = expectedPayload(raw, 3, subslot);   // frameBytes per frame
        auto expectedAt = [&](uint64_t frame, int n) {
            return std::vector<uint8_t>(expected.begin() + frame * frameBytes, expected.begin() + (frame + n) * frameBytes);
        };
        auto openSrc = [&](const std::string& name) {
            std::string err;
            FlacSource* s = FlacSource::open(::open((dir + "/" + name + ".flac").c_str(), O_RDONLY), err);
            CHECK(s != nullptr);
            return s;
        };
        auto pace = [] { std::this_thread::sleep_for(std::chrono::microseconds(200)); };

        std::printf("pause and resume\n");
        {
            std::string err;
            FlacSource* src = openSrc("s24_96k");
            CHECK(src && src->begin(subslot, err));
            std::vector<uint8_t> buf(100 * frameBytes);
            for (int i = 0; i < 40; ++i) {                          // 4000 frames, untouched
                const uint64_t pos = src->positionFrames();
                CHECK(src->read(buf.data(), 100) == 100);
                CHECK(std::vector<uint8_t>(buf.begin(), buf.begin() + 100 * frameBytes) == expectedAt(pos, 100));
            }
            src->setPaused(true);
            for (int i = 0; i < 60; ++i) { src->read(buf.data(), 100); pace(); }   // ramps down within 12 ms, then silence
            const uint64_t pausedAt = src->positionFrames();
            CHECK(pausedAt > 4000 && pausedAt < 4000 + 1500);          // stopped soon after the request
            for (int i = 0; i < 30; ++i) {
                CHECK(src->read(buf.data(), 100) == 100);              // the stream keeps running with silence
                for (int b = 0; b < 100 * frameBytes; ++b) CHECK(buf[b] == 0);
                pace();
            }
            CHECK(src->positionFrames() == pausedAt);                  // no audio was consumed while paused
            CHECK(stat(src->stats(), "paused") == "1");
            src->setPaused(false);
            uint64_t resumedFrom = src->positionFrames();
            int checked = 0;
            for (int i = 0; i < 60; ++i) {
                const uint64_t pos = src->positionFrames();
                const int got = src->read(buf.data(), 100);
                if (pos >= resumedFrom + 1300 && got == 100) {          // after the 12 ms fade-in
                    CHECK(std::vector<uint8_t>(buf.begin(), buf.begin() + 100 * frameBytes) == expectedAt(pos, 100));
                    ++checked;
                }
            }
            CHECK(checked > 10);                                        // and it continued from exactly where it stopped
            const std::string st = stat(src->stats(), "paused");
            CHECK(st == "0");
            CHECK(std::stoull(stat(src->stats(), "ramp_frames")) > 0 && std::stoull(stat(src->stats(), "ramp_frames")) < 4000);
            CHECK(stat(src->stats(), "chunks_compared") == stat(src->stats(), "chunks_matched"));  // hashes cover the untouched samples
            delete src;
        }

        std::printf("seek\n");
        {
            std::string err;
            FlacVerification v;
            CHECK(FlacSource::verify(::open((dir + "/s24_96k.flac").c_str(), O_RDONLY), v, err));
            FlacSource* src = openSrc("s24_96k");
            CHECK(src != nullptr);
            src->setReference(v.chunks, true);
            CHECK(src->begin(subslot, err));
            std::vector<uint8_t> buf(100 * frameBytes);
            for (int i = 0; i < 50; ++i) src->read(buf.data(), 100);
            const uint64_t target = 200000, aligned = target / 4096 * 4096;
            src->seekTo(target);
            int checked = 0;
            for (int i = 0; i < 4000 && checked < 30; ++i) {
                const uint64_t pos = src->positionFrames();
                const int got = src->read(buf.data(), 100);
                if (pos == src->positionFrames()) pace(); else if (pos < aligned) { /* ramping down before the jump */ }
                if (pos >= aligned + 1300 && pos < aligned + 100000 && got == 100) {
                    CHECK(std::vector<uint8_t>(buf.begin(), buf.begin() + 100 * frameBytes) == expectedAt(pos, 100));
                    ++checked;
                }
            }
            CHECK(checked == 30);
            const std::string st = src->stats();
            CHECK(stat(st, "seeks") == "1");
            CHECK(stat(st, "chunk_base") == std::to_string(aligned / 4096));
            CHECK(stat(st, "md5") == "skipped");                        // a whole-file MD5 is no longer possible
            CHECK(std::stoull(stat(st, "chunks_compared")) > 0);
            CHECK(stat(st, "chunks_compared") == stat(st, "chunks_matched"));
            CHECK(std::stoull(stat(st, "ref_chunks_compared")) > 0);    // compared with the SAME blocks of the checked decode
            CHECK(stat(st, "ref_chunks_compared") == stat(st, "ref_chunks_matched"));
            // Seeking back to the start works too, and seeking past the end is clamped, not an error.
            src->seekTo(0);
            for (int i = 0; i < 3000 && !(stat(src->stats(), "seeks") == "2" && src->positionFrames() >= 2000); ++i) { src->read(buf.data(), 100); pace(); }
            CHECK(stat(src->stats(), "seeks") == "2");
            CHECK(src->positionFrames() >= 2000 && src->positionFrames() < 20000);
            src->seekTo(static_cast<uint64_t>(1) << 40);
            for (int i = 0; i < 6000 && !src->finished(); ++i) { src->read(buf.data(), 100); pace(); }
            CHECK(src->finished());
            delete src;
        }

        std::printf("gapless\n");
        {
            std::string err;
            FlacSource* a = openSrc("s24_96k");
            FlacSource* b = openSrc("s24_96k_b");
            CHECK(a && b && a->begin(subslot, err) && b->begin(subslot, err));
            SourceSequencer seq(std::unique_ptr<FrameSource>(a), frameBytes);
            seq.queueNext(std::unique_ptr<FrameSource>(b));
            std::vector<uint8_t> payload;
            std::vector<uint8_t> buf(96 * frameBytes);
            PacketClock clock(rate, 1000);
            bool sawSecond = false;
            for (int i = 0; i < 20000 && !seq.finished(); ++i) {
                const int want = clock.next();
                const int got = seq.read(buf.data(), want);
                payload.insert(payload.end(), buf.begin(), buf.begin() + got * frameBytes);
                if (got < want) pace();
                if (seq.trackIndex() == 1) sawSecond = true;
            }
            CHECK(sawSecond);
            const auto rawB = readFile(dir + "/s24_96k_b.raw");
            auto expectedAB = expected;
            const auto expectedB = expectedPayload(rawB, 3, subslot);
            expectedAB.insert(expectedAB.end(), expectedB.begin(), expectedB.end());
            CHECK(payload.size() == expectedAB.size());
            CHECK(payload == expectedAB);                               // no gap, no overlap, sample for sample
            const std::string first = seq.popFinished();
            CHECK(stat(first, "md5") == "match");
            CHECK(stat(first, "track_index") == "0");
            CHECK(stat(first, "chunks_compared") == stat(first, "chunks_matched"));
            CHECK(seq.popFinished().empty());
        }

        std::printf("skip to a queued track\n");
        {
            std::string err;
            FlacSource* a = openSrc("s24_96k");
            FlacSource* b = openSrc("s24_96k_b");
            CHECK(a && b);
            b->setStartRamp(true);
            CHECK(a->begin(subslot, err) && b->begin(subslot, err));
            SourceSequencer seq(std::unique_ptr<FrameSource>(a), frameBytes);
            std::vector<uint8_t> buf(96 * frameBytes), payload;
            PacketClock clock(rate, 1000);
            for (int i = 0; i < 200; ++i) { const int w = clock.next(); const int g = seq.read(buf.data(), w); payload.insert(payload.end(), buf.begin(), buf.begin() + g * frameBytes); }
            seq.queueNext(std::unique_ptr<FrameSource>(b));
            seq.requestStop();                                         // fade the current track out; the queued one takes over
            for (int i = 0; i < 20000 && !seq.finished(); ++i) {
                const int w = clock.next();
                const int g = seq.read(buf.data(), w);
                payload.insert(payload.end(), buf.begin(), buf.begin() + g * frameBytes);
                if (g < w) pace();
                if (seq.trackIndex() == 1 && payload.size() > static_cast<size_t>(rate) * frameBytes) break;
            }
            const std::string first = seq.popFinished();
            CHECK(stat(first, "user_stop") == "1");
            const uint64_t aFrames = std::stoull(stat(first, "sent_frames"));
            const auto rawB = readFile(dir + "/s24_96k_b.raw");
            const auto expectedB = expectedPayload(rawB, 3, subslot);
            CHECK(payload.size() > (aFrames + 3000) * frameBytes);
            // The new track starts from its first frame after a short fade-in (768 frames at this rate).
            for (uint64_t j = 1200; j < 2400; ++j) {
                CHECK(std::memcmp(payload.data() + (aFrames + j) * frameBytes, expectedB.data() + j * frameBytes, frameBytes) == 0);
            }
        }
    }

    std::printf(failures == 0 ? "all FLAC pipeline tests passed\n" : "%d FLAC pipeline test(s) FAILED\n", failures);
    return failures == 0 ? 0 : 1;
}
