// Sends a sine tone to a USB Audio Class DAC through usbfs isochronous transfers.
// The caller (Kotlin) has already opened the device, claimed the streaming interface, selected the
// alternate setting and set the sample rate. This class only moves packets.
#pragma once

#include <atomic>
#include <cstdint>
#include <string>
#include <thread>
#include <vector>

#include "audio_core.h"

struct usbdevfs_urb;

namespace aether {

struct ToneParams {
    int fd = -1;          // usbfs file descriptor from UsbDeviceConnection (owned by Java, never closed here)
    int endpoint = 0;     // data endpoint address, direction bit clear (OUT)
    int maxPacket = 0;    // wMaxPacketSize in bytes
    int bInterval = 1;
    int uacVersion = 1;   // used only to guess the bus speed if the kernel will not tell us
    int rate = 48000;
    int channels = 2;
    int subslot = 2;      // bytes per sample slot
    int bits = 16;        // significant bits
    double levelDb = -45.0;
};

class ToneStream {
public:
    static ToneStream* start(const ToneParams& params, std::string& error);
    ~ToneStream();

    void fadeOut();
    std::string stats() const;
    // Stops the thread, cancels queued transfers, frees everything. Returns final statistics.
    std::string stop();

private:
    struct Slot {
        usbdevfs_urb* urb = nullptr;
        std::vector<uint8_t> buffer;
        bool inFlight = false;
    };

    explicit ToneStream(const ToneParams& p) : params_(p) {}
    bool setup(std::string& error);
    int fill(Slot& slot);
    bool submit(Slot& slot);
    void run();
    void drain();

    ToneParams params_;
    int pps_ = 1000;
    int packetsPerUrb_ = 8;
    int frameBytes_ = 4;
    bool highSpeed_ = false;
    bool speedKnown_ = false;
    int speedCode_ = -1;

    std::vector<Slot> slots_;
    PacketClock* clock_ = nullptr;
    ToneGenerator* tone_ = nullptr;
    std::thread thread_;
    std::atomic<bool> stopRequested_{false};
    std::atomic<bool> disconnected_{false};
    std::atomic<int> inFlight_{0};
    std::atomic<uint64_t> urbsDone_{0}, packetsSent_{0}, packetErrors_{0}, starved_{0}, submitFailures_{0};
    std::atomic<int> lastErrno_{0};
};

}  // namespace aether
