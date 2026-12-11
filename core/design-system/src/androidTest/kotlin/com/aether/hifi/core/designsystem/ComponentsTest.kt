package com.aether.hifi.core.designsystem

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.aether.hifi.core.common.FeatureStatus
import org.junit.Rule
import org.junit.Test

class ComponentsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun dataRowShowsNotAvailableForNull() {
        rule.setContent { AetherTheme { DataRow("Output sample rate", null) } }
        rule.onNodeWithText("Not available").assertExists()
    }

    @Test fun dataRowShowsValue() {
        rule.setContent { AetherTheme { DataRow("Output sample rate", "48000 Hz") } }
        rule.onNodeWithText("48000 Hz").assertExists()
    }

    @Test fun statusChipShowsLabel() {
        rule.setContent { AetherTheme { StatusChip(FeatureStatus.PendingApiAccess) } }
        rule.onNodeWithText("Pending API access").assertExists()
    }
}
