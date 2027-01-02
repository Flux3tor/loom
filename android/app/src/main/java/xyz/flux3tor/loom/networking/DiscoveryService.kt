package xyz.flux3tor.loom.networking

import android.content.Context
import android.net.nsd.DiscoveryRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import xyz.flux3tor.loom.models.Device

class DiscoveryService(context: Context) {

    companion object {
        private const val TAG = "loom.discovery"
        private const val SERVICE_TYPE = "_loom._tcp."
    }

    private val appContext = context.applicationContext

    private val nsdManager =
        appContext.getSystemService(
            Context.NSD_SERVICE
        ) as NsdManager

    private val handler = Handler(Looper.getMainLooper())

    private val _devices =
        MutableStateFlow<List<Device>>(emptyList())

    val devices = _devices.asStateFlow()

    private val _status = MutableStateFlow("Idle")

    val status = _status.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null

    private val callbacks =
        mutableMapOf<String, NsdManager.ServiceInfoCallback>()

    private val pendingServices = ArrayDeque<NsdServiceInfo>()

    private var resolving = false

    fun start(manual: Boolean = false) {

        if (listener != null) return

        if (!manual && callbacks.isNotEmpty()) return
        _devices.value = emptyList()
        _status.value = "Starting discovery..."

        val discoveryListener =
            object : NsdManager.DiscoveryListener {

                override fun onDiscoveryStarted(
                    serviceType: String
                ) {
                    handler.post {
                        if (listener === this) {
                            _status.value =
                                "Searching for devices..."
                        }
                    }

                    Log.d(TAG, "Discovery started")
                }

                override fun onServiceFound(
                    service: NsdServiceInfo
                ) {
                    handler.post {

                        if (listener !== this) return@post

                        Log.d(
                            TAG,
                            "Found: ${service.serviceName}"
                        )

                        val device = Device(
                            name = service.serviceName,
                            serviceType = service.serviceType,
                            network = if (
                                Build.VERSION.SDK_INT >= 33
                            ) {
                                service.network
                            } else {
                                null
                            }
                        )

                        updateDevice(device)

                        resolve(service)
                    }
                }

                override fun onServiceLost(
                    service: NsdServiceInfo
                ) {
                    handler.post {

                        if (listener !== this) return@post

                        Log.d(
                            TAG,
                            "Lost: ${service.serviceName}"
                        )

                        removeDevice(service.serviceName)
                    }
                }

                override fun onDiscoveryStopped(
                    serviceType: String
                ) {
                    handler.post {

                        if (listener === this) {
                            listener = null

                            _status.value = when {
                                _devices.value.any {
                                    it.isResolved
                                } -> "Nearby devices"

                                _devices.value.isNotEmpty() ->
                                    "Resolving device..."

                                else ->
                                    "No device selected"
                            }
                        }
                    }

                    Log.d(TAG, "Discovery stopped")
                }

                override fun onStartDiscoveryFailed(
                    serviceType: String,
                    errorCode: Int
                ) {
                    handler.post {

                        if (listener === this) {
                            listener = null

                            _status.value =
                                "Discovery failed ($errorCode)"
                        }
                    }

                    Log.e(
                        TAG,
                        "Discovery failed: $errorCode"
                    )
                }

                override fun onStopDiscoveryFailed(
                    serviceType: String,
                    errorCode: Int
                ) {
                    Log.e(
                        TAG,
                        "Stop failed: $errorCode"
                    )
                }
            }

        listener = discoveryListener

        try {

            if (Build.VERSION.SDK_INT >= 37) {

                Log.d(TAG, if (manual) "Starting device picker" else "Discovering approved devices")

                val request = DiscoveryRequest
                    .Builder("_loom._tcp")
                    .setFlags(
                        if (manual) DiscoveryRequest.FLAG_SHOW_PICKER
                        else DiscoveryRequest.FLAG_USER_APPROVED_ONLY
                    )
                    .build()

                nsdManager.discoverServices(
                    request,
                    appContext.mainExecutor,
                    discoveryListener
                )

            } else {

                Log.d(
                    TAG,
                    "Starting standard NSD discovery"
                )

                nsdManager.discoverServices(
                    SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD,
                    discoveryListener
                )
            }

        } catch (e: Exception) {

            listener = null

            _status.value =
                e.message ?: "Discovery unavailable"

            Log.e(TAG, "Discovery error", e)
        }
    }

    private fun resolve(service: NsdServiceInfo) {

        if (Build.VERSION.SDK_INT >= 34) {

            resolveModern(service)

        } else {

            pendingServices.addLast(service)

            resolveNext()
        }
    }

    @android.annotation.TargetApi(34)
    private fun resolveModern(service: NsdServiceInfo) {

        val name = service.serviceName

        if (callbacks.containsKey(name)) return

        val callback =
            object : NsdManager.ServiceInfoCallback {

                override fun onServiceInfoCallbackRegistrationFailed(
                    errorCode: Int
                ) {

                    if (callbacks[name] !== this) return

                    callbacks.remove(name)

                    _status.value =
                        "Resolution failed ($errorCode)"

                    Log.e(
                        TAG,
                        "Resolution failed: $name ($errorCode)"
                    )
                }

                override fun onServiceUpdated(
                    serviceInfo: NsdServiceInfo
                ) {

                    if (callbacks[name] !== this) return

                    val addresses = serviceInfo.hostAddresses
                        .mapNotNull { it.hostAddress }
                        .distinct()

                    val device = Device(
                        name = serviceInfo.serviceName,
                        serviceType = serviceInfo.serviceType,
                        addresses = addresses,
                        port = serviceInfo.port,
                        network = serviceInfo.network
                            ?: service.network
                    )

                    updateDevice(device)

                    Log.d(
                        TAG,
                        "Resolved: ${device.name} " +
                                "${device.addresses}:${device.port}"
                    )

                    Log.d(
                        TAG,
                        "Resolved network: ${device.network}"
                    )
                }

                override fun onServiceLost() {

                    if (callbacks[name] !== this) return

                    Log.d(
                        TAG,
                        "Resolved service lost: $name"
                    )

                    removeDevice(name)
                }

                override fun onServiceInfoCallbackUnregistered() {

                    if (callbacks[name] === this) {
                        callbacks.remove(name)
                    }

                    Log.d(
                        TAG,
                        "Callback unregistered: $name"
                    )
                }
            }

        callbacks[name] = callback

        try {

            nsdManager.registerServiceInfoCallback(
                service,
                appContext.mainExecutor,
                callback
            )

        } catch (e: Exception) {

            callbacks.remove(name)

            _status.value =
                e.message ?: "Resolution failed"

            Log.e(TAG, "Resolution error", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {

        if (resolving || pendingServices.isEmpty()) return

        val activeListener = listener ?: return

        val service = pendingServices.removeFirst()

        resolving = true

        try {

            nsdManager.resolveService(
                service,

                object : NsdManager.ResolveListener {

                    override fun onResolveFailed(
                        serviceInfo: NsdServiceInfo,
                        errorCode: Int
                    ) {
                        handler.post {

                            if (listener !== activeListener) return@post
                            resolving = false

                            Log.e(
                                TAG,
                                "Resolution failed ($errorCode)"
                            )

                            resolveNext()
                        }
                    }

                    override fun onServiceResolved(
                        serviceInfo: NsdServiceInfo
                    ) {
                        handler.post {

                            if (listener !== activeListener) return@post
                            resolving = false

                            if (
                                _devices.value.any {
                                    it.name == serviceInfo.serviceName
                                }
                            ) {

                                val device = Device(
                                    name = serviceInfo.serviceName,

                                    serviceType =
                                        serviceInfo.serviceType,

                                    addresses = listOfNotNull(
                                        serviceInfo.host?.hostAddress
                                    ),

                                    port = serviceInfo.port,

                                    network = if (
                                        Build.VERSION.SDK_INT >= 33
                                    ) {
                                        serviceInfo.network
                                            ?: service.network
                                    } else {
                                        null
                                    }
                                )

                                updateDevice(device)

                                Log.d(
                                    TAG,
                                    "Resolved: ${device.name} " +
                                            "${device.addresses}:${device.port}"
                                )

                                Log.d(
                                    TAG,
                                    "Resolved network: ${device.network}"
                                )
                            }

                            resolveNext()
                        }
                    }
                }
            )

        } catch (e: Exception) {

            resolving = false

            Log.e(TAG, "Resolution error", e)

            resolveNext()
        }
    }

    private fun updateDevice(device: Device) {

        val existing = _devices.value.find {
            it.name == device.name
        }

        if (
            existing?.isResolved == true &&
            !device.isResolved
        ) {
            return
        }

        _devices.value =
            (
                    _devices.value.filterNot {
                        it.name == device.name
                    } + device
                    ).sortedBy {
                    it.name
                }

        _status.value = if (
            _devices.value.any { it.isResolved }
        ) {
            "Nearby devices"
        } else {
            "Resolving device..."
        }
    }

    private fun removeDevice(name: String) {

        _devices.value = _devices.value.filterNot {
            it.name == name
        }

        pendingServices.removeAll {
            it.serviceName == name
        }

        if (Build.VERSION.SDK_INT >= 34) {

            callbacks.remove(name)?.let { callback ->

                try {

                    nsdManager.unregisterServiceInfoCallback(
                        callback
                    )

                } catch (e: Exception) {

                    Log.e(
                        TAG,
                        "Unregister error",
                        e
                    )
                }
            }
        }

        if (_devices.value.isEmpty()) {

            _status.value = if (
                Build.VERSION.SDK_INT >= 37 &&
                listener == null
            ) {
                "Selected device unavailable"
            } else {
                "Searching for devices..."
            }
        }
    }

    fun restart(manual: Boolean = false) {
        stop()
        start(manual)
    }

    fun stop() {

        val current = listener

        listener = null

        if (current != null) {

            try {

                nsdManager.stopServiceDiscovery(current)

            } catch (e: Exception) {

                Log.e(TAG, "Stop error", e)
            }
        }

        if (Build.VERSION.SDK_INT >= 34) {

            val registered = callbacks.values.toList()

            callbacks.clear()

            registered.forEach { callback ->

                try {

                    nsdManager.unregisterServiceInfoCallback(
                        callback
                    )

                } catch (e: Exception) {

                    Log.e(
                        TAG,
                        "Unregister error",
                        e
                    )
                }
            }
        }

        pendingServices.clear()
        resolving = false

        _devices.value = emptyList()

        _status.value = "Idle"
    }
}