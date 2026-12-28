package xyz.flux3tor.loom.networking

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import xyz.flux3tor.loom.models.Device
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import javax.net.ssl.SSLSocket
import kotlin.coroutines.coroutineContext

class ConnectionManager(private val context: Context) {

    companion object {
        private const val TAG = "loom.connection"
        private const val TIMEOUT = 5000
    }

    private fun createSSLContext(): javax.net.ssl.SSLContext =
        DeviceIdentity.get(context).makeSSLContext()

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
}
