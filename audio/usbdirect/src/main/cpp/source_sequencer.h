// Plays several sources one after another as one continuous stream. When the current source ends, the next one,
// already decoded and buffered, supplies the rest of the very same packet: no silence between tracks (gapless).
// It also carries skips (the queued source replaces the one being faded out) and keeps each finished source's
// final statistics so every track can be judged on its own.
#pragma once

#include <deque>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "frame_source.h"

namespace aether {

class SourceSequencer : public FrameSource {
public:
    SourceSequencer(std::unique_ptr<FrameSource> first, int frameBytes) : current_(std::move(first)), frameBytes_(frameBytes) {}

    int read(uint8_t* out, int frames) override {
        std::lock_guard<std::mutex> lock(mutex_);
        int got = current_->read(out, frames);
        while (got < frames && current_->finished() && next_) {
            finishedStats_.push_back(current_->stats() + " track_index=" + std::to_string(trackIndex_));
            retired_.push_back(std::move(current_));
            current_ = std::move(next_);
            ++trackIndex_;
            got += current_->read(out + static_cast<size_t>(got) * frameBytes_, frames - got);
        }
        return got;
    }

    bool finished() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        return current_->finished() && !next_;
    }

    void requestStop() override { with([](FrameSource& s) { s.requestStop(); }); }
    void setPaused(bool paused) override { with([paused](FrameSource& s) { s.setPaused(paused); }); }
    void seekTo(uint64_t frame) override { with([frame](FrameSource& s) { s.seekTo(frame); }); }

    std::string stats() const override {
        std::lock_guard<std::mutex> lock(mutex_);
        return current_->stats() + " track_index=" + std::to_string(trackIndex_) + " queued_next=" + (next_ ? "1" : "0");
    }

    // Queues the source that follows the current one. Replaces a source queued earlier.
    void queueNext(std::unique_ptr<FrameSource> next) {
        std::unique_ptr<FrameSource> replaced;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            replaced = std::move(next_);
            next_ = std::move(next);
        }
        // `replaced` is destroyed here, outside the lock: destroying a decoder waits for its thread.
    }

    void clearNext() { queueNext(nullptr); }

    bool hasNext() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return next_ != nullptr;
    }

    int trackIndex() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return trackIndex_;
    }

    // The final statistics of the oldest source that has ended, or "" when none. Also frees ended sources.
    std::string popFinished() {
        std::string result;
        std::vector<std::unique_ptr<FrameSource>> dead;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (!finishedStats_.empty()) { result = finishedStats_.front(); finishedStats_.pop_front(); }
            dead.swap(retired_);
        }
        return result;
    }

private:
    template <typename F>
    void with(F f) {
        std::lock_guard<std::mutex> lock(mutex_);
        f(*current_);
    }

    mutable std::mutex mutex_;
    std::unique_ptr<FrameSource> current_;
    std::unique_ptr<FrameSource> next_;
    std::vector<std::unique_ptr<FrameSource>> retired_;
    std::deque<std::string> finishedStats_;
    int frameBytes_;
    int trackIndex_ = 0;
};

}  // namespace aether
