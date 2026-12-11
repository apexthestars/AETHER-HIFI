#pragma once

#include "audio_core.h"
#include "frame_source.h"

namespace aether {

class ToneSource : public FrameSource {
public:
    ToneSource(int rate, int channels, int subslot, int bits, double levelDb)
        : gen_(rate, channels, subslot, bits, levelDb, 440.0) {}

    int read(uint8_t* out, int frames) override {
        gen_.render(out, frames);
        return frames;
    }
    bool finished() const override { return gen_.silent(); }
    void requestStop() override { gen_.fadeOut(); }

private:
    ToneGenerator gen_;
};

}  // namespace aether
