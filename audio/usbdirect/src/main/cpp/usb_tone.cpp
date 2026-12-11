#include "usb_tone.h"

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
constexpr int kUrbCount = 8;            // queued transfers
constexpr int kUrbMillis = 8;           // audio per transfer
constexpr int kMaxPacketsPerUrb = 64;   // well under usbfs' limit
constexpr double kToneHz = 440.0;
}  // namespace

ToneStream* ToneStream::start(const ToneParams& params, std::string& error) {
    if (params.fd < 0 || params.rate < 8000 || params.channels < 1 || params.channels > 8 ||
        params.subslot < 1 || params.subslot > 4 || params.bits < 8 || params.bits > params.subslot * 8 ||
        (params.endpoint & 0x80) != 0 || params.maxPacket <= 0) {
        error = "Invalid stream parameters.";
        return nullptr;
    }
    auto* s = new ToneStream(params);
    if (!s->setup(error)) {
        delete s;
        return nullptr;
    }
    return s;
}

bool ToneStream::setup(std::string& error) {
    frameBytes_ = params_.channels * params_.subslot;

    // The kernel knows the real bus speed. If it will not say, UAC 2.0 devices are almost always high speed.
    const int speed = ioctl(params_.fd, USBDEVFS_GET_SPEED, 0);
    if (speed >= 0) {
        speedKnown_ = true;
        speedCode_ = speed;
        highSpeed_ = speed >= 3;  // 3 = high, 5 = super
    } else {
        highSpeed_ = params_.uacVersion >= 2;
    }
    pps_ = packetsPerSecond(highSpeed_, params_.bInterval);

    const int maxSamples = (params_.rate + pps_ - 1) / pps_;
    if (maxSamples * frameBytes_ > params_.maxPacket) {
        char msg[160];
        std::snprintf(msg, sizeof msg, "A packet needs up to %d bytes but the endpoint accepts %d (speed %s, %d packets/s).",
                      maxSamples * frameBytes_, params_.maxPacket, highSpeed_ ? "high" : "full", pps_);
        error = msg;
        return false;
    }
    packetsPerUrb_ = std::clamp(pps_ * kUrbMillis / 1000, 1, kMaxPacketsPerUrb);

    clock_ = new PacketClock(params_.rate, pps_);
    tone_ = new ToneGenerator(params_.rate, params_.channels, params_.subslot, params_.bits, params_.levelDb, kToneHz);

    slots_.resize(kUrbCount);
    const size_t urbBytes = sizeof(usbdevfs_urb) + packetsPerUrb_ * sizeof(usbdevfs_iso_packet_desc);
    for (auto& slot : slots_) {
        slot.urb = static_cast<usbdevfs_urb*>(std::calloc(1, urbBytes));
        slot.buffer.resize(static_cast<size_t>(params_.maxPacket) * packetsPerUrb_);
        if (slot.urb == nullptr) {
            error = "Out of memory.";
            return false;
        }
    }
    for (auto& slot : slots_) {
        if (!submit(slot)) {
            error = std::string("The first transfer was refused: ") + std::strerror(lastErrno_.load());
            drain();
            return false;
        }
    }
    ALOG("tone start: speed=%d pps=%d packets/urb=%d frameBytes=%d", speed, pps_, packetsPerUrb_, frameBytes_);
    thread_ = std::thread([this] { run(); });
    return true;
}

// Fills the slot's buffer with the next packets and describes them to the kernel. Returns bytes used.
int ToneStream::fill(Slot& slot) {
    usbdevfs_urb* urb = slot.urb;
    int offset = 0;
    for (int p = 0; p < packetsPerUrb_; ++p) {
        const int samples = clock_->next();
        const int bytes = samples * frameBytes_;
        tone_->render(slot.buffer.data() + offset, samples);
        urb->iso_frame_desc[p].length = static_cast<unsigned int>(bytes);
        urb->iso_frame_desc[p].actual_length = 0;
        urb->iso_frame_desc[p].status = 0;
        offset += bytes;
    }
    return offset;
}

bool ToneStream::submit(Slot& slot) {
    usbdevfs_urb* urb = slot.urb;
    const int bytes = fill(slot);
    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = static_cast<unsigned char>(params_.endpoint);
    urb->status = 0;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = slot.buffer.data();
    urb->buffer_length = bytes;
    urb->actual_length = 0;
    urb->start_frame = 0;
    urb->number_of_packets = packetsPerUrb_;
    urb->error_count = 0;
    urb->signr = 0;
    urb->usercontext = &slot;
    if (ioctl(params_.fd, USBDEVFS_SUBMITURB, urb) < 0) {
        lastErrno_ = errno;
        if (errno == ENODEV || errno == ESHUTDOWN) disconnected_ = true;
        ++submitFailures_;
        return false;
    }
    slot.inFlight = true;
    ++inFlight_;
    return true;
}

void ToneStream::run() {
    setpriority(PRIO_PROCESS, 0, -10);  // best effort; ignored if not permitted
    while (!stopRequested_ && !disconnected_) {
        pollfd pfd{params_.fd, POLLOUT, 0};
        const int r = poll(&pfd, 1, 50);
        if (r < 0 && errno != EINTR) { lastErrno_ = errno; break; }
        if (r <= 0) continue;
        if (pfd.revents & (POLLERR | POLLHUP | POLLNVAL)) { disconnected_ = true; break; }
        for (;;) {
            usbdevfs_urb* done = nullptr;
            if (ioctl(params_.fd, USBDEVFS_REAPURBNDELAY, &done) < 0) {
                if (errno == ENODEV) disconnected_ = true;
                break;  // EAGAIN: nothing more completed right now
            }
            auto* slot = static_cast<Slot*>(done->usercontext);
            // If this was the only transfer left in the queue, the DAC had nothing to play for a moment.
            if (inFlight_.load() <= 1) ++starved_;
            slot->inFlight = false;
            --inFlight_;
            ++urbsDone_;
            for (int p = 0; p < done->number_of_packets; ++p) {
                if (done->iso_frame_desc[p].status != 0) ++packetErrors_;
                else ++packetsSent_;
            }
            if (done->status == -ENODEV || done->status == -ESHUTDOWN) { disconnected_ = true; break; }
            if (stopRequested_) continue;
            if (!submit(*slot)) { if (disconnected_) break; }
        }
    }
}

void ToneStream::drain() {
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

void ToneStream::fadeOut() {
    if (tone_ != nullptr) tone_->fadeOut();
}

std::string ToneStream::stats() const {
    char buf[320];
    std::snprintf(buf, sizeof buf,
                  "transfers=%llu packets_ok=%llu packet_errors=%llu late_refills=%llu submit_failures=%llu "
                  "speed=%s%s packets/s=%d samples/packet(max)=%d%s",
                  static_cast<unsigned long long>(urbsDone_.load()), static_cast<unsigned long long>(packetsSent_.load()),
                  static_cast<unsigned long long>(packetErrors_.load()), static_cast<unsigned long long>(starved_.load()),
                  static_cast<unsigned long long>(submitFailures_.load()), highSpeed_ ? "high" : "full",
                  speedKnown_ ? "" : " (assumed)", pps_, (params_.rate + pps_ - 1) / pps_,
                  disconnected_.load() ? " DEVICE-GONE" : "");
    return buf;
}

std::string ToneStream::stop() {
    stopRequested_ = true;
    if (thread_.joinable()) thread_.join();
    drain();
    const std::string result = stats();
    for (auto& slot : slots_) std::free(slot.urb);
    slots_.clear();
    delete clock_;
    delete tone_;
    clock_ = nullptr;
    tone_ = nullptr;
    return result;
}

ToneStream::~ToneStream() {
    if (thread_.joinable() || !slots_.empty()) stop();
}

}  // namespace aether
