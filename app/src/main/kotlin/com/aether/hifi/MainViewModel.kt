package com.aether.hifi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.aether.hifi.core.common.EventLog
import com.aether.hifi.core.common.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StartupState { Loading, Onboarding, Ready }

class MainViewModel(
    private val settings: SettingsRepository,
    private val events: EventLog,
) : ViewModel() {

    val startup: StateFlow<StartupState> = settings.settings
        .map { if (it.onboardingCompleted) StartupState.Ready else StartupState.Onboarding }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StartupState.Loading)

    fun completeOnboarding() {
        viewModelScope.launch {
            settings.setOnboardingCompleted(true)
            events.record("onboarding", "Introduction completed")
        }
    }

    companion object {
        fun factory(container: AppContainer) = viewModelFactory {
            initializer { MainViewModel(container.settings, container.eventLog) }
        }
    }
}
