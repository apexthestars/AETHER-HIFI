package com.aether.hifi.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aether.hifi.AppContainer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.aether.hifi.core.common.AppInfo
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherNavBar
import com.aether.hifi.core.designsystem.AetherNavItem
import com.aether.hifi.feature.dac.DacRoute
import com.aether.hifi.feature.library.LibraryRoute
import com.aether.hifi.feature.player.MiniPlayer
import com.aether.hifi.feature.player.PlayerRoute
import com.aether.hifi.feature.settings.SettingsRoute
import com.aether.hifi.ui.DiscoverScreen
import com.aether.hifi.ui.HomeScreen
import com.aether.hifi.ui.LabScreen
import com.aether.hifi.ui.ProfileScreen

private fun NavController.navigateTopLevel(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

private fun NavController.navigateSecondary(route: String) = navigate(route) { launchSingleTop = true }

@Composable
fun MainShell(container: AppContainer, appInfo: AppInfo) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val topLevel = AetherDestination.topLevel
    val selectedIndex = topLevel.indexOfFirst { it.route == route }
    val hasTrack by remember { container.playback.state.map { it.currentTrack != null }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = false)
    val navItems = remember { topLevel.map { AetherNavItem(it.label, requireNotNull(it.icon)) } }

    Scaffold(
        containerColor = AetherColors.Obsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (selectedIndex >= 0) {
                Column {
                    if (hasTrack) {
                        MiniPlayer(
                            playback = container.playback,
                            artwork = container.artwork,
                            onOpen = { nav.navigateSecondary(AetherDestination.Player.route) },
                        )
                    }
                    AetherNavBar(navItems, selectedIndex, onSelect = { nav.navigateTopLevel(topLevel[it].route) })
                }
            }
        },
    ) { padding ->
        // Without the bottom bar (secondary screens) the content must clear the system navigation bar itself.
        val insetModifier = if (selectedIndex >= 0) Modifier else Modifier.navigationBarsPadding()
        NavHost(
            navController = nav,
            startDestination = AetherDestination.Home.route,
            modifier = Modifier.padding(padding).then(insetModifier),
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(160)) },
        ) {
            composable(AetherDestination.Home.route) {
                val capabilities = remember { container.deviceCapabilityReader.read() }
                HomeScreen(
                    capabilities = capabilities,
                    onOpenDiscover = { nav.navigateSecondary(AetherDestination.Discover.route) },
                    onOpenSettings = { nav.navigateSecondary(AetherDestination.Settings.route) },
                    onOpenProfile = { nav.navigateSecondary(AetherDestination.Profile.route) },
                )
            }
            composable(AetherDestination.Library.route) { LibraryRoute(container.library, container.userLibrary, container.playback, container.artwork) }
            composable(AetherDestination.Player.route) {
                val capabilities = remember { container.deviceCapabilityReader.read() }
                PlayerRoute(
                    playback = container.playback,
                    artwork = container.artwork,
                    capabilities = capabilities,
                    user = container.userLibrary,
                    onBack = { nav.popBackStack() },
                    onOpenLibrary = {
                        nav.popBackStack()
                        nav.navigateTopLevel(AetherDestination.Library.route)
                    },
                )
            }
            composable(AetherDestination.Lab.route) { LabScreen() }
            composable(AetherDestination.Dac.route) { DacRoute(container.usb, nativeAvailable = container.nativeEngine.available, nativeDetail = container.nativeEngine.detail) }
            composable(AetherDestination.Discover.route) { DiscoverScreen(onBack = { nav.popBackStack() }) }
            composable(AetherDestination.Profile.route) { ProfileScreen(onBack = { nav.popBackStack() }) }
            composable(AetherDestination.Settings.route) {
                SettingsRoute(
                    settings = container.settings,
                    events = container.eventLog,
                    appInfo = appInfo,
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }
}
