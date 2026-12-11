// Writes a WAV test signal: sine + pseudo-random noise + full-scale extremes, so every bit of every sample is exercised.
// usage: gen_wav <rate> <bits> <channels> <seconds> <out.wav>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <vector>

int main(int argc, char** argv) {
    if (argc < 6) return 2;
    const int rate = std::atoi(argv[1]), bits = std::atoi(argv[2]), ch = std::atoi(argv[3]);
    const double seconds = std::atof(argv[4]);
    const int bytes = bits / 8;
    const long long frames = static_cast<long long>(rate * seconds);
    const int64_t maxV = (int64_t{1} << (bits - 1)) - 1, minV = -(int64_t{1} << (bits - 1));
    std::vector<uint8_t> data;
    data.reserve(static_cast<size_t>(frames) * ch * bytes);
    uint64_t lcg = 12345;
    for (long long f = 0; f < frames; ++f) {
        for (int c = 0; c < ch; ++c) {
            lcg = lcg * 6364136223846793005ULL + 1442695040888963407ULL;
            const double noise = (static_cast<double>(lcg >> 40) / 16777216.0 - 0.5) * 0.02;
            double x = 0.7 * std::sin(2.0 * M_PI * 997.0 * f / rate + c) + noise;
            int64_t v = static_cast<int64_t>(std::llround(x * maxV));
            if (f == 10) v = maxV;           // extremes
            if (f == 11) v = minV;
            if (f % 50000 == 0) v = (c == 0) ? maxV : minV;
            if (v > maxV) v = maxV;
            if (v < minV) v = minV;
            for (int b = 0; b < bytes; ++b) data.push_back(static_cast<uint8_t>((static_cast<uint64_t>(v) >> (8 * b)) & 0xFF));
        }
    }
    FILE* out = std::fopen(argv[5], "wb");
    if (!out) return 3;
    auto w32 = [&](uint32_t v) { std::fwrite(&v, 4, 1, out); };
    auto w16 = [&](uint16_t v) { std::fwrite(&v, 2, 1, out); };
    std::fwrite("RIFF", 1, 4, out); w32(static_cast<uint32_t>(36 + data.size()));
    std::fwrite("WAVEfmt ", 1, 8, out); w32(16); w16(1); w16(static_cast<uint16_t>(ch)); w32(rate);
    w32(static_cast<uint32_t>(rate * ch * bytes)); w16(static_cast<uint16_t>(ch * bytes)); w16(static_cast<uint16_t>(bits));
    std::fwrite("data", 1, 4, out); w32(static_cast<uint32_t>(data.size()));
    std::fwrite(data.data(), 1, data.size(), out);
    std::fclose(out);
    return 0;
}
