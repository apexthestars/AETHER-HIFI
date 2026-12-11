package com.aether.hifi

import android.app.Application
import com.aether.hifi.core.common.AppServices
import com.aether.hifi.core.common.EventLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AetherApplication : Application(), AppServices {
    lateinit var container: AppContainer
        private set

    override val eventLog: EventLog get() = container.eventLog

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch { container.eventLog.record("app", "Application started") }
    }
}
