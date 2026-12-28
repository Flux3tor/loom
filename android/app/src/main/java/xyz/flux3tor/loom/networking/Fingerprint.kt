package xyz.flux3tor.loom.networking

import java.util.Locale

/**
 * Pure fingerprint formatting/validation. No Android dependencies so these can be
 * unit-tested on the host JVM. Mirrors `DeviceIdentity` on macOS.
 *
 * A fingerprint is the lowercase hex SHA-256 of a certificate's DER encoding,
 * exactly 64 characters.
 */
object Fingerprint {

    fun normalizeFingerprint(fingerprint: String): String {
        val cleaned = fingerprint
            .replace(":", "")
            .replace("-", "")
            .replace(" ", "")
            .lowercase(Locale.ROOT)

        if (cleaned.length != 64) {
            throw IllegalArgumentException("Invalid fingerprint: $fingerprint")
        }
        if (!cleaned.all { it.isDigit() || it in 'a'..'f' }) {
            throw IllegalArgumentException("Invalid fingerprint: $fingerprint")
        }

        return cleaned
    }

    fun formatFingerprint(hex: String): String {
        val cleaned = hex.replace(":", "").lowercase(Locale.ROOT)
        return if (cleaned.length != 64) cleaned else {
            cleaned.chunked(2).joinToString(":")
        }
    }
}
