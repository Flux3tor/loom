package xyz.flux3tor.loom

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.flux3tor.loom.models.Device

class DeviceTest {

    @Test
    fun isResolvedTrueForValidDevice() {
        assertTrue(Device("peer", "_loom._tcp.", listOf("127.0.0.1"), 8080).isResolved)
    }

    @Test
    fun isResolvedTrueForIPv6Address() {
        assertTrue(Device("peer", "_loom._tcp.", listOf("::1"), 8080).isResolved)
    }

    @Test
    fun isResolvedFalseForEmptyAddresses() {
        assertFalse(Device("peer", "_loom._tcp.", emptyList(), 8080).isResolved)
    }

    @Test
    fun isResolvedFalseForPortZero() {
        assertFalse(Device("peer", "_loom._tcp.", listOf("127.0.0.1"), 0).isResolved)
    }

    @Test
    fun isResolvedFalseForNegativePort() {
        assertFalse(Device("peer", "_loom._tcp.", listOf("127.0.0.1"), -1).isResolved)
    }

    @Test
    fun isResolvedFalseForPortOverMax() {
        assertFalse(Device("peer", "_loom._tcp.", listOf("127.0.0.1"), 70000).isResolved)
    }
}
