package xyz.flux3tor.loom.models

import android.net.Network

data class Device(
    val name: String,
    val serviceType: String,
    val addresses: List<String> = emptyList(),
    val port: Int = 0,
    val network: Network? = null,
    val peerFingerprint: String? = null
) {
    val isResolved: Boolean
        get() = addresses.isNotEmpty() && port in 1..65535
}