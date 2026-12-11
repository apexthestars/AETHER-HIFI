// Sends audio from a FrameSource to a USB Audio Class DAC through usbfs isochronous transfers, and for
// asynchronous DACs follows the DAC's own clock using its feedback endpoint.
// The caller (Kotlin) has already opened the device, claimed the streaming interface, selected the alternate
// setting and set the sample rate. This class only moves packets.
#pragma once

#include <atomic>
#include <chrono>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "audio_core.h"
#include "frame_source.h"
#include "source_sequencer.h"

struct usbdevfs_urb;

namespace aether {

struct StreamParams {
    int fd = -1;          // usbfs file descriptor from UsbDeviceConnection (owned by Java, never closed here)
    int endpoint = 0;     // data endpoint address, direction bit clear (OUT)
    int maxPacket = 0;    // wMaxPacketSize in bytes
    int bInterval = 1;
    int uacVersion = 1;   // used only to guess the bus speed if the kernel will not tell us
    int rate = 48000;
    int channels = 2;
    int subslot = 2;      // bytes per sample slot
    // Feedback (asynchronous DACs). feedbackEndpoint == 0 means none.
    int feedbackEndpoint = 0;     // IN endpoint address, direction bit set
    int feedbackMaxPacket = 0;
    int feedbackExponent = 0;     // one report every 2^exponent bus units (frames at full speed, microframes at high speed)
};

class UsbStream {
public:
    // Takes ownership of `source`. On failure the source is destroyed and `error` says why.
    static UsbStream* start(const StreamParams& params, std::unique_ptr<FrameSource> source, std::string& error);
    ~UsbStream();

    void fadeOut();
    void setPaused(bool paused) { source_->setPaused(paused); }
    void seekTo(uint64_t frame) { source_->seekTo(frame); }
    // Queues the source that follows the current one (gapless, or after a skip when the current one is faded out).
    // The source must already be buffered and have the stream's rate and channel count.
    void queueNext(std::unique_ptr<FrameSource> next) { source_->queueNext(std::move(next)); }
    void clearNext() { source_->clearNext(); }
    std::string popFinished() { return source_->popFinished(); }
    const StreamParams& params() const { return params_; }
    std::string stats() const;
    // Stops the thread, cancels queued transfers, frees everything. Returns final statistics.
    std::string stop();

    // Asks the kernel to reset the device, like unplugging it and plugging it back. Returns 0, or an errno.
    static int resetDevice(int fd);

private:
    struct Slot {
        usbdevfs_urb* urb = nullptr;
        std::vector<uint8_t> buffer;
        bool inFlight = false;
        bool feedback = false;
    };

    UsbStream(const StreamParams& p, std::unique_ptr<FrameSource> s)
        : params_(p), source_(std::make_unique<SourceSequencer>(std::move(s), p.channels * p.subslot)) {}
    bool setup(std::string& error);
    bool submitAudio(Slot& slot);
    bool submitFeedback(Slot& slot);
    void handleAudioDone(usbdevfs_urb* urb);
    void handleFeedbackDone(Slot& slot, usbdevfs_urb* urb);
    void run();
    void drain();
    int nextPacketSamples();
    int probeAttached() const;
    void recordDisconnect(const char* source, int code);

    StreamParams params_;
    std::unique_ptr<SourceSequencer> source_;
    int pps_ = 1000;
    int unitsPerPacket_ = 1;
    int unitsPerSecond_ = 1000;
    int packetsPerUrb_ = 8;
    int frameBytes_ = 4;
    int maxSamplesPerPacket_ = 0;
    bool highSpeed_ = false;
    bool speedKnown_ = false;

    std::vector<Slot> slots_;
    PacketClock* exactClock_ = nullptr;              // no feedback: exact integer pattern
    FractionalPacketClock* fractionalClock_ = nullptr;  // feedback: follows the DAC
    FeedbackTracker* feedback_ = nullptr;
    int feedbackPacketsPerUrb_ = 4;
    std::thread thread_;
    std::atomic<bool> stopRequested_{false};
    std::atomic<bool> disconnected_{false};
    std::atomic<bool> endReached_{false};
    std::atomic<int> inFlight_{0};
    std::atomic<uint64_t> urbsDone_{0}, packetsSent_{0}, packetErrors_{0}, starved_{0}, submitFailures_{0};
    std::atomic<uint64_t> underrunFrames_{0}, tailFrames_{0}, feedbackValues_{0};
    std::atomic<double> feedbackHz_{0.0};
    std::atomic<int> lastErrno_{0};

    // Why and when the stream ended, and what the transfers reported. Guarded by diagMutex_.
    mutable std::mutex diagMutex_;
    DisconnectKind discKind_ = DisconnectKind::None;
    std::string discSource_ = "none";
    int discCode_ = 0;
    int discAttached_ = -1;
    long long discMs_ = 0;
    StatusHistogram urbHist_, packetHist_;
    uint64_t fbReports_ = 0, fbEmpty_ = 0, fbErrors_ = 0;
    std::string fbLast_ = "none";
    std::atomic<int> lastReapErrno_{0};
    std::chrono::steady_clock::time_point startedAt_ = std::chrono::steady_clock::now();
};

}  // namespace aether
