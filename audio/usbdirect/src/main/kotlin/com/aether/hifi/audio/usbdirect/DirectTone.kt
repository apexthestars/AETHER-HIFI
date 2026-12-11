package com.aether.hifi.audio.usbdirect

/**
 * Thin wrapper over the native isochronous sender. One handle is one running tone.
 * The caller must keep the UsbDeviceConnection (and so the file descriptor) open until [stop] returns.
 */
object DirectTone {
    class Config(
        val fileDescriptor: Int,
        val endpointAddress: Int,
        val maxPacketBytes: Int,
        val intervalExponent: Int,
        val uacVersion: Int,
        val rateHz: Int,
        val channels: Int,
        val subslotBytes: Int,
        val bitResolution: Int,
        val levelDb: Double,
    )

    private external fun nativeStart(
        fd: Int, endpoint: Int, maxPacket: Int, bInterval: Int, uacVersion: Int,
        rate: Int, channels: Int, subslot: Int, bits: Int, levelDb: Double,
    ): Long

    private external fun nativeFadeOut(handle: Long)
    private external fun nativeStats(handle: Long): String
    private external fun nativeStop(handle: Long): String
    private external fun nativeLastError(): String

    /** Result of [start]: a running handle, or the reason it could not start. */
    sealed interface StartResult {
        data class Started(val handle: Long) : StartResult
        data class Failed(val reason: String) : StartResult
    }

    fun start(c: Config): StartResult {
        if (!NativeProbe.selfTest().available) return StartResult.Failed("The native library is not loaded.")
        return try {
            val handle = nativeStart(
                c.fileDescriptor, c.endpointAddress, c.maxPacketBytes, c.intervalExponent, c.uacVersion,
                c.rateHz, c.channels, c.subslotBytes, c.bitResolution, c.levelDb,
            )
            if (handle == 0L) StartResult.Failed(nativeLastError().ifBlank { "The native sender did not start." }) else StartResult.Started(handle)
        } catch (e: UnsatisfiedLinkError) {
            StartResult.Failed("Native function missing: ${e.message}")
        }
    }

    fun fadeOut(handle: Long) = nativeFadeOut(handle)

    fun stats(handle: Long): String = nativeStats(handle)

    /** Stops the sender, frees it and returns the final statistics. The handle must not be used again. */
    fun stop(handle: Long): String = nativeStop(handle)
}
