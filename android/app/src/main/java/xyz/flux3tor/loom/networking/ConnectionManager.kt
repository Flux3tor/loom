package xyz.flux3tor.loom.networking

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import xyz.flux3tor.loom.models.Device
import java.net.InetSocketAddress
import java.net.Socket
import java.net.Proxy
import kotlin.coroutines.coroutineContext

class ConnectionManager {

    companion object {
        private const val TAG = "loom.connection"
        private const val TIMEOUT = 5000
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

                    val socket = Socket(Proxy.NO_PROXY)

                    socket.use {

                        device.network?.let { network ->
                            network.bindSocket(socket)

                            Log.d(
                                TAG,
                                "Socket bound to network $network"
                            )
                        }

                        socket.soTimeout = TIMEOUT
                        socket.tcpNoDelay = true

                        Log.d(
                            TAG,
                            "Connecting to $address:${device.port}"
                        )

                        socket.connect(
                            InetSocketAddress(
                                address,
                                device.port
                            ),
                            TIMEOUT
                        )

                        Log.d(
                            TAG,
                            "Connected from ${socket.localSocketAddress}"
                        )

                        val output = socket.getOutputStream()
                        val input = socket.getInputStream()

                        output.write(
                            "PING\n".toByteArray(Charsets.UTF_8)
                        )

                        output.flush()

                        Log.d(TAG, "Sent: PING")

                        val response = ByteArray(5)
                        var offset = 0

                        while (offset < response.size) {

                            coroutineContext.ensureActive()

                            val count = input.read(
                                response,
                                offset,
                                response.size - offset
                            )

                            if (count == -1) {
                                throw IllegalStateException(
                                    "Connection closed unexpectedly"
                                )
                            }

                            offset += count
                        }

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
                            "Received PONG in ${latency}ms"
                        )

                        return@withContext Result.success(
                            latency
                        )
                    }

                } catch (e: CancellationException) {
                    throw e

                } catch (e: Exception) {

                    lastError = e

                    Log.e(
                        TAG,
                        "Connection failed: $address",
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
