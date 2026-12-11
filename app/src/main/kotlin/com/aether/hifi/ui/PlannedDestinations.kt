package com.aether.hifi.ui

import androidx.compose.runtime.Composable
import com.aether.hifi.core.common.FeatureStatus
import com.aether.hifi.core.designsystem.PlannedScreen

@Composable
fun LabScreen() = PlannedScreen(
    title = "Audio Lab",
    status = FeatureStatus.Planned,
    phase = "Phase 6",
    summary = "Spectrum, waveform, level meters and stereo analysis of the audio AETHER decodes.",
    howItWorks = listOf(
        "Analysis runs on its own thread so it cannot cause playback dropouts.",
        "Each meter says where in the signal chain it measures.",
    ),
    limits = listOf(
        "Measures the digital signal inside the app, not the analog output of your DAC.",
        "TIDAL streams may not be analyzable if the TIDAL player does not expose decoded audio.",
    ),
)

@Composable
fun DiscoverScreen(onBack: () -> Unit) = PlannedScreen(
    title = "Discover",
    status = FeatureStatus.PendingApiAccess,
    phase = "Phase 5",
    summary = "Browse and search the TIDAL catalog without leaving AETHER.",
    howItWorks = listOf(
        "Sign-in happens on TIDAL's own login page. AETHER never sees your password.",
        "Catalog and playback use TIDAL's official SDK and API only.",
        "Catalog quality labels are shown separately from the format actually played.",
    ),
    limits = listOf(
        "Needs TIDAL developer approval for this app.",
        "TIDAL's SDK documents only client-credentials sign-in as public, so user login depends on the access TIDAL grants.",
    ),
    onBack = onBack,
)

@Composable
fun ProfileScreen(onBack: () -> Unit) = PlannedScreen(
    title = "Profile",
    status = FeatureStatus.PendingApiAccess,
    phase = "Phase 5",
    summary = "Your TIDAL account and listening history once you sign in.",
    howItWorks = listOf(
        "Shows account details TIDAL provides to the app.",
        "Signing out removes stored tokens from this device.",
    ),
    limits = listOf(
        "Nothing to show until TIDAL access is available.",
    ),
    onBack = onBack,
)
