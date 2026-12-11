package com.aether.hifi.core.common

import kotlinx.coroutines.flow.Flow

data class AppInfo(val versionName: String, val buildType: String)

data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val routingPriority: RoutingPriority = RoutingPriority.Default,
    val sampleRateMode: SampleRateMode = SampleRateMode.Default,
)

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setRoutingPriority(priority: RoutingPriority)
    suspend fun setSampleRateMode(mode: SampleRateMode)
}

data class AppEvent(val id: Long, val timestampMs: Long, val category: String, val message: String)

/** Persistent, bounded log of things that really happened in the app. */
interface EventLog {
    suspend fun record(category: String, message: String)
    fun observeRecent(limit: Int): Flow<List<AppEvent>>
    suspend fun clear()
}
