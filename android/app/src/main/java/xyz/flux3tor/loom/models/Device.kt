package xyz.flux3tor.loom.models

data class Device(
    val name: String,
    val serviceType: String,
    val addresses: List<String> = emptyList(),
    val port: Int = 0
) {
    val isResolved: Boolean
        get() = addresses.isNotEmpty() && port in 1..65535
}