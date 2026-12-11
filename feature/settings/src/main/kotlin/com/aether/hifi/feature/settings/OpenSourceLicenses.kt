package com.aether.hifi.feature.settings

internal data class OpenSourceItem(val name: String, val license: String, val url: String)

/** Components that ship inside the app (and one that is used only to run tests). */
internal val openSourceItems = listOf(
    OpenSourceItem("AndroidX: Compose, Activity, Lifecycle, Navigation, Core, DataStore, Room, Palette", "Apache License 2.0", "developer.android.com/jetpack"),
    OpenSourceItem("AndroidX Media3: ExoPlayer and Session", "Apache License 2.0", "github.com/androidx/media"),
    OpenSourceItem("Guava (brought in by Media3)", "Apache License 2.0", "github.com/google/guava"),
    OpenSourceItem("Kotlin and kotlinx.coroutines", "Apache License 2.0", "kotlinlang.org"),
    OpenSourceItem("dr_flac by David Reid (FLAC decoder for direct USB playback)", "Public domain or MIT No Attribution", "github.com/mackron/dr_libs"),
    OpenSourceItem("JUnit 4 (tests only, not part of the app)", "Eclipse Public License 1.0", "junit.org"),
)

internal const val APACHE_NOTE =
    "Each component stays under its own license. The text of the Apache License 2.0 is at apache.org/licenses/LICENSE-2.0."
