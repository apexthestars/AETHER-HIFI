package com.aether.hifi.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.aether.hifi.core.common.AppEvent
import com.aether.hifi.core.common.AppSettings
import com.aether.hifi.core.common.AudioRouteType
import com.aether.hifi.core.common.EventLog
import com.aether.hifi.core.common.RoutingPriority
import com.aether.hifi.core.common.SampleRateMode
import com.aether.hifi.core.common.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings? = null,
    val events: List<AppEvent> = emptyList(),
)

class SettingsViewModel(
    private val settingsRepo: SettingsRepository,
    private val events: EventLog,
) : ViewModel() {

    val state: StateFlow<SettingsUiState> =
        combine(settingsRepo.settings, events.observeRecent(RECENT_LIMIT)) { s, e -> SettingsUiState(s, e) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun moveUp(type: AudioRouteType) = updatePriority { it.moveUp(type) }

    fun moveDown(type: AudioRouteType) = updatePriority { it.moveDown(type) }

    private fun updatePriority(transform: (RoutingPriority) -> RoutingPriority) {
        viewModelScope.launch {
            val current = settingsRepo.settings.first().routingPriority
            val next = transform(current)
            if (next != current) {
                settingsRepo.setRoutingPriority(next)
                events.record("settings", "Routing priority set to ${next.order.joinToString(" > ") { it.label }}")
            }
        }
    }

    fun setSampleRateMode(mode: SampleRateMode) {
        viewModelScope.launch {
            settingsRepo.setSampleRateMode(mode)
            events.record("settings", "Sample rate mode set to ${mode.label}")
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch {
            events.record("onboarding", "Introduction replayed")
            settingsRepo.setOnboardingCompleted(false)
        }
    }

    fun clearEvents() {
        viewModelScope.launch { events.clear() }
    }

    companion object {
        private const val RECENT_LIMIT = 60

        fun factory(settings: SettingsRepository, events: EventLog) = viewModelFactory {
            initializer { SettingsViewModel(settings, events) }
        }
    }
}
