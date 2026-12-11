package com.aether.hifi.audio.usbdirect

/** Result of the native build-chain self test. [detail] is what the C++ side reported, or why loading failed. */
data class NativeEngineStatus(val available: Boolean, val detail: String)

/**
 * Smoke test for the native toolchain. Loading never throws: if the library is missing the app keeps working
 * and the DAC Center shows the reason. Real USB code will live next to this later.
 */
object NativeProbe {
    private const val LIBRARY = "aether_usbdirect"

    private val loadError: String? = try {
        System.loadLibrary(LIBRARY)
        null
    } catch (e: UnsatisfiedLinkError) {
        e.message ?: "Library could not be loaded"
    } catch (e: SecurityException) {
        e.message ?: "Library loading was blocked"
    }

    private external fun nativeInfo(): String
    private external fun addInts(a: Int, b: Int): Int

    fun selfTest(): NativeEngineStatus {
        loadError?.let { return NativeEngineStatus(false, "Not loaded: $it") }
        return try {
            val sum = addInts(40, 2)
            if (sum != 42) {
                NativeEngineStatus(false, "Loaded, but the call returned $sum instead of 42")
            } else {
                NativeEngineStatus(true, nativeInfo())
            }
        } catch (e: UnsatisfiedLinkError) {
            NativeEngineStatus(false, "Loaded, but a function is missing: ${e.message}")
        }
    }
}
