package xyz.flux3tor.loom.networking

import android.content.Context
import android.content.SharedPreferences
import java.util.*

/**
 * Represents the lifecycle of a single out-of-band pairing attempt.
 *
 * A pairing session is short-lived and expires if not confirmed. Cancellation
 * or expiry discards all transient state — no partial trust is ever persisted.
 */
class PairingSession(
    val id: UUID = UUID.randomUUID(),
    val peerName: String,
    val peerAddress: String?,
    val localFingerprint: String,
) {

    enum class Status {
        INITIATED,        // session created, awaiting peer contact
        AWAITING_CONFIRM, // fingerprints exchanged, awaiting OOB user confirmation
        CONFIRMED,        // user confirmed; peer fingerprint pinned
        CANCELLED,        // user cancelled before confirmation
        EXPIRED,          // session lifetime elapsed without confirmation
        FAILED,           // fingerprint mismatch or other error
    }

    companion object {
        /** How long a session lives before expiring (5 minutes). */
        val DEFAULT_LIFETIME_MS: Long = 5L * 60 * 1000
    }

    private val lock = Any()

    private var _status: Status = Status.INITIATED
    private var _peerFingerprint: String? = null
    private var _confirmedAt: Date? = null
    val createdAt: Date = Date()

    val status: Status
        get() = synchronized(lock) { _status }

    val peerFingerprint: String?
        get() = synchronized(lock) { _peerFingerprint }

    val confirmedAt: Date?
        get() = synchronized(lock) { _confirmedAt }

    val isExpired: Boolean
        get() {
            val aged = System.currentTimeMillis() - createdAt.time > DEFAULT_LIFETIME_MS
            val st = status
            return aged && (st == Status.INITIATED || st == Status.AWAITING_CONFIRM)
        }

    fun observedPeerFingerprint(fingerprint: String) {
        synchronized(lock) {
            if (_status != Status.INITIATED) return
            _peerFingerprint = fingerprint
            _status = Status.AWAITING_CONFIRM
        }
    }

    fun confirm() {
        synchronized(lock) {
            if (_status != Status.AWAITING_CONFIRM) return
            if (_peerFingerprint.isNullOrEmpty()) return
            _status = Status.CONFIRMED
            _confirmedAt = Date()
        }
    }

    fun cancel() {
        synchronized(lock) {
            if (_status == Status.INITIATED || _status == Status.AWAITING_CONFIRM) {
                _status = Status.CANCELLED
            }
        }
    }

    fun markFailed() {
        synchronized(lock) { _status = Status.FAILED }
    }
}

/**
 * Errors raised during pairing. Top-level objects (not nested) so they are
 * proper Throwable instances without the nested-Throwable compilation issue.
 */
object PairingErrorInvalidState :
    Exception("Pairing session is not in a confirmable state")

object PairingErrorInvalidFingerprint :
    Exception("Invalid peer fingerprint")

object PairingErrorAlreadyPaired : Exception("Device is already paired")

object PairingErrorNotPaired : Exception("Device is not paired")

object PairingErrorSessionNotFound : Exception("Pairing session not found")

object PairingErrorSessionExpired : Exception("Pairing session has expired")

object PairingErrorFingerprintMismatch :
    Exception("Peer fingerprint did not match expected value")

typealias PairingError = Exception

/**
 * A paired (trusted) device.
 */
data class PairedDevice(
    val fingerprint: String,
    val name: String,
)

/**
 * Source of truth for peer trust: the local fingerprint, the set of pinned
 * peer fingerprints, and operations to query / mutate them.
 *
 * [DeviceIdentity] implements this. A fake implementation can be injected in
 * unit tests without needing an Android [Context].
 */
interface TrustStore {
    val localFingerprint: String
    val trustedPeerFingerprints: Set<String>
    fun isTrusted(fingerprint: String): Boolean
    fun addTrustedPeer(fingerprint: String)
    fun removeTrustedPeer(fingerprint: String)
}

/**
 * Persistence for paired display names (fingerprint -> name). Trust itself
 * lives in [TrustStore]; this is only a human-readable label.
 */
interface PairedNamesStore {
    fun load(): Map<String, String>
    fun save(names: Map<String, String>)
}

/**
 * Orchestrates secure out-of-band device pairing.
 *
 * Pairing is the only path that adds a peer to the fail-closed trust store.
 * A pairing session is short-lived and must be explicitly confirmed by the
 * user comparing full SHA-256 fingerprints out of band. Cancellation or
 * expiry discards all transient state; no partial trust is ever persisted.
 *
 * PairingManager depends on injected [TrustStore] and [PairedNamesStore] so it
 * can be unit-tested without an Android [Context]. Use [get(context)] in
 * production to obtain the singleton backed by DeviceIdentity + SharedPreferences.
 */
class PairingManager internal constructor(
    private val trustStore: TrustStore,
    private val namesStore: PairedNamesStore,
) {

    companion object {
        @Volatile private var instance: PairingManager? = null

        fun get(context: Context): PairingManager {
            return instance ?: synchronized(PairingManager::class.java) {
                instance ?: PairingManager(
                    DeviceIdentity.get(context),
                    SharedPreferencesPairedNamesStore(context),
                ).also { instance = it }
            }
        }
    }

    private val lock = Any()

    private val sessions = mutableMapOf<UUID, PairingSession>()
    private val pairedNames = mutableMapOf<String, String>() // fingerprint -> name

    init {
        for ((k, v) in namesStore.load()) {
            pairedNames[Fingerprint.normalizeFingerprint(k)] = v
        }
    }

    // MARK: - Local identity

    val localFingerprint: String
        get() = trustStore.localFingerprint

    // MARK: - Paired devices

    val pairedDevices: List<PairedDevice>
        get() = synchronized(lock) {
            trustStore.trustedPeerFingerprints.map { fingerprint ->
                PairedDevice(
                    fingerprint = fingerprint,
                    name = pairedNames[fingerprint] ?: "Unknown device"
                )
            }.sortedBy { it.name }
        }

    fun isPaired(fingerprint: String): Boolean {
        val normalized = runCatching { Fingerprint.normalizeFingerprint(fingerprint) }
            .getOrDefault(fingerprint)
        return trustStore.isTrusted(normalized)
    }

    fun nameFor(fingerprint: String): String {
        val normalized = Fingerprint.normalizeFingerprint(fingerprint)
        return synchronized(lock) { pairedNames[normalized] ?: "Unknown device" }
    }

    /**
     * Permanently forget / revoke a paired device, removing its trust pin.
     */
    fun forget(fingerprint: String) {
        val normalized = Fingerprint.normalizeFingerprint(fingerprint)
        synchronized(lock) {
            trustStore.removeTrustedPeer(normalized)
            pairedNames.remove(normalized)
            namesStore.save(pairedNames.toMap())
        }
    }

    /**
     * Rename a paired device's human-readable display name.
     */
    fun rename(fingerprint: String, newName: String) {
        val normalized = Fingerprint.normalizeFingerprint(fingerprint)
        synchronized(lock) {
            if (!trustStore.isTrusted(normalized)) return
            pairedNames[normalized] = newName.trim().ifEmpty { "Unknown device" }
            namesStore.save(pairedNames.toMap())
        }
    }

    // MARK: - Pairing sessions

    /**
     * Begin a pairing attempt with a discovered peer.
     *
     * The caller displays [localFingerprint] to the user and collects the peer's
     * fingerprint for confirmation via [confirm].
     */
    fun beginPairing(peerName: String, peerAddress: String?): PairingSession {
        val session = PairingSession(
            peerName = peerName,
            peerAddress = peerAddress,
            localFingerprint = localFingerprint,
        )
        synchronized(lock) {
            sessions[session.id] = session
            expireStaleSessionsLocked()
        }
        return session
    }

    /**
     * Called during the TLS pairing handshake once the peer's certificate
     * fingerprint has been observed.
     */
    fun observePeerFingerprint(sessionId: UUID, fingerprint: String) {
        val normalized = Fingerprint.normalizeFingerprint(fingerprint)
        synchronized(lock) {
            val session = sessions[sessionId]
                ?: throw PairingErrorSessionNotFound
            if (session.isExpired) {
                session.markFailed()
                throw PairingErrorSessionExpired
            }
            // Only INITIATED sessions can transition to AWAITING_CONFIRM;
            // otherwise this is a no-op (e.g. already confirmed/cancelled).
            if (session.status == PairingSession.Status.INITIATED) {
                session.observedPeerFingerprint(normalized)
            }
        }
    }

    /**
     * User confirms out-of-band that the peer's displayed fingerprint matches
     * what they see locally. Pins the peer's fingerprint persistently.
     *
     * Fail-closed: the confirmed fingerprint must match what the peer actually
     * presented during the TLS handshake ([observePeerFingerprint]).
     */
    fun confirm(sessionId: UUID, peerFingerprint: String) {
        val normalized = Fingerprint.normalizeFingerprint(peerFingerprint)
        synchronized(lock) {
            val session = sessions[sessionId]
                ?: throw PairingErrorSessionNotFound
            if (session.isExpired) {
                session.markFailed()
                throw PairingErrorSessionExpired
            }
            if (session.status != PairingSession.Status.AWAITING_CONFIRM ||
                session.peerFingerprint == null
            ) {
                throw PairingErrorInvalidState
            }

            if (session.peerFingerprint != normalized) {
                session.markFailed()
                throw PairingErrorFingerprintMismatch
            }

            if (trustStore.isTrusted(normalized)) {
                throw PairingErrorAlreadyPaired
            }

            trustStore.addTrustedPeer(normalized)
            pairedNames[normalized] = session.peerName
            namesStore.save(pairedNames.toMap())
            session.confirm()
        }
    }

    fun cancel(sessionId: UUID) {
        synchronized(lock) {
            sessions[sessionId]?.cancel()
        }
    }

    /** Drop any sessions whose lifetime has elapsed without confirmation. */
    fun expireStaleSessions() {
        synchronized(lock) {
            expireStaleSessionsLocked()
        }
    }

    private fun expireStaleSessionsLocked() {
        val now = System.currentTimeMillis()
        for ((_, session) in sessions) {
            val aged = now - session.createdAt.time > PairingSession.DEFAULT_LIFETIME_MS
            val st = session.status
            if (aged && (st == PairingSession.Status.INITIATED ||
                         st == PairingSession.Status.AWAITING_CONFIRM)) {
                session.markFailed()
            }
        }
    }
}

/**
 * [PairedNamesStore] backed by SharedPreferences (production).
 */
private class SharedPreferencesPairedNamesStore(
    private val context: Context,
) : PairedNamesStore {

    private val prefs = context.getSharedPreferences(
        "xyz.flux3tor.loom.pairing",
        Context.MODE_PRIVATE
    )

    override fun load(): Map<String, String> {
        val json = prefs.getString("paired_names", null)
        if (json.isNullOrBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (entry in json.split(";")) {
            val parts = entry.split(":", limit = 2)
            if (parts.size == 2) {
                result[parts[0]] = parts[1]
            }
        }
        return result
    }

    override fun save(names: Map<String, String>) {
        val json = names.entries.joinToString(";") { "${it.key}:${it.value}" }
        prefs.edit().putString("paired_names", json).apply()
    }
}
