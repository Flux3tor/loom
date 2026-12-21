package xyz.flux3tor.loom.networking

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
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.coroutineContext

class ConnectionManager {

    companion object {
        private const val TAG = "loom.connection"
        private const val TIMEOUT = 5000

        // Temporary development certificate fingerprint.
        private const val CERT_FINGERPRINT =
            "1A:F2:3A:14:D5:41:02:3C:5E:99:29:B7:59:2E:16:71:" +
                    "95:44:60:F3:0A:8C:5A:4B:6C:97:DF:1E:C6:EA:0E:D7"
    }

    private fun createSSLContext(): SSLContext {

        val expectedFingerprint = CERT_FINGERPRINT
            .replace(":", "")
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

        val trustManager = object : X509TrustManager {

            override fun getAcceptedIssuers():
                    Array<X509Certificate> = emptyArray()

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {
                throw CertificateException(
                    "Client certificates are not supported"
                )
            }

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?
            ) {

                val certificate = chain?.firstOrNull()
                    ?: throw CertificateException(
                        "Server certificate missing"
                    )

                certificate.checkValidity()

                val actualFingerprint =
                    MessageDigest.getInstance("SHA-256")
                        .digest(certificate.encoded)

                if (!MessageDigest.isEqual(
                        expectedFingerprint,
                        actualFingerprint
                    )
                ) {
                    throw CertificateException(
                        "Device certificate fingerprint mismatch"
                    )
                }

                Log.d(TAG, "Certificate fingerprint verified")
            }
        }

        return SSLContext.getInstance("TLS").apply {
            init(
                null,
                arrayOf<TrustManager>(trustManager),
                null
            )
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
}