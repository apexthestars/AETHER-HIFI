#include "usb_stream.h"

#include <errno.h>
#include <linux/usbdevice_fs.h>
#include <poll.h>
#include <sys/ioctl.h>
#include <sys/resource.h>
#include <unistd.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>

#ifdef __ANDROID__
#include <android/log.h>
#define ALOG(...) __android_log_print(ANDROID_LOG_INFO, "AetherUsb", __VA_ARGS__)
#else
#define ALOG(...) ((void)0)
#endif

namespace aether {

namespace {
constexpr int kUrbCount = 8;            // queued audio transfers
constexpr int kUrbMillis = 8;           // audio per transfer
constexpr int kMaxPacketsPerUrb = 64;   // well under usbfs' limit
constexpr int kFeedbackUrbCount = 4;
constexpr int kFeedbackMillis = 32;
constexpr int kMaxFeedbackPackets = 32;
}  // namespace

UsbStream* UsbStream::start(const StreamParams& params, std::unique_ptr<FrameSource> source, std::string& error) {
    if (params.fd < 0 || params.rate < 8000 || params.channels < 1 || params.channels > 8 || params.subslot < 1 ||
        params.subslot > 4 || (params.endpoint & 0x80) != 0 || params.maxPacket <= 0 || source == nullptr ||
        (params.feedbackEndpoint != 0 && ((params.feedbackEndpoint & 0x80) == 0 || params.feedbackMaxPacket < 3))) {
        error = "Invalid stream parameters.";
        return nullptr;
    }
    auto* s = new UsbStream(params, std::move(source));
    if (!s->setup(error)) {
        delete s;
        return nullptr;
    }
    return s;
}

bool UsbStream::setup(std::string& error) {
    startedAt_ = std::chrono::steady_clock::now();
    frameBytes_ = params_.channels * params_.subslot;

    // The kernel knows the real bus speed. If it will not say, UAC 2.0 devices are almost always high speed.
    const int speed = ioctl(params_.fd, USBDEVFS_GET_SPEED, 0);
    if (speed >= 0) {
        speedKnown_ = true;
        highSpeed_ = speed >= 3;  // 3 = high, 5 = super
    } else {
        highSpeed_ = params_.uacVersion >= 2;
    }
    unitsPerSecond_ = highSpeed_ ? 8000 : 1000;
    pps_ = packetsPerSecond(highSpeed_, params_.bInterval);
    unitsPerPacket_ = unitsPerSecond_ / pps_;

    maxSamplesPerPacket_ = params_.maxPacket / frameBytes_;
    const int neededSamples = (params_.rate + pps_ - 1) / pps_;
    if (neededSamples > maxSamplesPerPacket_) {
        char msg[200];
        std::snprintf(msg, sizeof msg, "A packet needs up to %d bytes but the endpoint accepts %d (speed %s, %d packets/s).",
                      neededSamples * frameBytes_, params_.maxPacket, highSpeed_ ? "high" : "full", pps_);
        error = msg;
        return false;
    }
    packetsPerUrb_ = std::clamp(pps_ * kUrbMillis / 1000, 1, kMaxPacketsPerUrb);

    if (params_.feedbackEndpoint != 0) {
        feedback_ = new FeedbackTracker(params_.rate, unitsPerSecond_);
        fractionalClock_ = new FractionalPacketClock();
        const int fbPps = std::max(1, unitsPerSecond_ >> std::clamp(params_.feedbackExponent, 0, 15));
        feedbackPacketsPerUrb_ = std::clamp(fbPps * kFeedbackMillis / 1000, 1, kMaxFeedbackPackets);
    } else {
        exactClock_ = new PacketClock(params_.rate, pps_);
    }

    const size_t audioUrbBytes = sizeof(usbdevfs_urb) + packetsPerUrb_ * sizeof(usbdevfs_iso_packet_desc);
    slots_.resize(kUrbCount + (feedback_ != nullptr ? kFeedbackUrbCount : 0));
    for (size_t i = 0; i < slots_.size(); ++i) {
        Slot& slot = slots_[i];
        slot.feedback = static_cast<int>(i) >= kUrbCount;
        const int packets = slot.feedback ? feedbackPacketsPerUrb_ : packetsPerUrb_;
        const size_t urbBytes = slot.feedback ? sizeof(usbdevfs_urb) + packets * sizeof(usbdevfs_iso_packet_desc) : audioUrbBytes;
        slot.urb = static_cast<usbdevfs_urb*>(std::calloc(1, urbBytes));
        slot.buffer.resize(static_cast<size_t>(slot.feedback ? params_.feedbackMaxPacket : params_.maxPacket) * packets);
        if (slot.urb == nullptr) {
            error = "Out of memory.";
            return false;
        }
    }
    // Feedback first, so the first audio packets already know the DAC's clock if it answers quickly.
    for (auto& slot : slots_) {
        if (slot.feedback && !submitFeedback(slot)) {
            error = std::string("The feedback transfer was refused: ") + std::strerror(lastErrno_.load());
            drain();
            return false;
        }
    }
    for (auto& slot : slots_) {
        if (!slot.feedback && !submitAudio(slot)) {
            error = std::string("The first transfer was refused: ") + std::strerror(lastErrno_.load());
            drain();
            return false;
        }
    }
    ALOG("stream start: speed=%d pps=%d packets/urb=%d frameBytes=%d feedback=%d", speed, pps_, packetsPerUrb_, frameBytes_,
         feedback_ != nullptr);
    thread_ = std::thread([this] { run(); });
    return true;
}

int UsbStream::nextPacketSamples() {
    int n;
    if (feedback_ != nullptr) n = fractionalClock_->next(feedback_->perPacketQ16(unitsPerPacket_));
    else n = exactClock_->next();
    return std::clamp(n, 0, maxSamplesPerPacket_);
}

bool UsbStream::submitAudio(Slot& slot) {
    usbdevfs_urb* urb = slot.urb;
    int offset = 0;
    for (int p = 0; p < packetsPerUrb_; ++p) {
        const int samples = nextPacketSamples();
        uint8_t* dst = slot.buffer.data() + offset;
        int got = source_->read(dst, samples);
        if (got < samples) {
            // The source ran dry: fill the rest of this packet with silence and say why.
            std::memset(dst + static_cast<size_t>(got) * frameBytes_, 0, static_cast<size_t>(samples - got) * frameBytes_);
            if (source_->finished()) {
                tailFrames_ += samples - got;
                endReached_ = true;
            } else {
                underrunFrames_ += samples - got;
            }
        }
        const int bytes = samples * frameBytes_;
        urb->iso_frame_desc[p].length = static_cast<unsigned int>(bytes);
        urb->iso_frame_desc[p].actual_length = 0;
        urb->iso_frame_desc[p].status = 0;
        offset += bytes;
    }
    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = static_cast<unsigned char>(params_.endpoint);
    urb->status = 0;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = slot.buffer.data();
    urb->buffer_length = offset;
    urb->actual_length = 0;
    urb->start_frame = 0;
    urb->number_of_packets = packetsPerUrb_;
    urb->error_count = 0;
    urb->signr = 0;
    urb->usercontext = &slot;
    if (ioctl(params_.fd, USBDEVFS_SUBMITURB, urb) < 0) {
        const int err = errno;
        lastErrno_ = err;
        ++submitFailures_;
        if (err == ENODEV || err == ESHUTDOWN || err == EBADF) recordDisconnect("submit", err);
        return false;
    }
    slot.inFlight = true;
    ++inFlight_;
    return true;
}

bool UsbStream::submitFeedback(Slot& slot) {
    usbdevfs_urb* urb = slot.urb;
    const int each = params_.feedbackMaxPacket;
    for (int p = 0; p < feedbackPacketsPerUrb_; ++p) {
        urb->iso_frame_desc[p].length = static_cast<unsigned int>(each);
        urb->iso_frame_desc[p].actual_length = 0;
        urb->iso_frame_desc[p].status = 0;
    }
    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = static_cast<unsigned char>(params_.feedbackEndpoint);
    urb->status = 0;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = slot.buffer.data();
    urb->buffer_length = each * feedbackPacketsPerUrb_;
    urb->actual_length = 0;
    urb->start_frame = 0;
    urb->number_of_packets = feedbackPacketsPerUrb_;
    urb->error_count = 0;
    urb->signr = 0;
    urb->usercontext = &slot;
    if (ioctl(params_.fd, USBDEVFS_SUBMITURB, urb) < 0) {
        const int err = errno;
        lastErrno_ = err;
        ++submitFailures_;
        if (err == ENODEV || err == ESHUTDOWN || err == EBADF) recordDisconnect("submit", err);
        return false;
    }
    slot.inFlight = true;
    ++inFlight_;
    return true;
}

void UsbStream::handleFeedbackDone(Slot& slot, usbdevfs_urb* urb) {
    int offset = 0;
    for (int p = 0; p < urb->number_of_packets; ++p) {
        const int length = static_cast<int>(urb->iso_frame_desc[p].actual_length);
        const int status = urb->iso_frame_desc[p].status;
        if (status != 0) {
            std::lock_guard<std::mutex> lock(diagMutex_);
            ++fbErrors_;
        } else if (length == 0) {
            std::lock_guard<std::mutex> lock(diagMutex_);
            ++fbEmpty_;
        } else {
            const uint8_t* data = slot.buffer.data() + offset;
            {
                std::lock_guard<std::mutex> lock(diagMutex_);
                ++fbReports_;
                char hex[24] = {};
                for (int i = 0; i < length && i < 8; ++i) std::snprintf(hex + i * 2, 3, "%02x", data[i]);
                fbLast_ = std::string(hex) + "/" + std::to_string(length) + "B";
            }
            uint32_t q16;
            if (feedbackToQ16(data, length, q16) && feedback_->update(q16)) {
                ++feedbackValues_;
                feedbackHz_ = feedback_->estimatedRateHz();
            }
        }
        offset += params_.feedbackMaxPacket;
    }
}

void UsbStream::handleAudioDone(usbdevfs_urb* urb) {
    for (int p = 0; p < urb->number_of_packets; ++p) {
        const int status = urb->iso_frame_desc[p].status;
        if (status != 0) {
            ++packetErrors_;
            std::lock_guard<std::mutex> lock(diagMutex_);
            packetHist_.add(status);
        } else {
            ++packetsSent_;
        }
    }
}

int UsbStream::probeAttached() const {
    const int r = ioctl(params_.fd, USBDEVFS_GET_SPEED, 0);
    if (r >= 0) return 1;
    return errno == ENODEV ? 0 : -1;
}

// Remembers the FIRST cause only. Asks the kernel whether the device is still attached, so a real removal can be
// told apart from an endpoint that was shut down on a device that is still there.
void UsbStream::recordDisconnect(const char* source, int code) {
    const int attached = probeAttached();
    {
        std::lock_guard<std::mutex> lock(diagMutex_);
        if (discKind_ == DisconnectKind::None) {
            discKind_ = classifyDisconnect(source, code, attached);
            discSource_ = source;
            discCode_ = code;
            discAttached_ = attached;
            discMs_ = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - startedAt_).count();
            ALOG("stream ended: %s source=%s errno=%d attached=%d after %lld ms", disconnectKindName(discKind_), source, code, attached, discMs_);
        }
    }
    disconnected_ = true;
}

int UsbStream::resetDevice(int fd) {
    return ioctl(fd, USBDEVFS_RESET, 0) == 0 ? 0 : errno;
}

void UsbStream::run() {
    setpriority(PRIO_PROCESS, 0, -10);  // best effort; ignored if not permitted
    while (!stopRequested_ && !disconnected_) {
        pollfd pfd{params_.fd, POLLOUT, 0};
        const int r = poll(&pfd, 1, 50);
        if (r < 0 && errno != EINTR) { lastErrno_ = errno; break; }
        if (r <= 0) continue;
        if (pfd.revents & POLLNVAL) { recordDisconnect("poll_nval", EBADF); break; }
        if (pfd.revents & (POLLERR | POLLHUP)) { recordDisconnect("poll_hup", 0); break; }
        for (;;) {
            usbdevfs_urb* done = nullptr;
            if (ioctl(params_.fd, USBDEVFS_REAPURBNDELAY, &done) < 0) {
                const int err = errno;
                if (err == ENODEV || err == EBADF) recordDisconnect("reap", err);
                else if (err != EAGAIN && err != EINTR) lastReapErrno_ = err;
                break;  // EAGAIN: nothing more completed right now
            }
            auto* slot = static_cast<Slot*>(done->usercontext);
            slot->inFlight = false;
            --inFlight_;
            if (done->status == -ENODEV || done->status == -ESHUTDOWN) { recordDisconnect("urb_status", -done->status); break; }
            if (done->status != 0) {
                std::lock_guard<std::mutex> lock(diagMutex_);
                urbHist_.add(done->status);
            }
            if (slot->feedback) {
                handleFeedbackDone(*slot, done);
                if (!stopRequested_) submitFeedback(*slot);
                continue;
            }
            // If this was the only audio transfer left in the queue, the DAC had nothing to play for a moment.
            int audioInFlight = 0;
            for (const auto& s : slots_) if (s.inFlight && !s.feedback) ++audioInFlight;
            if (audioInFlight == 0) ++starved_;
            ++urbsDone_;
            handleAudioDone(done);
            if (stopRequested_) continue;
            if (!submitAudio(*slot)) { if (disconnected_) break; }
        }
    }
}

void UsbStream::drain() {
    for (auto& slot : slots_) {
        if (slot.inFlight) ioctl(params_.fd, USBDEVFS_DISCARDURB, slot.urb);
    }
    // Cancelled transfers come back through REAP. Give them a moment.
    for (int waited = 0; inFlight_.load() > 0 && waited < 40; ++waited) {
        usbdevfs_urb* done = nullptr;
        if (ioctl(params_.fd, USBDEVFS_REAPURBNDELAY, &done) == 0) {
            auto* slot = static_cast<Slot*>(done->usercontext);
            slot->inFlight = false;
            --inFlight_;
        } else if (errno == ENODEV) {
            break;
        } else {
            usleep(25 * 1000);
        }
    }
}

void UsbStream::fadeOut() {
    if (source_ != nullptr) source_->requestStop();
}

std::string UsbStream::stats() const {
    std::string out;
    auto kv = [&out](const char* key, const std::string& value) { if (!out.empty()) out += ' '; out += key; out += '='; out += value; };
    auto num = [](unsigned long long v) { return std::to_string(v); };
    kv("transfers", num(urbsDone_.load()));
    kv("packets_ok", num(packetsSent_.load()));
    kv("packet_errors", num(packetErrors_.load()));
    kv("late_refills", num(starved_.load()));
    kv("submit_failures", num(submitFailures_.load()));
    kv("underrun_frames", num(underrunFrames_.load()));
    kv("tail_frames", num(tailFrames_.load()));
    kv("speed", highSpeed_ ? "high" : "full");
    kv("speed_known", speedKnown_ ? "1" : "0");
    kv("packets_per_s", std::to_string(pps_));
    kv("max_samples_per_packet", std::to_string(maxSamplesPerPacket_));
    kv("end_reached", endReached_.load() ? "1" : "0");
    kv("device_gone", disconnected_.load() ? "1" : "0");
    kv("last_submit_errno", std::to_string(lastErrno_.load()));
    kv("last_reap_errno", std::to_string(lastReapErrno_.load()));
    {
        std::lock_guard<std::mutex> lock(diagMutex_);
        kv("disconnect", disconnectKindName(discKind_));
        kv("disconnect_source", discSource_);
        kv("disconnect_code", std::to_string(discCode_));
        kv("disconnect_attached", std::to_string(discAttached_));
        kv("disconnect_ms", std::to_string(discMs_));
        kv("urb_status_hist", urbHist_.str());
        kv("packet_status_hist", packetHist_.str());
        kv("feedback", feedback_ != nullptr ? "on" : "off");
        kv("feedback_reports", num(fbReports_));
        kv("feedback_empty", num(fbEmpty_));
        kv("feedback_errors", num(fbErrors_));
        kv("feedback_last", fbLast_);
    }
    kv("feedback_values", num(feedbackValues_.load()));
    char hz[32];
    std::snprintf(hz, sizeof hz, "%.2f", feedbackHz_.load());
    kv("feedback_hz", hz);
    if (feedback_ != nullptr) {
        kv("feedback_accepted", num(feedback_->accepted()));
        kv("feedback_rejected", num(feedback_->rejected()));
    }
    if (source_ != nullptr) {
        const std::string s = source_->stats();
        if (!s.empty()) out += " " + s;
    }
    return out;
}

std::string UsbStream::stop() {
    stopRequested_ = true;
    if (thread_.joinable()) thread_.join();
    drain();
    const std::string result = stats();
    for (auto& slot : slots_) std::free(slot.urb);
    slots_.clear();
    delete exactClock_;
    delete fractionalClock_;
    delete feedback_;
    exactClock_ = nullptr;
    fractionalClock_ = nullptr;
    feedback_ = nullptr;
    source_.reset();
    return result;
}

UsbStream::~UsbStream() {
    if (thread_.joinable() || !slots_.empty()) stop();
}

}  // namespace aether
