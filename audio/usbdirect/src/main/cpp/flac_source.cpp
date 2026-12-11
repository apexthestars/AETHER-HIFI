#include "flac_source.h"

#include <errno.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>

#define DR_FLAC_NO_STDIO
#define DR_FLAC_NO_OGG
#include "md5.h"
#include "third_party/dr_flac/dr_flac.h"

namespace aether {

// Buffered, seekable reader over a file descriptor. pread keeps the fd's own offset untouched.
struct FlacSource::Reader {
    int fd = -1;
    off_t pos = 0;
    off_t size = -1;
    std::vector<uint8_t> buf = std::vector<uint8_t>(128 * 1024);
    off_t bufStart = 0;
    size_t bufLen = 0;
    uint8_t md5[16] = {};
    bool gotStreamInfo = false;

    size_t read(void* out, size_t n) {
        auto* dst = static_cast<uint8_t*>(out);
        size_t total = 0;
        while (total < n) {
            if (pos >= bufStart && pos < bufStart + static_cast<off_t>(bufLen)) {
                const size_t offset = static_cast<size_t>(pos - bufStart);
                const size_t take = std::min(n - total, bufLen - offset);
                std::memcpy(dst + total, buf.data() + offset, take);
                total += take;
                pos += static_cast<off_t>(take);
            } else {
                const ssize_t r = pread(fd, buf.data(), buf.size(), pos);
                if (r <= 0) break;
                bufStart = pos;
                bufLen = static_cast<size_t>(r);
            }
        }
        return total;
    }

    bool seek(int offset, drflac_seek_origin origin) {
        off_t target = 0;
        if (origin == DRFLAC_SEEK_SET) target = offset;
        else if (origin == DRFLAC_SEEK_CUR) target = pos + offset;
        else {
            if (size < 0) {
                struct stat st;
                if (fstat(fd, &st) != 0) return false;
                size = st.st_size;
            }
            target = size + offset;
        }
        if (target < 0) return false;
        pos = target;
        return true;
    }
};

namespace {
size_t onRead(void* user, void* out, size_t n) { return static_cast<FlacSource::Reader*>(user)->read(out, n); }
drflac_bool32 onSeek(void* user, int offset, drflac_seek_origin origin) {
    return static_cast<FlacSource::Reader*>(user)->seek(offset, origin) ? DRFLAC_TRUE : DRFLAC_FALSE;
}
drflac_bool32 onTell(void* user, drflac_int64* cursor) {
    *cursor = static_cast<FlacSource::Reader*>(user)->pos;
    return DRFLAC_TRUE;
}
void onMeta(void* user, drflac_metadata* meta) {
    auto* r = static_cast<FlacSource::Reader*>(user);
    if (meta->type == DRFLAC_METADATA_BLOCK_TYPE_STREAMINFO) {
        std::memcpy(r->md5, meta->data.streaminfo.md5, 16);
        r->gotStreamInfo = true;
    }
}
constexpr int kBlockFrames = 4096;

// The decoded samples as little-endian 32-bit values: the same bytes for any DAC, so hashes are comparable across runs.
void canonicalBytes(const int32_t* block, size_t samples, uint8_t* out) {
    for (size_t i = 0; i < samples; ++i) {
        const uint32_t v = static_cast<uint32_t>(block[i]);
        out[i * 4] = static_cast<uint8_t>(v);
        out[i * 4 + 1] = static_cast<uint8_t>(v >> 8);
        out[i * 4 + 2] = static_cast<uint8_t>(v >> 16);
        out[i * 4 + 3] = static_cast<uint8_t>(v >> 24);
    }
}

// The layout FLAC's own MD5 is defined over: little endian, whole bytes per sample.
size_t md5Bytes(const int32_t* block, size_t samples, int shift, int bytesPerSample, uint8_t* out) {
    size_t m = 0;
    for (size_t i = 0; i < samples; ++i) {
        const int32_t v = block[i] >> shift;
        for (int b = 0; b < bytesPerSample; ++b) out[m++] = static_cast<uint8_t>((static_cast<uint32_t>(v) >> (8 * b)) & 0xFF);
    }
    return m;
}
}  // namespace

FlacSource* FlacSource::open(int fd, std::string& error) {
    auto* s = new FlacSource();
    s->fd_ = fd;
    s->reader_ = new Reader();
    s->reader_->fd = fd;
    s->flac_ = drflac_open_with_metadata(onRead, onSeek, onTell, onMeta, s->reader_, nullptr);
    if (s->flac_ == nullptr) {
        error = "This is not a FLAC file, or it could not be read.";
        delete s;
        return nullptr;
    }
    auto* f = static_cast<drflac*>(s->flac_);
    s->info_.rate = static_cast<int>(f->sampleRate);
    s->info_.channels = f->channels;
    s->info_.bits = f->bitsPerSample;
    s->info_.totalFrames = f->totalPCMFrameCount;
    std::memcpy(s->md5Stored_, s->reader_->md5, 16);
    for (uint8_t b : s->md5Stored_) if (b != 0) s->info_.md5Stored = true;
    if (s->info_.channels < 1 || s->info_.channels > 8 || s->info_.bits < 4 || s->info_.bits > 32 || s->info_.rate <= 0) {
        error = "The FLAC header has values this player does not support.";
        delete s;
        return nullptr;
    }
    return s;
}

FlacSource::~FlacSource() {
    stop_ = true;
    if (thread_.joinable()) thread_.join();
    if (flac_ != nullptr) drflac_close(static_cast<drflac*>(flac_));
    delete reader_;
    delete ring_;
    delete decodeHasher_;
    delete sendHasher_;
    delete canonHasher_;
    if (fd_ >= 0) close(fd_);
}

void FlacSource::setReference(const std::vector<uint64_t>& chunks, bool md5Matched) {
    reference_ = chunks;
    referenceMd5Matched_ = md5Matched;
}

bool FlacSource::verify(int fd, FlacVerification& out, std::string& error) {
    FlacSource* s = open(fd, error);
    if (s == nullptr) return false;
    const auto started = std::chrono::steady_clock::now();
    auto* f = static_cast<drflac*>(s->flac_);
    const int ch = s->info_.channels;
    const int shift = 32 - s->info_.bits;
    const int bytesPerSample = (s->info_.bits + 7) / 8;
    std::vector<int32_t> block(static_cast<size_t>(kBlockFrames) * ch);
    std::vector<uint8_t> md5Buf(static_cast<size_t>(kBlockFrames) * ch * bytesPerSample);
    std::vector<uint8_t> canon(static_cast<size_t>(kBlockFrames) * ch * 4);
    Md5 md5;
    ChunkHasher hasher(ch * 4);
    uint64_t frames = 0;
    for (;;) {
        const drflac_uint64 got = drflac_read_pcm_frames_s32(f, kBlockFrames, block.data());
        if (got == 0) break;
        const size_t samples = static_cast<size_t>(got) * ch;
        md5.update(md5Buf.data(), md5Bytes(block.data(), samples, shift, bytesPerSample, md5Buf.data()));
        canonicalBytes(block.data(), samples, canon.data());
        hasher.add(canon.data(), static_cast<int>(got));
        frames += got;
    }
    uint8_t digest[16];
    md5.finish(digest);
    out.info = s->info_;
    out.decodedFrames = frames;
    out.totalFrames = s->info_.totalFrames;
    out.chunks = hasher.chunks();
    const bool complete = s->info_.totalFrames == 0 || frames == s->info_.totalFrames;
    if (!s->info_.md5Stored) out.md5 = FlacVerification::Md5::NotStored;
    else if (!complete) out.md5 = FlacVerification::Md5::Short;
    else out.md5 = std::memcmp(digest, s->md5Stored_, 16) == 0 ? FlacVerification::Md5::Match : FlacVerification::Md5::Mismatch;
    out.elapsedMs = static_cast<int>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - started).count());
    delete s;
    return true;
}

bool FlacSource::begin(int subslot, std::string& error) {
    if (subslot < 1 || subslot > 4 || info_.bits > subslot * 8) {
        error = "The DAC sample slot is smaller than the file's bit depth.";
        return false;
    }
    subslot_ = subslot;
    frameBytes_ = info_.channels * subslot;
    ring_ = new SampleRing(static_cast<size_t>(info_.rate) * info_.channels * 3 / 2);
    decodeHasher_ = new ChunkHasher(frameBytes_);
    sendHasher_ = new ChunkHasher(frameBytes_);
    canonHasher_ = new ChunkHasher(info_.channels * 4);
    scratch_.resize(static_cast<size_t>(8192) * info_.channels);
    gains_.resize(8192);
    // Short ramps so pause, resume and seek do not click: 12 ms; a stop or skip fades over 40 ms; a start ramp is 8 ms.
    rampDown_ = 1.0f / static_cast<float>(std::max(1.0, info_.rate * 0.012));
    stopStep_ = 1.0f / static_cast<float>(std::max(1.0, info_.rate * 0.040));
    rampUp_ = startRamp_.load() ? 1.0f / static_cast<float>(std::max(1.0, info_.rate * 0.008)) : rampDown_;
    gain_ = startRamp_.load() ? 0.0f : 1.0f;
    thread_ = std::thread([this] { decodeLoop(); });

    // Wait for about 300 ms of audio so the DAC never starts hungry.
    const size_t want = std::min(ring_->capacity() / 2, static_cast<size_t>(info_.rate) * info_.channels * 3 / 10);
    for (int waited = 0; waited < 3000; waited += 5) {
        if (ring_->readable() >= want || decodeDone_) break;
        std::this_thread::sleep_for(std::chrono::milliseconds(5));
    }
    if (ring_->readable() == 0) {
        error = "The decoder produced no audio.";
        return false;
    }
    return true;
}

void FlacSource::seekTo(uint64_t frame) {
    seekTarget_ = frame;
    ++seekSeq_;
}

void FlacSource::decodeLoop() {
    auto* f = static_cast<drflac*>(flac_);
    const int ch = info_.channels;
    const int shift = 32 - info_.bits;
    const int bytesPerSample = (info_.bits + 7) / 8;
    std::vector<int32_t> block(static_cast<size_t>(kBlockFrames) * ch);
    std::vector<uint8_t> packed(static_cast<size_t>(kBlockFrames) * frameBytes_);
    std::vector<uint8_t> md5Buf(static_cast<size_t>(kBlockFrames) * ch * bytesPerSample);
    std::vector<uint8_t> canon(static_cast<size_t>(kBlockFrames) * ch * 4);
    Md5 md5;
    bool md5Valid = true;  // false after a seek: the whole-file MD5 cannot be completed any more
    while (!stop_) {
        const uint64_t seq = seekSeq_.load();
        if (handledSeq_.load() != seq) {
            // A seek was asked for. Wait until the USB side has faded to silence and parked, then move.
            if (!parkedForSeek_.load()) { std::this_thread::sleep_for(std::chrono::milliseconds(1)); continue; }
            uint64_t target = seekTarget_.load();
            const uint64_t total = info_.totalFrames;
            if (total > 0 && target >= total) target = total - 1;
            target = target / kBlockFrames * kBlockFrames;  // start of a block, so hashes stay aligned with a checked decode
            drflac_seek_to_pcm_frame(f, target);
            ring_->reset();                                  // safe: the consumer is parked
            {
                std::lock_guard<std::mutex> lock(hashMutex_);
                delete decodeHasher_; delete sendHasher_; delete canonHasher_;
                decodeHasher_ = new ChunkHasher(frameBytes_);
                sendHasher_ = new ChunkHasher(frameBytes_);
                canonHasher_ = new ChunkHasher(ch * 4);
                chunkBase_ = target / kBlockFrames;
                md5State_ = Md5State::Skipped;
            }
            md5Valid = false;
            positionBase_ = target;
            sentSinceSeek_ = 0;
            decodedFrames_ = target;
            decodeDone_ = false;
            ++seeks_;
            handledSeq_ = seq;  // last, so the USB side only unparks once everything above is in place
            continue;
        }
        if (decodeDone_) { std::this_thread::sleep_for(std::chrono::milliseconds(5)); continue; }  // idle at the end: a seek can still come
        const drflac_uint64 got = drflac_read_pcm_frames_s32(f, kBlockFrames, block.data());
        if (got == 0) {
            uint8_t digest[16];
            md5.finish(digest);
            std::lock_guard<std::mutex> lock(hashMutex_);
            if (md5Valid) {
                const bool complete = info_.totalFrames == 0 || decodedFrames_ == info_.totalFrames;
                if (!info_.md5Stored) md5State_ = Md5State::NotStored;
                else md5State_ = (complete && std::memcmp(digest, md5Stored_, 16) == 0) ? Md5State::Match : Md5State::Mismatch;
            }
            decodeDone_ = true;
            continue;
        }
        const size_t samples = static_cast<size_t>(got) * ch;
        if (md5Valid) md5.update(md5Buf.data(), md5Bytes(block.data(), samples, shift, bytesPerSample, md5Buf.data()));
        canonicalBytes(block.data(), samples, canon.data());
        for (size_t i = 0; i < samples; ++i) packSample(block[i], subslot_, packed.data() + i * subslot_);
        {
            std::lock_guard<std::mutex> lock(hashMutex_);
            decodeHasher_->add(packed.data(), static_cast<int>(got));
            canonHasher_->add(canon.data(), static_cast<int>(got));
        }
        decodedFrames_ += got;
        // Wait for room, but give up the block if a seek arrives: its audio is about to be thrown away anyway.
        // Compare with the CURRENT request number, not the one seen at the top of the loop: a seek that arrives while the
        // ring is full parks the USB side, which then never frees room, so waiting on the old number would hang.
        while (!stop_ && seekSeq_.load() == seq && !ring_->push(block.data(), samples)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(2));
        }
    }
}

int FlacSource::read(uint8_t* out, int frames) {
    const int ch = info_.channels;
    const bool seekPending = handledSeq_.load() != seekSeq_.load();
    const bool stopping = stopFade_.load();
    const bool wantSound = wantPlay_.load() && !seekPending && !stopping;
    const float target = wantSound ? 1.0f : 0.0f;
    if (!seekPending) parkedForSeek_ = false;

    // Silent and staying silent: paused, waiting for a seek to finish, or faded out after a stop.
    if (gain_ <= 0.0f && target == 0.0f) {
        if (seekPending) parkedForSeek_ = true;
        if (stopping) { faded_ = true; return 0; }  // nothing more will come from this source
        std::memset(out, 0, static_cast<size_t>(frames) * frameBytes_);
        pausedFrames_ += frames;
        return frames;
    }

    const float step = stopping ? stopStep_ : (target < gain_ ? rampDown_ : rampUp_);
    // How many frames until the fade to silence ends. Do not take more audio than that from the ring, so a pause
    // keeps the rest of the stream and resumes exactly where it stopped.
    int limit = frames;
    if (target == 0.0f) limit = std::min(limit, static_cast<int>(std::ceil(gain_ / step)));
    const int n = static_cast<int>(std::min<size_t>(static_cast<size_t>(std::max(limit, 0)), ring_->readable() / ch));
    if (n > 0) {
        if (scratch_.size() < static_cast<size_t>(n) * ch) scratch_.resize(static_cast<size_t>(n) * ch);
        if (gains_.size() < static_cast<size_t>(n)) gains_.resize(n);
        ring_->pop(scratch_.data(), static_cast<size_t>(n) * ch);
        // 1) the untouched samples, packed for the DAC and hashed, so the hash is always over what the decoder produced
        for (int i = 0; i < n * ch; ++i) packSample(scratch_[i], subslot_, out + static_cast<size_t>(i) * subslot_);
        {
            std::lock_guard<std::mutex> lock(hashMutex_);
            sendHasher_->add(out, n);
        }
        // 2) then the ramp, if there is one: fades at pause, resume, seek, skip and stop are applied after hashing
        bool ramped = false;
        for (int f = 0; f < n; ++f) {
            if (gain_ < target) gain_ = std::min(target, gain_ + step);
            else if (gain_ > target) gain_ = std::max(target, gain_ - step);
            gains_[f] = gain_;
            if (gain_ != 1.0f) ramped = true;
        }
        if (ramped) {
            for (int f = 0; f < n; ++f) {
                const float g = gains_[f];
                if (g == 1.0f) continue;
                ++rampFrames_;
                for (int c = 0; c < ch; ++c) {
                    const int32_t v = static_cast<int32_t>(static_cast<double>(scratch_[f * ch + c]) * g);
                    packSample(v, subslot_, out + (static_cast<size_t>(f) * ch + c) * subslot_);
                }
            }
        }
        sentSinceSeek_ += n;
    }
    if (stopping && gain_ <= 0.0f) faded_ = true;
    if (n < frames && target == 0.0f && gain_ <= 0.0f && !stopping) {
        // The fade finished inside this call: fill the rest with silence (the ring was left untouched).
        std::memset(out + static_cast<size_t>(n) * frameBytes_, 0, static_cast<size_t>(frames - n) * frameBytes_);
        pausedFrames_ += frames - n;
        return frames;
    }
    return n;
}

bool FlacSource::finished() const {
    return faded_ || (decodeDone_ && ring_ != nullptr && ring_->readable() < static_cast<size_t>(info_.channels) &&
                      handledSeq_.load() == seekSeq_.load());
}

void FlacSource::requestStop() {
    stopFade_ = true;
}

std::string FlacSource::stats() const {
    uint64_t compared = 0, matched = 0, refCompared = 0, refMatched = 0, base = 0;
    long long firstMismatch = -1, refFirstMismatch = -1;
    const char* md5 = "pending";
    {
        std::lock_guard<std::mutex> lock(hashMutex_);
        base = chunkBase_;
        if (decodeHasher_ != nullptr && sendHasher_ != nullptr) {
            const auto& d = decodeHasher_->chunks();
            const auto& s = sendHasher_->chunks();
            compared = std::min(d.size(), s.size());
            for (uint64_t i = 0; i < compared; ++i) {
                if (d[i] == s[i]) ++matched;
                else if (firstMismatch < 0) firstMismatch = static_cast<long long>(base + i);
            }
        }
        if (canonHasher_ != nullptr && !reference_.empty() && base < reference_.size()) {
            // After a seek the decode starts at block `base` of the file, so compare with the same blocks of the check.
            const auto& cs = canonHasher_->chunks();
            refCompared = std::min<uint64_t>(cs.size(), reference_.size() - base);
            for (uint64_t i = 0; i < refCompared; ++i) {
                if (cs[i] == reference_[base + i]) ++refMatched;
                else if (refFirstMismatch < 0) refFirstMismatch = static_cast<long long>(base + i);
            }
        }
        switch (md5State_) {
            case Md5State::Match: md5 = "match"; break;
            case Md5State::Mismatch: md5 = "mismatch"; break;
            case Md5State::NotStored: md5 = "not_stored"; break;
            case Md5State::Skipped: md5 = "skipped"; break;
            default: md5 = "pending"; break;
        }
    }
    const uint64_t position = positionFrames();
    char buf[700];
    std::snprintf(buf, sizeof buf,
                  "decoded_frames=%llu sent_frames=%llu total_frames=%llu md5=%s decode_done=%d chunks_compared=%llu chunks_matched=%llu "
                  "first_mismatch=%lld chunk_frames=%d position_ms=%llu source_finished=%d user_stop=%d "
                  "ref_md5=%s ref_chunks_compared=%llu ref_chunks_matched=%llu ref_first_mismatch=%lld "
                  "paused=%d seeks=%llu ramp_frames=%llu paused_frames=%llu chunk_base=%llu",
                  static_cast<unsigned long long>(decodedFrames_.load()), static_cast<unsigned long long>(sentSinceSeek_.load()),
                  static_cast<unsigned long long>(info_.totalFrames), md5, decodeDone_.load() ? 1 : 0,
                  static_cast<unsigned long long>(compared), static_cast<unsigned long long>(matched), firstMismatch,
                  ChunkHasher::kFramesPerChunk, static_cast<unsigned long long>(info_.rate > 0 ? position * 1000 / info_.rate : 0),
                  finished() ? 1 : 0, stopFade_.load() ? 1 : 0, referenceMd5Matched_ ? "match" : "none",
                  static_cast<unsigned long long>(refCompared), static_cast<unsigned long long>(refMatched), refFirstMismatch,
                  wantPlay_.load() ? 0 : 1, static_cast<unsigned long long>(seeks_.load()),
                  static_cast<unsigned long long>(rampFrames_.load()), static_cast<unsigned long long>(pausedFrames_.load()),
                  static_cast<unsigned long long>(base));
    return buf;
}

}  // namespace aether
