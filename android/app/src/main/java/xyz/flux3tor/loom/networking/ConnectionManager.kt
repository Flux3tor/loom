package xyz.flux3tor.loom.networking

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import xyz.flux3tor.loom.models.Device
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket
import kotlin.coroutines.coroutineContext

interface ClipboardSender {
    suspend fun sendMessage(device: Device, message: ProtocolMessage): Result<Unit>
}

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data class Connecting(val deviceName: String) : ConnectionStatus
    data class AwaitingApproval(val deviceName: String) : ConnectionStatus
    data class Connected(val deviceName: String, val peerFingerprint: String, val device: Device) : ConnectionStatus
}

class ConnectionManager(context: Context) : ClipboardSender {
    private val context = context.applicationContext
    private val pairingManager by lazy { PairingManager.get(this.context) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val attemptMutex = Mutex()
    private val _connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private class Peer(val device: Device, val fingerprint: String, val socket: SSLSocket) {
        val writeLock = Any()
    }

    private var active: Peer? = null
    private var pending: Socket? = null
    private var attemptCancelled = false
    private var stopped = false
    private var onMessage: (ProtocolMessage) -> Unit = {}

    fun start(onMessage: (ProtocolMessage) -> Unit) {
        this.onMessage = onMessage
    }

    suspend fun pair(device: Device): Result<String> = establish(device, requestPairing = true)

    suspend fun reconnect(device: Device): Result<String> = establish(device, requestPairing = false)

    private suspend fun establish(device: Device, requestPairing: Boolean): Result<String> {
        if (!device.isResolved) return Result.failure(IllegalArgumentException("Device is not resolved"))
        if (requestPairing) attemptMutex.lock()
        else if (!attemptMutex.tryLock()) return Result.failure(IllegalStateException("A connection is already in progress"))
        try {
            synchronized(stateLock) {
                if (stopped) return Result.failure(IllegalStateException("Connection manager stopped"))
                if (active != null && !requestPairing) {
                    return Result.success(active!!.fingerprint)
                }
                if (active != null) return Result.failure(IllegalStateException("Forget or disconnect the current device first"))
                attemptCancelled = false
                _connectionStatus.value = ConnectionStatus.Connecting(device.name)
            }
            return withContext(Dispatchers.IO) {
                var lastError: Exception = IllegalStateException("No reachable addresses")
                val addresses = device.addresses.distinct().sortedBy { if (it.contains(":")) 0 else 1 }
                for (address in addresses) {
                    coroutineContext.ensureActive()
                    val tcp = Socket(Proxy.NO_PROXY)
                    var tls: SSLSocket? = null
                    var transferred = false
                    var newPin: String? = null
                    var approvalStage = false
                    try {
                        synchronized(stateLock) {
                            check(!attemptCancelled && !stopped) { "Pairing cancelled" }
                            pending = tcp
                        }
                        device.network?.bindSocket(tcp)
                        tcp.tcpNoDelay = true
                        tcp.keepAlive = true
                        tcp.soTimeout = 15_000
                        tcp.connect(InetSocketAddress(address, device.port), 5_000)
                        val identity = DeviceIdentity.get(context)
                        val ssl = if (requestPairing) identity.makePairingInitiatorSSLContext {} else identity.makeSSLContext()
                        val connection = ssl.socketFactory.createSocket(tcp, address, device.port, true) as SSLSocket
                        tls = connection
                        connection.useClientMode = true
                        connection.enabledProtocols = connection.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
                        connection.soTimeout = 15_000
                        connection.startHandshake()
                        val cert = connection.session.peerCertificates.firstOrNull() as? X509Certificate
                            ?: error("Peer did not present a certificate")
                        val fingerprint = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
                        val wasTrusted = pairingManager.isPaired(fingerprint)
                        check(requestPairing || wasTrusted) { "Peer is not paired" }
                        val capabilities = listOf("clipboard", "notification", "approval-v2") + if (requestPairing) listOf("pairing-request") else emptyList()
                        ProtocolCodec.write(connection.outputStream, ProtocolMessage.Hello(Build.MODEL.ifBlank { "Android" }, capabilities))
                        connection.outputStream.flush()
                        val hello = ProtocolCodec.read(connection.inputStream) as? ProtocolMessage.Hello
                            ?: error("Expected peer hello")
                        check("approval-v2" in hello.capabilities) { "Update loom on your Mac" }
                        approvalStage = true
                        synchronized(stateLock) {
                            check(!attemptCancelled && !stopped) { "Pairing cancelled" }
                            if (requestPairing) _connectionStatus.value = ConnectionStatus.AwaitingApproval(device.name)
                        }
                        connection.soTimeout = if (requestPairing) 90_000 else 15_000
                        when (ProtocolCodec.read(connection.inputStream)) {
                            ProtocolMessage.PairingAccepted -> Unit
                            ProtocolMessage.PairingDeclined -> error("Pairing declined on your Mac")
                            else -> error("Mac did not approve the pairing")
                        }
                        coroutineContext.ensureActive()
                        synchronized(stateLock) {
                            check(!attemptCancelled && !stopped) { "Pairing cancelled" }
                            if (wasTrusted) check(pairingManager.isPaired(fingerprint)) { "Device was forgotten" }
                            if (!wasTrusted) {
                                val session = pairingManager.beginPairing(device.name, null)
                                pairingManager.observePeerFingerprint(session.id, fingerprint)
                                pairingManager.confirm(session.id, fingerprint)
                                newPin = fingerprint
                            }
                        }
                        ProtocolCodec.write(connection.outputStream, ProtocolMessage.PairingCommit)
                        connection.outputStream.flush()
                        connection.soTimeout = 15_000
                        check(ProtocolCodec.read(connection.inputStream) == ProtocolMessage.PairingReady) { "Mac did not finish pairing" }
                        coroutineContext.ensureActive()
                        connection.soTimeout = 35_000
                        val peer = Peer(device.copy(peerFingerprint = fingerprint), fingerprint, connection)
                        synchronized(stateLock) {
                            check(!attemptCancelled && !stopped && pairingManager.isPaired(fingerprint))
                            pending = null
                            active = peer
                            _connectionStatus.value = ConnectionStatus.Connected(device.name, fingerprint, peer.device)
                            transferred = true
                        }
                        scope.launch { readPeer(peer) }
                        scope.launch { heartbeat(peer) }
                        Log.i("loom.connection", "Authenticated connection established")
                        return@withContext Result.success(fingerprint)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        Log.w("loom.connection", "Connection attempt failed: ${e.javaClass.simpleName}")
                        if (approvalStage || synchronized(stateLock) { attemptCancelled || stopped }) break
                    } finally {
                        if (!transferred) {
                            newPin?.let { pairingManager.forget(it) }
                            runCatching { tls?.close() }
                            runCatching { tcp.close() }
                            synchronized(stateLock) { if (pending === tcp) pending = null }
                        }
                    }
                }
                Result.failure(lastError)
            }
        } finally {
            synchronized(stateLock) {
                if (active == null) _connectionStatus.value = ConnectionStatus.Disconnected
            }
            attemptMutex.unlock()
        }
    }

    fun cancelPending() {
        val socket = synchronized(stateLock) {
            attemptCancelled = true
            pending.also { pending = null }
        }
        runCatching { socket?.close() }
    }

    fun disconnect(fingerprint: String) {
        val peer = synchronized(stateLock) { active?.takeIf { it.fingerprint == fingerprint } }
        if (peer != null) drop(peer)
    }

    fun stop() {
        synchronized(stateLock) { stopped = true }
        cancelPending()
        synchronized(stateLock) { active }?.let { drop(it) }
        scope.cancel()
    }

    override suspend fun sendMessage(device: Device, message: ProtocolMessage): Result<Unit> =
        withContext(Dispatchers.IO) {
            val peer = synchronized(stateLock) {
                active?.takeIf { it.fingerprint == device.peerFingerprint }
            } ?: return@withContext Result.failure(IllegalStateException("No approved connection"))
            try {
                write(peer, message)
                Result.success(Unit)
            } catch (e: Exception) {
                drop(peer)
                Result.failure(e)
            }
        }

    private fun write(peer: Peer, message: ProtocolMessage) {
        synchronized(peer.writeLock) {
            check(synchronized(stateLock) { active === peer } && pairingManager.isPaired(peer.fingerprint))
            ProtocolCodec.write(peer.socket.outputStream, message)
            peer.socket.outputStream.flush()
        }
    }

    private fun drop(peer: Peer) {
        synchronized(stateLock) {
            if (active === peer) {
                active = null
                _connectionStatus.value = ConnectionStatus.Disconnected
            }
        }
        runCatching { peer.socket.close() }
    }

    private suspend fun readPeer(peer: Peer) {
        try {
            while (true) {
                coroutineContext.ensureActive()
                val message = ProtocolCodec.read(peer.socket.inputStream) ?: break
                if (!pairingManager.isPaired(peer.fingerprint)) break
                when (message) {
                    ProtocolMessage.Ping -> write(peer, ProtocolMessage.Pong)
                    ProtocolMessage.Pong -> Unit
                    is ProtocolMessage.Clipboard, is ProtocolMessage.Notification, is ProtocolMessage.NotificationRemoved ->
                        mainHandler.post {
                            if (synchronized(stateLock) { active === peer } && pairingManager.isPaired(peer.fingerprint)) onMessage(message)
                        }
                    else -> break
                }
            }
        } catch (e: Exception) {
            Log.i("loom.connection", "Connection ended: ${e.javaClass.simpleName}")
        } finally {
            drop(peer)
        }
    }

    private suspend fun heartbeat(peer: Peer) {
        try {
            while (synchronized(stateLock) { active === peer }) {
                delay(10_000)
                write(peer, ProtocolMessage.Ping)
            }
        } catch (e: Exception) {
            drop(peer)
        }
    }
}
