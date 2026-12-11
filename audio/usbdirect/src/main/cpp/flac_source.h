// Bit-exact FLAC playback source. Decodes with dr_flac (public domain) on its own thread into a ring buffer.
// While decoding it checks the whole stream against the MD5 stored in the file, and it hashes the exact bytes
// that will be sent over USB so the sender can prove it sent what the decoder produced.
#pragma once

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "audio_core.h"
#include "frame_source.h"

namespace aether {

struct FlacInfo {
    int rate = 0;
    int channels = 0;
    int bits = 0;
    uint64_t totalFrames = 0;
    bool md5Stored = false;
};

// Result of decoding a whole file without playing it.
struct FlacVerification {
    enum class Md5 { Failed = 0, Match = 1, Mismatch = 2, NotStored = 3, Short = 4 };
    Md5 md5 = Md5::Failed;
    uint64_t decodedFrames = 0;
    uint64_t totalFrames = 0;
    int elapsedMs = 0;
    FlacInfo info;
    // One hash per block of ChunkHasher::kFramesPerChunk frames, over the decoded samples themselves (before any
    // packing for a DAC), so a later playback decode can be compared block by block with this checked decode.
    std::vector<uint64_t> chunks;
};

class FlacSource : public FrameSource {
public:
    // Takes ownership of `fd` (closes it on failure too). The fd must be seekable.
    static FlacSource* open(int fd, std::string& error);
    ~FlacSource() override;

    struct Reader;  // file reader, defined in the .cpp

    const FlacInfo& info() const { return info_; }

    // Decodes the whole file at full speed without any sound and checks it against the MD5 inside the file.
    // Takes ownership of `fd` (closes it on failure too).
    static bool verify(int fd, FlacVerification& out, std::string& error);

    // A previous full check of this same file. Call before begin(). While playing, every decoded block is compared
    // with it, and only a reference whose MD5 matched should be passed in.
    void setReference(const std::vector<uint64_t>& chunks, bool md5Matched);

    // Starts the decoder thread and waits until a little audio is buffered. `subslot` is the DAC's bytes per sample.
    bool begin(int subslot, std::string& error);

    int read(uint8_t* out, int frames) override;
    bool finished() const override;
    void requestStop() override;
    void setPaused(bool paused) override { wantPlay_ = !paused; }
    // Seeks are made to the start of a 4096-frame block, so block hashes stay comparable with a checked decode.
    void seekTo(uint64_t frame) override;
    void setStartRamp(bool ramp) override { startRamp_ = ramp; }
    std::string stats() const override;

    // Frames of the file consumed so far (where playback is).
    uint64_t positionFrames() const { return positionBase_.load() + sentSinceSeek_.load(); }

private:
    FlacSource() = default;
    void decodeLoop();

    Reader* reader_ = nullptr;
    void* flac_ = nullptr;  // drflac*, kept opaque so this header does not pull in dr_flac
    FlacInfo info_;
    uint8_t md5Stored_[16] = {};
    int fd_ = -1;

    int subslot_ = 0;
    int frameBytes_ = 0;
    SampleRing* ring_ = nullptr;
    std::thread thread_;
    std::atomic<bool> stop_{false};
    std::atomic<bool> decodeDone_{false};
    std::atomic<uint64_t> decodedFrames_{0};
    std::atomic<uint64_t> sentFrames_{0};

    // Verification state, guarded by hashMutex_.
    mutable std::mutex hashMutex_;
    ChunkHasher* decodeHasher_ = nullptr;
    ChunkHasher* canonHasher_ = nullptr;   // hashes of the decoded samples, comparable with a verification pass
    std::vector<uint64_t> reference_;
    bool referenceMd5Matched_ = false;
    ChunkHasher* sendHasher_ = nullptr;
    enum class Md5State { Pending, NotStored, Match, Mismatch, Skipped } md5State_ = Md5State::Pending;
    uint64_t chunkBase_ = 0;  // index of the first hashed block (after a seek), guarded by hashMutex_

    // Transport. The control thread writes, the USB thread (read) and the decoder thread react.
    std::atomic<bool> wantPlay_{true};
    std::atomic<bool> stopFade_{false};
    std::atomic<bool> faded_{false};
    std::atomic<bool> startRamp_{false};
    std::atomic<uint64_t> seekSeq_{0}, handledSeq_{0}, seekTarget_{0};
    std::atomic<bool> parkedForSeek_{false};
    std::atomic<uint64_t> positionBase_{0}, sentSinceSeek_{0}, rampFrames_{0}, pausedFrames_{0}, seeks_{0};
    // USB thread only.
    float gain_ = 1.0f;
    float rampUp_ = 0.0f, rampDown_ = 0.0f, stopStep_ = 0.0f;
    std::vector<int32_t> scratch_;
    std::vector<float> gains_;
};

}  // namespace aether
