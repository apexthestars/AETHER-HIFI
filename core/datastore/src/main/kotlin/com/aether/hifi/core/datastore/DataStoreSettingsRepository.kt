package com.aether.hifi.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aether.hifi.core.common.AppSettings
import com.aether.hifi.core.common.RoutingPriority
import com.aether.hifi.core.common.SampleRateMode
import com.aether.hifi.core.common.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.aetherDataStore: DataStore<Preferences> by preferencesDataStore(name = "aether_settings")

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {

    override val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            AppSettings(
                onboardingCompleted = prefs[Keys.OnboardingCompleted] ?: false,
                routingPriority = RoutingPriority.decode(prefs[Keys.RoutingPriority]),
                sampleRateMode = SampleRateMode.fromId(prefs[Keys.SampleRateMode]),
            )
        }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        store.edit { it[Keys.OnboardingCompleted] = completed }
    }

    override suspend fun setRoutingPriority(priority: RoutingPriority) {
        store.edit { it[Keys.RoutingPriority] = priority.encode() }
    }

    override suspend fun setSampleRateMode(mode: SampleRateMode) {
        store.edit { it[Keys.SampleRateMode] = mode.id }
    }

    private object Keys {
        val OnboardingCompleted = booleanPreferencesKey("onboarding_completed")
        val RoutingPriority = stringPreferencesKey("routing_priority")
        val SampleRateMode = stringPreferencesKey("sample_rate_mode")
    }

    companion object {
        fun create(context: Context): SettingsRepository =
            DataStoreSettingsRepository(context.applicationContext.aetherDataStore)
    }
}
