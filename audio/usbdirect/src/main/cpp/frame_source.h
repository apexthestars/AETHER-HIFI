// Where the audio for the USB stream comes from.
#pragma once

#include <cstdint>
#include <string>

namespace aether {

class FrameSource {
public:
    virtual ~FrameSource() = default;

    // Writes up to `frames` frames, already packed into the DAC's sample slots, into `out`.
    // Returns how many frames were written. Fewer than asked means the source ran dry.
    virtual int read(uint8_t* out, int frames) = 0;

    // True when no more audio will ever come (end of file, or a finished fade-out).
    virtual bool finished() const { return false; }

    // Begin a short fade-out so a stop does not click.
    virtual void requestStop() {}

    // Pause keeps the stream running with silence (so the DAC's clock stays steady) and resumes exactly where it stopped.
    virtual void setPaused(bool) {}

    // Jump to a frame of the source. Sources that cannot seek ignore it.
    virtual void seekTo(uint64_t) {}

    // The next source starts with a very short fade-in (used after a skip, where the previous track was faded out).
    virtual void setStartRamp(bool) {}

    // Space separated key=value pairs.
    virtual std::string stats() const { return {}; }
};

}  // namespace aether
