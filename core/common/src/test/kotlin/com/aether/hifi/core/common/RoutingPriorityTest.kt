package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class RoutingPriorityTest {
    @Test fun defaultOrderIsUsbInternalBluetooth() {
        assertEquals(
            listOf(AudioRouteType.UsbDac, AudioRouteType.Internal, AudioRouteType.Bluetooth),
            RoutingPriority.Default.order,
        )
    }

    @Test fun encodeDecodeRoundTrips() {
        val p = RoutingPriority(listOf(AudioRouteType.Bluetooth, AudioRouteType.UsbDac, AudioRouteType.Internal))
        assertEquals(p, RoutingPriority.decode(p.encode()))
    }

    @Test fun decodeFallsBackToDefaultOnBadInput() {
        assertEquals(RoutingPriority.Default, RoutingPriority.decode(null))
        assertEquals(RoutingPriority.Default, RoutingPriority.decode(""))
        assertEquals(RoutingPriority.Default, RoutingPriority.decode("usb,usb,bluetooth"))
        assertEquals(RoutingPriority.Default, RoutingPriority.decode("usb,nonsense"))
    }

    @Test fun moveUpAtTopAndMoveDownAtBottomAreNoOps() {
        val d = RoutingPriority.Default
        assertSame(d, d.moveUp(AudioRouteType.UsbDac))
        assertSame(d, d.moveDown(AudioRouteType.Bluetooth))
    }

    @Test fun moveSwapsNeighbours() {
        val moved = RoutingPriority.Default.moveDown(AudioRouteType.UsbDac)
        assertEquals(
            listOf(AudioRouteType.Internal, AudioRouteType.UsbDac, AudioRouteType.Bluetooth),
            moved.order,
        )
        assertEquals(RoutingPriority.Default, moved.moveUp(AudioRouteType.UsbDac))
    }

    @Test fun constructorRejectsDuplicatesAndMissing() {
        assertThrows(IllegalArgumentException::class.java) {
            RoutingPriority(listOf(AudioRouteType.UsbDac, AudioRouteType.UsbDac, AudioRouteType.Internal))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RoutingPriority(listOf(AudioRouteType.UsbDac))
        }
    }

    @Test fun sampleRateModeFallsBackToAutomatic() {
        assertEquals(SampleRateMode.Automatic, SampleRateMode.fromId(null))
        assertEquals(SampleRateMode.Automatic, SampleRateMode.fromId("??"))
        assertEquals(SampleRateMode.FollowSource, SampleRateMode.fromId("follow_source"))
    }
}
