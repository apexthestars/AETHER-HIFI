package com.aether.hifi

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aether.hifi.core.common.AppInfo
import com.aether.hifi.feature.onboarding.OnboardingRoute
import com.aether.hifi.navigation.MainShell

@Composable
fun AetherApp(container: AppContainer, viewModel: MainViewModel) {
    val startup by viewModel.startup.collectAsStateWithLifecycle()
    val appInfo = remember { AppInfo(BuildConfig.VERSION_NAME, BuildConfig.BUILD_TYPE) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Crossfade(targetState = startup, animationSpec = tween(350), label = "startup") { state ->
            when (state) {
                StartupState.Loading -> Unit
                StartupState.Onboarding -> OnboardingRoute(onFinished = viewModel::completeOnboarding)
                StartupState.Ready -> MainShell(container = container, appInfo = appInfo)
            }
        }
    }
}
