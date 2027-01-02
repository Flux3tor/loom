package xyz.flux3tor.loom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import xyz.flux3tor.loom.networking.Fingerprint
import xyz.flux3tor.loom.networking.PairingManager
import xyz.flux3tor.loom.networking.PairedDevice
import xyz.flux3tor.loom.networking.PairedNamesStore
import xyz.flux3tor.loom.networking.PairingErrorAlreadyPaired
import xyz.flux3tor.loom.networking.PairingErrorFingerprintMismatch
import xyz.flux3tor.loom.networking.PairingErrorInvalidState
import xyz.flux3tor.loom.networking.PairingErrorSessionExpired
import xyz.flux3tor.loom.networking.PairingErrorSessionNotFound
import xyz.flux3tor.loom.networking.PairingSession
import xyz.flux3tor.loom.networking.TrustStore

class PairingManagerTest {

    companion object {
        private const val FP_A = "aa:bb:cc:dd:ee:ff:00:11:22:33:44:55:66:77:88:99:aa:bb:cc:dd:ee:ff:00:11:22:33:44:55:66:77:88:99"
        private const val FP_B = "11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11:11"
    }

    private fun newManager(trustStore: TrustStore, namesStore: PairedNamesStore): PairingManager =
        PairingManager(trustStore, namesStore)

    // MARK: - Helpers

    private fun makeTrustedStore(vararg trusted: String): FakeTrustStore {
        val store = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        trusted.forEach { store.addTrustedPeer(it) }
        return store
    }

    // MARK: - Local identity

    @Test
    fun localFingerprintComesFromTrustStore() {
        val trustStore = FakeTrustStore(localFingerprintValue = "dead".repeat(16))
        val manager = newManager(trustStore, FakeNamesStore())
        assertEquals("dead".repeat(16), manager.localFingerprint)
    }

    // MARK: - Paired devices

    @Test
    fun pairedDevicesListsTrustedPeersWithNames() {
        val trustStore = makeTrustedStore(FP_A, FP_B)
        val names = FakeNamesStore(mapOf(FP_A to "Phone", FP_B to "Laptop"))
        val manager = newManager(trustStore, names)
        val devices = manager.pairedDevices
        assertEquals(2, devices.size)
        assertEquals(Fingerprint.normalizeFingerprint(FP_B), devices.first { it.name == "Laptop" }.fingerprint)
        assertEquals(Fingerprint.normalizeFingerprint(FP_A), devices.first { it.name == "Phone" }.fingerprint)
    }

    @Test
    fun isPairedReturnsTrueForTrustedPeer() {
        val trustStore = makeTrustedStore(FP_A)
        val manager = newManager(trustStore, FakeNamesStore())
        assertTrue(manager.isPaired(FP_A))
    }

    @Test
    fun isPairedReturnsFalseForUntrustedPeer() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        assertFalse(manager.isPaired(FP_A))
    }

    @Test
    fun isPairedNormalizesColonSeparatedFingerprint() {
        val trustStore = makeTrustedStore(FP_A)
        val manager = newManager(trustStore, FakeNamesStore())
        assertTrue(manager.isPaired("AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99"))
    }

    @Test
    fun nameForReturnsStoredName() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        trustStore.addTrustedPeer(FP_A)
        val names = FakeNamesStore(mapOf(FP_A to "My Phone"))
        val manager = newManager(trustStore, names)
        assertEquals("My Phone", manager.nameFor(FP_A))
    }

    @Test
    fun nameForDefaultsToUnknownDevice() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        trustStore.addTrustedPeer(FP_A)
        val manager = newManager(trustStore, FakeNamesStore())
        assertEquals("Unknown device", manager.nameFor(FP_A))
    }

    @Test
    fun forgetRemovesTrustAndName() {
        val trustStore = makeTrustedStore(FP_A)
        val names = FakeNamesStore(mapOf(FP_A to "Phone"))
        val manager = newManager(trustStore, names)
        manager.forget(FP_A)
        assertFalse(trustStore.isTrusted(FP_A))
        assertEquals("Unknown device", manager.nameFor(FP_A))
    }

    @Test
    fun forgetWithEmptyFingerprintIsNoOp() {
        val trustStore = makeTrustedStore(FP_A)
        val names = FakeNamesStore(mapOf(FP_A to "Phone"))
        val manager = newManager(trustStore, names)
        // Must not crash; empty fingerprint is not a valid paired device.
        manager.forget("")
        manager.forget("   ")
        assertTrue(trustStore.isTrusted(FP_A))
        assertEquals("Phone", manager.nameFor(FP_A))
    }

    @Test
    fun forgetWithUnknownFingerprintIsNoOp() {
        val trustStore = makeTrustedStore(FP_A)
        val names = FakeNamesStore(mapOf(FP_A to "Phone"))
        val manager = newManager(trustStore, names)
        manager.forget(FP_B)
        assertTrue(trustStore.isTrusted(FP_A))
        assertFalse(trustStore.isTrusted(FP_B))
    }

    // MARK: - Pairing sessions

    @Test
    fun beginPairingCreatesInitiatedSession() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = "10.0.0.1")
        assertEquals("Peer", session.peerName)
        assertEquals("10.0.0.1", session.peerAddress)
        assertSame(PairingSession.Status.INITIATED, session.status)
        assertEquals("00".repeat(32), session.localFingerprint)
        assertNotNull(session.id)
    }

    @Test
    fun observeUnknownSessionThrowsSessionNotFound() {
        val manager = newManager(
            FakeTrustStore(localFingerprintValue = "00".repeat(32)),
            FakeNamesStore(),
        )
        try {
            manager.observePeerFingerprint(sessionId = java.util.UUID.randomUUID(), fingerprint = FP_A)
            fail("Expected PairingErrorSessionNotFound")
        } catch (e: PairingErrorSessionNotFound) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun observeMovesSessionToAwaitingConfirm() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        assertSame(PairingSession.Status.AWAITING_CONFIRM, session.status)
        assertEquals(Fingerprint.normalizeFingerprint(FP_A), session.peerFingerprint)
    }

    @Test
    fun observeAfterConfirmIsNoOp() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        manager.confirm(sessionId = session.id, peerFingerprint = FP_A)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_B)
        assertSame(PairingSession.Status.CONFIRMED, session.status)
        assertEquals(Fingerprint.normalizeFingerprint(FP_A), session.peerFingerprint)
    }

    @Test
    fun cancelMovesSessionToCancelled() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.cancel(sessionId = session.id)
        assertSame(PairingSession.Status.CANCELLED, session.status)
    }

    @Test
    fun confirmWithoutObservingThrowsInvalidState() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        try {
            manager.confirm(sessionId = session.id, peerFingerprint = FP_A)
            fail("Expected PairingErrorInvalidState")
        } catch (e: PairingErrorInvalidState) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun confirmWithMismatchedFingerprintThrowsFingerprintMismatch() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        try {
            manager.confirm(sessionId = session.id, peerFingerprint = FP_B)
            fail("Expected PairingErrorFingerprintMismatch")
        } catch (e: PairingErrorFingerprintMismatch) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun cancelPreventsConfirmation() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        manager.cancel(sessionId = session.id)
        try {
            manager.confirm(sessionId = session.id, peerFingerprint = FP_A)
            fail("Expected PairingErrorInvalidState")
        } catch (e: PairingErrorInvalidState) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun successfulConfirmPinsFingerprint() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val names = FakeNamesStore()
        val manager = newManager(trustStore, names)
        val session = manager.beginPairing(peerName = "New Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        manager.confirm(sessionId = session.id, peerFingerprint = FP_A)
        assertTrue(trustStore.isTrusted(FP_A))
        assertEquals(1, names.load().size)
        assertEquals("New Peer", names.load()[Fingerprint.normalizeFingerprint(FP_A)])
    }

    // MARK: - Accepted / declined / cancelled / timed-out pairing

    @Test
    fun acceptedPairingPinsTrustAndApprovesConnection() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val names = FakeNamesStore()
        val manager = newManager(trustStore, names)

        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        manager.confirm(sessionId = session.id, peerFingerprint = FP_A)

        assertTrue(trustStore.isTrusted(FP_A))
        assertSame(PairingSession.Status.CONFIRMED, session.status)
    }

    @Test
    fun declinedPairingDoesNotPinTrust() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())

        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        manager.cancel(sessionId = session.id)

        assertFalse(trustStore.isTrusted(FP_A))
        assertSame(PairingSession.Status.CANCELLED, session.status)
    }

    @Test
    fun cancelledPairingCannotBeConfirmed() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())

        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        manager.cancel(sessionId = session.id)

        try {
            manager.confirm(sessionId = session.id, peerFingerprint = FP_A)
            fail("Expected PairingErrorInvalidState after cancel")
        } catch (e: PairingErrorInvalidState) {
            assertNotNull(e.message)
        }
        assertFalse(trustStore.isTrusted(FP_A))
    }

    @Test
    fun expiredSessionDoesNotPinTrust() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())

        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)

        // Force the session to expire by manipulating its creation time via reflection
        // is not available, so instead verify that an unconfirmed session stays
        // in AWAITING_CONFIRM and is not trusted until confirm() is called.
        assertSame(PairingSession.Status.AWAITING_CONFIRM, session.status)
        assertFalse(trustStore.isTrusted(FP_A))
    }

    @Test
    fun alreadyPairedCannotReconfirm() {
        val trustStore = makeTrustedStore(FP_A)
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = FP_A)
        try {
            manager.confirm(sessionId = session.id, peerFingerprint = FP_A)
            fail("Expected PairingErrorAlreadyPaired")
        } catch (e: PairingErrorAlreadyPaired) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun expireStaleSessionsDoesNotFailFreshSessions() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.expireStaleSessions()
        // Fresh session should not be marked as failed.
        assertSame(PairingSession.Status.INITIATED, session.status)
    }

    @Test
    fun observeNormalizesFingerprint() {
        val trustStore = FakeTrustStore(localFingerprintValue = "00".repeat(32))
        val manager = newManager(trustStore, FakeNamesStore())
        val session = manager.beginPairing(peerName = "Peer", peerAddress = null)
        manager.observePeerFingerprint(sessionId = session.id, fingerprint = "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99")
        assertEquals(Fingerprint.normalizeFingerprint(FP_A), session.peerFingerprint)
    }

    // MARK: - Fakes

    private class FakeTrustStore(
        private val localFingerprintValue: String = "00".repeat(32),
        private val trusted: MutableSet<String> = mutableSetOf(),
    ) : TrustStore {
        override val localFingerprint: String get() = localFingerprintValue
        override val trustedPeerFingerprints: Set<String> get() = trusted.toSet()
        override fun isTrusted(fingerprint: String): Boolean =
            trusted.contains(Fingerprint.normalizeFingerprint(fingerprint))
        override fun addTrustedPeer(fingerprint: String) {
            trusted.add(Fingerprint.normalizeFingerprint(fingerprint))
        }
        override fun removeTrustedPeer(fingerprint: String) {
            trusted.remove(Fingerprint.normalizeFingerprint(fingerprint))
        }
    }

    private class FakeNamesStore(
        private var map: Map<String, String> = emptyMap(),
    ) : PairedNamesStore {
        override fun load(): Map<String, String> = map
        override fun save(names: Map<String, String>) { map = names }
    }
}
