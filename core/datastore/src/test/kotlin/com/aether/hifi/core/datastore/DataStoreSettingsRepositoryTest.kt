package com.aether.hifi.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.aether.hifi.core.common.AudioRouteType
import com.aether.hifi.core.common.RoutingPriority
import com.aether.hifi.core.common.SampleRateMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreSettingsRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun repo(scope: CoroutineScope) = DataStoreSettingsRepository(
        PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "test.preferences_pb") },
    )

    @Test fun defaultsWhenNothingStored() = runTest {
        val s = repo(backgroundScope).settings.first()
        assertFalse(s.onboardingCompleted)
        assertEquals(RoutingPriority.Default, s.routingPriority)
        assertEquals(SampleRateMode.Automatic, s.sampleRateMode)
    }

    @Test fun valuesPersistAndReadBack() = runTest {
        val r = repo(backgroundScope)
        val custom = RoutingPriority.Default.moveDown(AudioRouteType.UsbDac)
        r.setOnboardingCompleted(true)
        r.setRoutingPriority(custom)
        r.setSampleRateMode(SampleRateMode.FollowSource)
        val s = r.settings.first()
        assertTrue(s.onboardingCompleted)
        assertEquals(custom, s.routingPriority)
        assertEquals(SampleRateMode.FollowSource, s.sampleRateMode)
    }
}
