package com.aether.hifi.core.common

enum class AudioRouteType(val id: String, val label: String) {
    UsbDac("usb", "USB DAC"),
    Internal("internal", "Internal output"),
    Bluetooth("bluetooth", "Bluetooth");

    companion object {
        fun fromId(id: String): AudioRouteType? = entries.firstOrNull { it.id == id }
    }
}

/** A complete ordering of all route types. Invalid orderings are rejected at construction. */
data class RoutingPriority(val order: List<AudioRouteType>) {
    init {
        require(order.size == AudioRouteType.entries.size && order.toSet().size == order.size) {
            "Routing priority must list every route exactly once: $order"
        }
    }

    fun encode(): String = order.joinToString(",") { it.id }

    fun moveUp(type: AudioRouteType): RoutingPriority {
        val i = order.indexOf(type)
        if (i <= 0) return this
        return RoutingPriority(order.toMutableList().apply { removeAt(i); add(i - 1, type) })
    }

    fun moveDown(type: AudioRouteType): RoutingPriority {
        val i = order.indexOf(type)
        if (i < 0 || i >= order.lastIndex) return this
        return RoutingPriority(order.toMutableList().apply { removeAt(i); add(i + 1, type) })
    }

    companion object {
        val Default = RoutingPriority(
            listOf(AudioRouteType.UsbDac, AudioRouteType.Internal, AudioRouteType.Bluetooth),
        )

        /** Tolerant parser: anything malformed or incomplete falls back to [Default]. */
        fun decode(raw: String?): RoutingPriority {
            if (raw.isNullOrBlank()) return Default
            val parsed = raw.split(',').mapNotNull { AudioRouteType.fromId(it.trim()) }.distinct()
            return if (parsed.size == AudioRouteType.entries.size) RoutingPriority(parsed) else Default
        }
    }
}

enum class SampleRateMode(val id: String, val label: String, val description: String) {
    Automatic("automatic", "Automatic", "Chosen from what the output reports."),
    FollowSource("follow_source", "Follow source", "Use each track's own rate when the output accepts it."),
    FixedSampleRate("fixed", "Fixed sample rate", "Always use one rate. The rate picker arrives with the audio engine."),
    DeviceNativeRate("device_native", "Device native rate", "Use the rate Android's mixer reports."),
    HighestSupportedRate("highest", "Highest supported", "Use the highest rate the output reports. Lower-rate tracks get resampled.");

    companion object {
        val Default = Automatic
        fun fromId(id: String?): SampleRateMode = entries.firstOrNull { it.id == id } ?: Default
    }
}
