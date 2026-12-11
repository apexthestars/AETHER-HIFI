package com.aether.hifi.audio.playback

import com.aether.hifi.core.common.OutputFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the playback service observed from the audio pipeline. Service and UI share one process,
 * so a process-wide holder is enough. Values are only ever set from real player callbacks.
 */
object PlaybackTelemetry {
    private val _output = MutableStateFlow<OutputFormat?>(null)
    private val _underruns = MutableStateFlow(0)
    private val _issue = MutableStateFlow<String?>(null)

    val output: StateFlow<OutputFormat?> = _output.asStateFlow()
    val underruns: StateFlow<Int> = _underruns.asStateFlow()
    val issue: StateFlow<String?> = _issue.asStateFlow()

    internal fun setOutput(format: OutputFormat) { _output.value = format }
    internal fun addUnderrun() { _underruns.value += 1 }
    internal fun setIssue(text: String?) { _issue.value = text }
    internal fun reset() { _output.value = null; _underruns.value = 0; _issue.value = null }
}
