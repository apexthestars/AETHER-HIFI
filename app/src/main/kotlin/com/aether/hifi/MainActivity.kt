package com.aether.hifi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.aether.hifi.core.designsystem.AetherTheme

class MainActivity : ComponentActivity() {

    private val container get() = (application as AetherApplication).container
    private val viewModel: MainViewModel by viewModels { MainViewModel.factory(container) }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the splash up until we know whether to show onboarding or the app.
        container.playback // connect to the playback service on the main thread
        splash.setKeepOnScreenCondition { viewModel.startup.value == StartupState.Loading }

        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(transparent),
            navigationBarStyle = SystemBarStyle.dark(transparent),
        )
        setContent {
            AetherTheme { AetherApp(container = container, viewModel = viewModel) }
        }
    }
}
