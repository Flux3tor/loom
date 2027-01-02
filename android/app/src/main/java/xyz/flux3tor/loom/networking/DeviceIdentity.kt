package xyz.flux3tor.loom.networking

import android.content.Context
import android.content.SharedPreferences
import android.security.KeyPairGeneratorSpec
import android.util.Log
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.*
import javax.security.auth.x500.X500Principal
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Per-install device identity backed by the Android Keystore.
 *
 * Mirrors [DeviceIdentity] on macOS:
 *  - EC P-256 key generated and stored non-extractably in AndroidKeyStore.
 *  - Self-signed X.509 certificate; the device fingerprint is the lowercase-hex
 *    SHA-256 of the certificate's DER encoding (64 chars).
 *  - Peer fingerprints are pinned out of band during pairing and stored in
 *    SharedPreferences.
 *  - [makeSSLContext] returns an [SSLContext] that presents the local identity
 *    and fail-closes on any peer whose certificate fingerprint is not pinned.
 *
 * All mutable state is guarded by a monitor lock; persistence to
 * SharedPreferences happens on mutation.
 */
class DeviceIdentity private constructor(
    private val context: Context,
    private val keyStore: KeyStore,
    private val sharedPrefs: SharedPreferences
) : TrustStore {

    companion object {
        @Volatile private var instance: DeviceIdentity? = null

        fun get(context: Context): DeviceIdentity {
            return instance ?: synchronized(DeviceIdentity::class.java) {
                instance ?: create(context.applicationContext).also { instance = it }
            }
        }

        private fun create(context: Context): DeviceIdentity {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val prefs = context.getSharedPreferences(
                "xyz.flux3tor.loom.identity",
                Context.MODE_PRIVATE
            )
            return DeviceIdentity(context, keyStore, prefs)
        }
    }

    private val tag = "loom.identity"

    private val lock = Any()

    private val keyAlias = "xyz.flux3tor.loom.identity"
    private val peersKey = "xyz.flux3tor.loom.trustedPeers"

    private var _localFingerprint: String = ""
    private var _trustedPeers: MutableSet<String> = mutableSetOf()

    init {
        try {
            synchronized(lock) {
                ensureIdentityLocked()
                loadTrustedPeersLocked()
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to initialize device identity", e)
        }
    }

    override val localFingerprint: String
        get() = synchronized(lock) { _localFingerprint }

    override val trustedPeerFingerprints: Set<String>
        get() = synchronized(lock) { _trustedPeers.toSet() }

    override fun isTrusted(fingerprint: String): Boolean {
        val normalized = runCatching { Fingerprint.normalizeFingerprint(fingerprint) }
            .getOrDefault(fingerprint)
        return synchronized(lock) { _trustedPeers.contains(normalized) }
    }

    override fun addTrustedPeer(fingerprint: String) {
        val normalized = Fingerprint.normalizeFingerprint(fingerprint)
        synchronized(lock) {
            _trustedPeers.add(normalized)
        }
        persistTrustedPeers()
    }

    override fun removeTrustedPeer(fingerprint: String) {
        val normalized = Fingerprint.normalizeFingerprint(fingerprint)
        synchronized(lock) {
            _trustedPeers.remove(normalized)
        }
        persistTrustedPeers()
    }

    fun ensureIdentity() {
        synchronized(lock) { ensureIdentityLocked() }
    }

    fun reset() {
        synchronized(lock) {
            deleteIdentityFromKeychainLocked()
            _localFingerprint = ""
            ensureIdentityLocked()
        }
    }

    /**
     * Returns an [SSLContext] configured with the local device identity (for mutual TLS)
     * and a fail-closed trust manager that only allows peers whose certificate
     * fingerprint is pinned.
     */
    fun makeSSLContext(): SSLContext {
        synchronized(lock) {
            if (keyStore.getCertificate(keyAlias) == null) {
                throw IllegalStateException(
                    "Device identity not found; call ensureIdentity()"
                )
            }
        }

        val keyManagerFactory = KeyManagerFactory.getInstance(
            KeyManagerFactory.getDefaultAlgorithm()
        ).apply {
            init(keyStore, null)
        }

        return SSLContext.getInstance("TLS").apply {
            init(
                keyManagerFactory.keyManagers,
                arrayOf<TrustManager>(peerVerifyingTrustManager()),
                null
            )
        }
    }

    /**
     * Returns an [SSLContext] for bootstrapping a new pairing. It presents the local
     * identity (mutual TLS) and trusts only the single [expectedFingerprint] — no other
     * peer is accepted. This is narrow, time-bounded trust for the pairing handshake;
     * it is deliberately NOT permissive and does not accept arbitrary certificates.
     * Once the user confirms out of band, [addTrustedPeer] pins the fingerprint so that
     * subsequent connections use the ordinary fail-closed [makeSSLContext].
     */
    fun makePairingSSLContext(expectedFingerprint: String): SSLContext {
        if (keyStore.getCertificate(keyAlias) == null) {
            throw IllegalStateException("Device identity not found; call ensureIdentity()")
        }

        val expected = Fingerprint.normalizeFingerprint(expectedFingerprint)

        val keyManagerFactory = KeyManagerFactory.getInstance(
            KeyManagerFactory.getDefaultAlgorithm()
        ).apply {
            init(keyStore, null)
        }

        return SSLContext.getInstance("TLS").apply {
            init(
                keyManagerFactory.keyManagers,
                arrayOf<TrustManager>(singleFingerprintTrustManager(expected)),
                null
            )
        }
    }

    /**
     * Returns an [SSLContext] for pairing handshake initiation. It presents the local
     * identity and accepts any peer certificate, capturing the peer's fingerprint via
     * [onPeerFingerprint]. This is used when the peer's fingerprint is not known in
     * advance (QR-code pairing: the token authorizes the connection, not the fingerprint).
     * After the handshake completes and the token is verified by the peer, the captured
     * fingerprint is pinned via [addTrustedPeer].
     */
    fun makePairingInitiatorSSLContext(onPeerFingerprint: (String) -> Unit): SSLContext {
        if (keyStore.getCertificate(keyAlias) == null) {
            throw IllegalStateException("Device identity not found; call ensureIdentity()")
        }

        val keyManagerFactory = KeyManagerFactory.getInstance(
            KeyManagerFactory.getDefaultAlgorithm()
        ).apply {
            init(keyStore, null)
        }

        return SSLContext.getInstance("TLS").apply {
            init(
                keyManagerFactory.keyManagers,
                arrayOf<TrustManager>(acceptAnyPeerTrustManager(onPeerFingerprint)),
                null
            )
        }
    }

    // MARK: - Private

    private fun ensureIdentityLocked() {
        val existing = keyStore.getCertificate(keyAlias)
        if (existing != null) {
            _localFingerprint = fingerprintOf(existing as X509Certificate)
            return
        }
        generateIdentityLocked()
    }

    private fun generateIdentityLocked() {
        val start = Date()
        val end = Date(start.time + 10L * 365 * 24 * 60 * 60 * 1000) // 10 years

        val spec = KeyPairGeneratorSpec.Builder(context)
            .setAlias(keyAlias)
            .setSubject(X500Principal("CN=loom"))
            .setSerialNumber(BigInteger(128, SecureRandom()))
            .setStartDate(start)
            .setEndDate(end)
            .build()

        try {
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                initialize(spec)
                generateKeyPair()
            }
        } catch (e: Exception) {
            throw IllegalStateException("Key generation failed", e)
        }

        val certificate = keyStore.getCertificate(keyAlias)
            ?: throw IllegalStateException("Certificate creation failed")
        _localFingerprint = fingerprintOf(certificate as X509Certificate)
    }

    private fun deleteIdentityFromKeychainLocked() {
        try {
            keyStore.deleteEntry(keyAlias)
        } catch (e: Exception) {
            Log.w(tag, "Failed to delete existing identity from keystore", e)
        }
    }

    private fun loadTrustedPeersLocked() {
        val stored = sharedPrefs.getStringSet(peersKey, emptySet())
        _trustedPeers = (stored ?: emptySet()).toMutableSet()
    }

    private fun persistTrustedPeers() {
        val snapshot = synchronized(lock) { _trustedPeers.toSet() }
        sharedPrefs.edit().putStringSet(peersKey, snapshot).apply()
    }

    private fun fingerprintOf(certificate: X509Certificate): String {
        val der = certificate.encoded
            ?: throw IllegalStateException("Certificate has no encoded form")
        return MessageDigest.getInstance("SHA-256")
            .digest(der)
            .joinToString("") { "%02x".format(it) }
    }

    private fun peerVerifyingTrustManager(): X509TrustManager =
        object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                verifyPeer(chain)
            }

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                verifyPeer(chain)
            }

            private fun verifyPeer(chain: Array<out X509Certificate>?) {
                val certificate = chain?.firstOrNull()
                    ?: throw CertificateException("Peer certificate missing")
                certificate.checkValidity()

                val actual = MessageDigest.getInstance("SHA-256")
                    .digest(certificate.encoded)
                    .joinToString("") { "%02x".format(it) }

                if (!synchronized(lock) { _trustedPeers.contains(actual) }) {
                    throw CertificateException(
                        "Peer certificate fingerprint not pinned: $actual"
                    )
                }
                Log.d(tag, "Peer certificate fingerprint verified")
            }
        }

    private fun singleFingerprintTrustManager(expectedFingerprint: String): X509TrustManager =
        object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                verifyPeer(chain)
            }

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                verifyPeer(chain)
            }

            private fun verifyPeer(chain: Array<out X509Certificate>?) {
                val certificate = chain?.firstOrNull()
                    ?: throw CertificateException("Peer certificate missing")
                certificate.checkValidity()

                val actual = MessageDigest.getInstance("SHA-256")
                    .digest(certificate.encoded)
                    .joinToString("") { "%02x".format(it) }

                if (actual != expectedFingerprint) {
                    throw CertificateException(
                        "Pairing peer fingerprint not expected: $actual"
                    )
                }
                Log.d(tag, "Pairing peer fingerprint matched expected value")
            }
        }

    /**
     * Trust manager that accepts any peer certificate and reports its fingerprint via
     * [onPeerFingerprint]. Used only during QR-code pairing initiation where the
     * pairing token (not the fingerprint) authorizes the connection.
     */
    private fun acceptAnyPeerTrustManager(onPeerFingerprint: (String) -> Unit): X509TrustManager =
        object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                reportPeer(chain, onPeerFingerprint)
            }

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                reportPeer(chain, onPeerFingerprint)
            }

            private fun reportPeer(
                chain: Array<out X509Certificate>?,
                onPeerFingerprint: (String) -> Unit
            ) {
                val certificate = chain?.firstOrNull()
                    ?: throw CertificateException("Peer certificate missing")
                certificate.checkValidity()

                val actual = MessageDigest.getInstance("SHA-256")
                    .digest(certificate.encoded)
                    .joinToString("") { "%02x".format(it) }

                onPeerFingerprint(actual)
                Log.d(tag, "Accepted pairing peer certificate with fingerprint: $actual")
            }
        }
}
