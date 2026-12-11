package com.aether.hifi.audio.usbdirect

/**
 * Thin wrapper over the native isochronous sender. One handle is one running stream (test tone or FLAC file).
 * The caller must keep the UsbDeviceConnection (and so the usbfs file descriptor) open until [stop] returns.
 */
object DirectStream {
    // Touching NativeProbe loads the native library, so no native call below can run before it is loaded.
    private val libraryLoaded: Boolean = NativeProbe.selfTest().available

    /** The USB side of a stream: where the packets go. Feedback fields are 0 when the DAC has no feedback endpoint. */
    class Usb(
        val fileDescriptor: Int,
        val endpointAddress: Int,
        val maxPacketBytes: Int,
        val intervalExponent: Int,
        val uacVersion: Int,
        val rateHz: Int,
        val channels: Int,
        val subslotBytes: Int,
        val feedbackEndpoint: Int = 0,
        val feedbackMaxPacketBytes: Int = 0,
        val feedbackExponent: Int = 0,
    )

    sealed interface StartResult {
        data class Started(val handle: Long) : StartResult
        data class Failed(val reason: String) : StartResult
    }

    /** What the FLAC header says. */
    data class FlacHeader(val rateHz: Int, val channels: Int, val bits: Int, val totalFrames: Long, val md5Stored: Boolean)

    sealed interface OpenResult {
        data class Opened(val handle: Long, val header: FlacHeader) : OpenResult
        data class Failed(val reason: String) : OpenResult
    }

    private external fun nativeStartTone(
        fd: Int, endpoint: Int, maxPacket: Int, bInterval: Int, uacVersion: Int, rate: Int, channels: Int, subslot: Int,
        bits: Int, levelDb: Double, feedbackEndpoint: Int, feedbackMaxPacket: Int, feedbackExponent: Int,
    ): Long

    private external fun nativeFlacOpen(fd: Int): Long
    private external fun nativeFlacInfo(handle: Long): String
    private external fun nativeFlacClose(handle: Long)
    private external fun nativeStartFlac(
        fd: Int, endpoint: Int, maxPacket: Int, bInterval: Int, uacVersion: Int, rate: Int, channels: Int, subslot: Int,
        feedbackEndpoint: Int, feedbackMaxPacket: Int, feedbackExponent: Int, flacHandle: Long,
        reference: LongArray?, referenceMd5Matched: Boolean,
    ): Long

    private external fun nativePause(handle: Long, paused: Boolean)
    private external fun nativeSeek(handle: Long, frame: Long)
    private external fun nativeQueueNext(handle: Long, flacHandle: Long, reference: LongArray?, referenceMd5Matched: Boolean, startRamp: Boolean): Int
    private external fun nativeClearNext(handle: Long)
    private external fun nativePopFinished(handle: Long): String
    private external fun nativeVerifyFlac(fd: Int): LongArray?
    private external fun nativeResetDevice(fd: Int): Int

    private external fun nativeFadeOut(handle: Long)
    private external fun nativeStats(handle: Long): String
    private external fun nativeStop(handle: Long): String
    private external fun nativeLastError(): String

    private fun available(): Boolean = NativeProbe.selfTest().available

    fun startTone(usb: Usb, bits: Int, levelDb: Double): StartResult {
        if (!available()) return StartResult.Failed("The native library is not loaded.")
        return try {
            val handle = nativeStartTone(
                usb.fileDescriptor, usb.endpointAddress, usb.maxPacketBytes, usb.intervalExponent, usb.uacVersion, usb.rateHz,
                usb.channels, usb.subslotBytes, bits, levelDb, usb.feedbackEndpoint, usb.feedbackMaxPacketBytes, usb.feedbackExponent,
            )
            if (handle == 0L) StartResult.Failed(nativeLastError().ifBlank { "The native sender did not start." }) else StartResult.Started(handle)
        } catch (e: UnsatisfiedLinkError) {
            StartResult.Failed("Native function missing: ${e.message}")
        }
    }

    /**
     * Opens a FLAC file. [fd] is handed over: the native side closes it, also when opening fails, so the caller must
     * give it up with ParcelFileDescriptor.detachFd().
     */
    fun openFlac(fd: Int): OpenResult {
        if (!available()) return OpenResult.Failed("The native library is not loaded.")
        return try {
            val handle = nativeFlacOpen(fd)
            if (handle == 0L) return OpenResult.Failed(nativeLastError().ifBlank { "The file could not be opened as FLAC." })
            val info = parseStats(nativeFlacInfo(handle))
            OpenResult.Opened(
                handle,
                FlacHeader(
                    rateHz = info["rate"]?.toIntOrNull() ?: 0,
                    channels = info["channels"]?.toIntOrNull() ?: 0,
                    bits = info["bits"]?.toIntOrNull() ?: 0,
                    totalFrames = info["total_frames"]?.toLongOrNull() ?: 0L,
                    md5Stored = info["md5_stored"] == "1",
                ),
            )
        } catch (e: UnsatisfiedLinkError) {
            OpenResult.Failed("Native function missing: ${e.message}")
        }
    }

    /** Only for a handle from [openFlac] that was never given to [startFlac]. */
    fun closeFlac(handle: Long) = nativeFlacClose(handle)

    /** A full, silent check of a file made earlier. Playback compares every block it decodes with it. */
    class Reference(val chunks: LongArray)

    /**
     * Always consumes [flacHandle]: do not close or reuse it afterwards, whether this succeeds or not.
     * [reference] must come from a [verifyFlac] of the same file whose MD5 matched.
     */
    fun startFlac(usb: Usb, flacHandle: Long, reference: Reference? = null): StartResult = try {
        val handle = nativeStartFlac(
            usb.fileDescriptor, usb.endpointAddress, usb.maxPacketBytes, usb.intervalExponent, usb.uacVersion, usb.rateHz,
            usb.channels, usb.subslotBytes, usb.feedbackEndpoint, usb.feedbackMaxPacketBytes, usb.feedbackExponent, flacHandle,
            reference?.chunks, reference != null,
        )
        if (handle == 0L) StartResult.Failed(nativeLastError().ifBlank { "The native sender did not start." }) else StartResult.Started(handle)
    } catch (e: UnsatisfiedLinkError) {
        StartResult.Failed("Native function missing: ${e.message}")
    }

    enum class Md5 { Failed, Match, Mismatch, NotStored, Short }

    /** What a silent decode of a whole file found. [chunks] are hashes of the decoded samples, block by block. */
    class Verification(
        val md5: Md5,
        val decodedFrames: Long,
        val totalFrames: Long,
        val elapsedMs: Long,
        val rateHz: Int,
        val channels: Int,
        val bits: Int,
        val chunks: LongArray,
    )

    sealed interface VerifyResult {
        data class Done(val verification: Verification) : VerifyResult
        data class Failed(val reason: String) : VerifyResult
    }

    /**
     * Decodes a whole FLAC file with no sound and checks it against the MD5 stored in the file. [fd] is handed over:
     * the native side closes it, also on failure (use ParcelFileDescriptor.detachFd()). Blocking: call off the main thread.
     */
    fun verifyFlac(fd: Int): VerifyResult {
        if (!available()) return VerifyResult.Failed("The native library is not loaded.")
        return try {
            val raw = nativeVerifyFlac(fd) ?: return VerifyResult.Failed(nativeLastError().ifBlank { "The file could not be checked." })
            val md5 = when (raw[0].toInt()) {
                1 -> Md5.Match
                2 -> Md5.Mismatch
                3 -> Md5.NotStored
                4 -> Md5.Short
                else -> Md5.Failed
            }
            VerifyResult.Done(
                Verification(
                    md5 = md5, decodedFrames = raw[1], totalFrames = raw[2], elapsedMs = raw[3],
                    rateHz = raw[4].toInt(), channels = raw[5].toInt(), bits = raw[6].toInt(),
                    chunks = raw.copyOfRange(8, raw.size),
                ),
            )
        } catch (e: UnsatisfiedLinkError) {
            VerifyResult.Failed("Native function missing: ${e.message}")
        }
    }

    /** Resets the USB device like unplugging and replugging it. Returns 0, or the errno that refused. */
    fun resetDevice(fd: Int): Int = try { nativeResetDevice(fd) } catch (e: UnsatisfiedLinkError) { -1 }

    /** Pause keeps the stream running with silence so the DAC's clock stays steady; resume continues exactly where it stopped. */
    fun pause(handle: Long, paused: Boolean) = nativePause(handle, paused)

    /** Jumps to [frame] of the current file (rounded down to a 4096-frame block). */
    fun seek(handle: Long, frame: Long) = nativeSeek(handle, frame)

    /**
     * Queues a FLAC file to follow the one playing: gapless when the current track ends by itself, or as the target of
     * a skip when the current track is faded out. Always consumes [flacHandle]. Fails when the rate or channel count
     * differs from the running stream; the reason is in the result.
     */
    fun queueNext(handle: Long, flacHandle: Long, reference: Reference? = null, startRamp: Boolean = false): StartResult = try {
        if (nativeQueueNext(handle, flacHandle, reference?.chunks, reference != null, startRamp) == 1) StartResult.Started(handle)
        else StartResult.Failed(nativeLastError().ifBlank { "The next file could not be queued." })
    } catch (e: UnsatisfiedLinkError) {
        StartResult.Failed("Native function missing: ${e.message}")
    }

    fun clearNext(handle: Long) = nativeClearNext(handle)

    /** The final statistics of the oldest track that has finished since the last call, or null. Also frees ended tracks. */
    fun popFinished(handle: Long): Map<String, String>? = nativePopFinished(handle).takeIf { it.isNotBlank() }?.let(::parseStats)

    fun fadeOut(handle: Long) = nativeFadeOut(handle)

    fun stats(handle: Long): Map<String, String> = parseStats(nativeStats(handle))

    /** Stops the sender, frees it and returns the final statistics. The handle must not be used again. */
    fun stop(handle: Long): Map<String, String> = parseStats(nativeStop(handle))

    /** "a=1 b=two" to a map. Values never contain spaces. */
    fun parseStats(text: String): Map<String, String> =
        text.split(' ').mapNotNull { token ->
            val i = token.indexOf('=')
            if (i <= 0) null else token.substring(0, i) to token.substring(i + 1)
        }.toMap()
}
