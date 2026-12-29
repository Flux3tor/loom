package xyz.flux3tor.loom.networking

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import xyz.flux3tor.loom.models.Device
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import javax.net.ssl.SSLSocket
import kotlin.coroutines.coroutineContext

/**
 * Abstraction over sending a single protocol message to a peer. Implemented by
 * [ConnectionManager] in production and by fakes in tests.
 */
interface ClipboardSender {
    suspend fun sendMessage(device: Device, message: ProtocolMessage): Result<Unit>
}

class ConnectionManager(private val context: Context) : ClipboardSender {

    companion object {
        private const val TAG = "loom.connection"
        private const val TIMEOUT = 5000
        private const val MAX_SEND_ATTEMPTS = 3
        private const val SEND_BACKOFF_BASE_MS = 1000L
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun createSSLContext(): javax.net.ssl.SSLContext =
        DeviceIdentity.get(context).makeSSLContext()

    /**
     * Creates an SSLContext for bootstrapping a new pairing. It trusts only the
     * single [expectedPeerFingerprint] — narrow, non-permissive trust for the
     * pairing handshake.
     */
    private fun createPairingSSLContext(expectedPeerFingerprint: String): javax.net.ssl.SSLContext =
        DeviceIdentity.get(context).makePairingSSLContext(expectedPeerFingerprint)

    /**
     * Sends a single protocol message to a device over a fresh mutual-TLS connection.
     * Used for clipboard, notification, and other one-way data messages.
     */
    override suspend fun sendMessage(device: Device, message: ProtocolMessage): Result<Unit> =
        withContext(Dispatchers.IO) {

            if (!device.isResolved) {
                return@withContext Result.failure(
                    IllegalArgumentException("Device is not resolved")
                )
            }

            var lastError: Exception? = null

            val addresses = device.addresses.sortedBy {
                if (it.contains(":")) 1 else 0
            }

            for (address in addresses) {
                for (attempt in 1..MAX_SEND_ATTEMPTS) {
                    coroutineContext.ensureActive()

                    try {

                        val startTime = System.nanoTime()

                        Socket(Proxy.NO_PROXY).use { tcpSocket ->

                            device.network?.let { network ->
                                network.bindSocket(tcpSocket)
                            }

                            tcpSocket.soTimeout = TIMEOUT
                            tcpSocket.tcpNoDelay = true

                            tcpSocket.connect(
                                InetSocketAddress(address, device.port),
                                TIMEOUT
                            )

                            val sslContext = createSSLContext()

                            val sslSocket =
                                sslContext.socketFactory.createSocket(
                                    tcpSocket, address, device.port, true
                                ) as SSLSocket

                            sslSocket.use { tls ->

                                tls.useClientMode = true
                                tls.soTimeout = TIMEOUT

                                val allowedProtocols =
                                    setOf("TLSv1.2", "TLSv1.3")

                                tls.enabledProtocols =
                                    tls.supportedProtocols
                                        .filter { it in allowedProtocols }
                                        .toTypedArray()

                                tls.startHandshake()

                                ProtocolCodec.write(tls.outputStream, message)

                                // Read optional peer response (hello/ack) if any, then close.
                                try {
                                    val reply = ProtocolCodec.read(tls.inputStream)
                                    if (reply != null) {
                                        Log.d(TAG, "Received reply: ${reply::class.simpleName}")
                                    }
                                } catch (e: java.io.EOFException) {
                                    // Peer closed without replying — normal for one-way sends.
                                }

                                val latency = (System.nanoTime() - startTime) / 1_000_000
                                Log.d(TAG, "Sent ${message::class.simpleName} in ${latency}ms")

                                return@withContext Result.success(Unit)
                            }
                        }

                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        Log.e(TAG, "Send failed attempt $attempt/$MAX_SEND_ATTEMPTS: $address", e)
                        if (attempt < MAX_SEND_ATTEMPTS) {
                            delay(SEND_BACKOFF_BASE_MS * attempt)
                        }
                    }
                }
            }

            Result.failure(
                lastError ?: IllegalStateException("No reachable addresses")
            )
        }

    /**
     * Starts a background server listener that accepts incoming mutual-TLS connections
     * and dispatches received protocol messages to [onMessage]. Call once at app startup.
     */
    fun startServer(onMessage: (ProtocolMessage) -> Unit) {
        CoroutineScope(Dispatchers.IO + Job()).launch {
            val serverSocket = java.net.ServerSocket(0)
            val localPort = serverSocket.localPort
            Log.d(TAG, "Server listening on port $localPort")

            while (true) {
                try {
                    val client = serverSocket.accept()
                    client.use { socket ->
                        val sslContext = createSSLContext()
                        val sslSocket =
                            sslContext.socketFactory.createSocket(
                                socket,
                                socket.inetAddress.hostAddress,
                                socket.port,
                                false // server mode
                            ) as SSLSocket

                        sslSocket.use { tls ->
                            tls.useClientMode = false
                            tls.soTimeout = TIMEOUT

                            val allowedProtocols =
                                setOf("TLSv1.2", "TLSv1.3")

                            tls.enabledProtocols =
                                tls.supportedProtocols
                                    .filter { it in allowedProtocols }
                                    .toTypedArray()

                            tls.startHandshake()

                            Log.d(TAG, "Incoming TLS connection established")

                            // Continuously read messages from this peer.
                            while (true) {
                                try {
                                    val msg = ProtocolCodec.read(tls.inputStream)
                                    if (msg != null) {
                                        mainHandler.post {
                                            onMessage(msg)
                                        }
                                    } else {
                                        break
                                    }
                                } catch (e: java.io.EOFException) {
                                    break
                                } catch (e: Exception) {
                                    Log.e(TAG, "Read error from peer", e)
                                    break
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Server accept error", e)
                }
            }
        }
    }

    suspend fun ping(device: Device): Result<Long> =
        withContext(Dispatchers.IO) {

            if (!device.isResolved) {
                return@withContext Result.failure(
                    IllegalArgumentException(
                        "Device is not resolved"
                    )
                )
            }

            Log.d(TAG, "Target: ${device.name}")
            Log.d(TAG, "Network: ${device.network}")
            Log.d(TAG, "Addresses: ${device.addresses}")
            Log.d(TAG, "Port: ${device.port}")

            var lastError: Exception? = null

            val addresses = device.addresses.sortedBy {
                if (it.contains(":")) 1 else 0
            }

            for (address in addresses) {

                coroutineContext.ensureActive()

                try {

                    val startTime = System.nanoTime()

                    Socket(Proxy.NO_PROXY).use { tcpSocket ->

                        device.network?.let { network ->

                            network.bindSocket(tcpSocket)

                            Log.d(
                                TAG,
                                "Socket bound to network $network"
                            )
                        }

                        tcpSocket.soTimeout = TIMEOUT
                        tcpSocket.tcpNoDelay = true

                        Log.d(
                            TAG,
                            "Connecting to $address:${device.port}"
                        )

                        tcpSocket.connect(
                            InetSocketAddress(
                                address,
                                device.port
                            ),
                            TIMEOUT
                        )

                        Log.d(TAG, "TCP connected")

                        val sslContext = createSSLContext()

                        val sslSocket =
                            sslContext.socketFactory.createSocket(
                                tcpSocket,
                                address,
                                device.port,
                                true
                            ) as SSLSocket

                        sslSocket.use { tls ->

                            tls.useClientMode = true
                            tls.soTimeout = TIMEOUT

                            val allowedProtocols =
                                setOf("TLSv1.2", "TLSv1.3")

                            tls.enabledProtocols =
                                tls.supportedProtocols
                                    .filter {
                                        it in allowedProtocols
                                    }
                                    .toTypedArray()

                            Log.d(TAG, "Starting TLS handshake")

                            tls.startHandshake()

                            Log.d(
                                TAG,
                                "TLS established: ${tls.session.protocol}"
                            )

                            Log.d(
                                TAG,
                                "Cipher: ${tls.session.cipherSuite}"
                            )

                            coroutineContext.ensureActive()

                            val output = tls.getOutputStream()

                            output.write(
                                "PING\n".toByteArray(
                                    Charsets.UTF_8
                                )
                            )

                            output.flush()

                            Log.d(TAG, "Sent encrypted PING")

                            val response = ByteArray(5)

                            DataInputStream(
                                tls.getInputStream()
                            ).readFully(response)

                            val message = response.toString(
                                Charsets.UTF_8
                            )

                            if (message != "PONG\n") {
                                throw IllegalStateException(
                                    "Unexpected response: $message"
                                )
                            }

                            val latency =
                                (System.nanoTime() - startTime) /
                                        1_000_000

                            Log.d(
                                TAG,
                                "Received encrypted PONG in ${latency}ms"
                            )

                            return@withContext Result.success(
                                latency
                            )
                        }
                    }

                } catch (e: CancellationException) {

                    throw e

                } catch (e: Exception) {

                    lastError = e

                    Log.e(
                        TAG,
                        "Secure connection failed: $address",
                        e
                    )
                }
            }

            Result.failure(
                lastError ?: IllegalStateException(
                    "No reachable addresses"
                )
            )
        }

    /**
     * Bootstraps pairing with a device that is not yet trusted.
     *
     * Establishes a mutual-TLS connection whose trust manager accepts only the
     * single [expectedPeerFingerprint] — narrow, non-permissive trust for the
     * pairing handshake. Performs a [ProtocolMessage.Hello] exchange so both
     * sides complete capability negotiation. The peer's certificate fingerprint
     * has already been verified against [expectedPeerFingerprint] by the trust
     * manager, so no arbitrary certificate is accepted.
     *
     * After the user confirms the fingerprint out of band, the caller should
     * pin it via [PairingManager.confirm] so subsequent connections use the
     * ordinary fail-closed [makeSSLContext].
     */
    suspend fun pair(
        device: Device,
        expectedPeerFingerprint: String,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {

            if (!device.isResolved) {
                return@withContext Result.failure(
                    IllegalArgumentException("Device is not resolved")
                )
            }

            var lastError: Exception? = null

            val addresses = device.addresses.sortedBy {
                if (it.contains(":")) 1 else 0
            }

            for (address in addresses) {

                coroutineContext.ensureActive()

                try {

                    val startTime = System.nanoTime()

                    Socket(Proxy.NO_PROXY).use { tcpSocket ->

                        device.network?.let { network ->
                            network.bindSocket(tcpSocket)
                        }

                        tcpSocket.soTimeout = TIMEOUT
                        tcpSocket.tcpNoDelay = true

                        tcpSocket.connect(
                            InetSocketAddress(address, device.port),
                            TIMEOUT
                        )

                        val sslContext =
                            createPairingSSLContext(expectedPeerFingerprint)

                        val sslSocket =
                            sslContext.socketFactory.createSocket(
                                tcpSocket, address, device.port, true
                            ) as SSLSocket

                        sslSocket.use { tls ->

                            tls.useClientMode = true
                            tls.soTimeout = TIMEOUT

                            val allowedProtocols =
                                setOf("TLSv1.2", "TLSv1.3")

                            tls.enabledProtocols =
                                tls.supportedProtocols
                                    .filter { it in allowedProtocols }
                                    .toTypedArray()

                            tls.startHandshake()

                            Log.d(TAG, "Pairing TLS established")

                            ProtocolCodec.write(
                                tls.outputStream,
                                ProtocolMessage.Hello(
                                    name = device.name,
                                    capabilities = listOf("clipboard", "notification")
                                )
                            )

                            val peerMessage = ProtocolCodec.read(tls.inputStream)

                            if (peerMessage !is ProtocolMessage.Hello) {
                                throw IllegalStateException(
                                    "Expected hello during pairing, got $peerMessage"
                                )
                            }

                            Log.d(
                                TAG,
                                "Pairing hello exchange complete with ${peerMessage}"
                            )

                            val latency = (System.nanoTime() - startTime) / 1_000_000
                            Log.d(TAG, "Pairing completed in ${latency}ms")

                            return@withContext Result.success(Unit)
                        }
                    }

                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    Log.e(TAG, "Pairing failed: $address", e)
                }
            }

            Result.failure(
                lastError ?: IllegalStateException("No reachable addresses")
            )
        }
}
