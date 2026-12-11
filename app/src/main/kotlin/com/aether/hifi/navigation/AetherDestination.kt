package com.aether.hifi.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import com.aether.hifi.core.designsystem.AetherIcons

/**
 * The bottom bar holds four destinations. The full player is opened from the mini player and is not a tab.
 * Discover, Settings and Profile are reached from Home.
 */
enum class AetherDestination(val route: String, val label: String, val icon: ImageVector?) {
    Home("home", "Home", AetherIcons.Home),
    Library("library", "Library", AetherIcons.Library),
    Player("player", "Player", AetherIcons.Player),
    Lab("lab", "Audio Lab", AetherIcons.Lab),
    Dac("dac", "DAC Center", AetherIcons.Dac),
    Discover("discover", "Discover", null),
    Settings("settings", "Settings", AetherIcons.Settings),
    Profile("profile", "Profile", AetherIcons.Profile);

    companion object {
        val topLevel = listOf(Home, Library, Lab, Dac)
    }
}
