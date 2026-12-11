package com.aether.hifi.core.common

enum class BitPerfectStatus(val label: String) {
    Verified("Bit-perfect verified"),
    NotVerified("Bit-perfect not verified"),
    DspActive("DSP processing active"),
    ResamplingDetected("Resampling detected"),
    OutputFormatChanged("Output format changed"),
    UnsupportedOutput("Unsupported output"),
    Unknown("Unknown"),
}

data class BitPerfectAssessment(val status: BitPerfectStatus, val reason: String)

/**
 * Honest assessment from what is actually known. [BitPerfectStatus.Verified] is never returned on the
 * shared-mixer path: proving untouched samples needs a direct path (USB) and evidence, which arrives later.
 */
fun assessBitPerfect(source: Track?, output: OutputFormat?, dspActive: Boolean = false): BitPerfectAssessment {
    if (source == null) return BitPerfectAssessment(BitPerfectStatus.Unknown, "Nothing is playing.")
    if (output == null) return BitPerfectAssessment(BitPerfectStatus.Unknown, "The audio output has not reported a format yet.")
    if (dspActive) {
        return BitPerfectAssessment(BitPerfectStatus.DspActive, "A DSP stage is changing the samples.")
    }
    val srcRate = source.sampleRateHz
    if (srcRate != null && srcRate != output.sampleRateHz) {
        return BitPerfectAssessment(
            BitPerfectStatus.ResamplingDetected,
            "The file is ${formatSampleRate(srcRate)} but the output was opened at ${formatSampleRate(output.sampleRateHz)}.",
        )
    }
    val srcDepth = source.bitDepth
    val outDepth = output.bitDepth
    if (!output.isFloat && srcDepth != null && outDepth != null && outDepth < srcDepth) {
        return BitPerfectAssessment(
            BitPerfectStatus.OutputFormatChanged,
            "The file is $srcDepth-bit but the decoder output is $outDepth-bit, so sample data was reduced.",
        )
    }
    val notes = buildList {
        add("Audio goes through Android's shared mixer, which can resample or change volume. AETHER cannot prove the data is untouched on this path.")
        if (output.isFloat) add("Output is 32-bit float, a different format from the file's integer samples.")
        if (!source.isLossless) add("The source is lossy, so there are no original samples to preserve.")
    }
    return BitPerfectAssessment(BitPerfectStatus.NotVerified, notes.joinToString(" "))
}
