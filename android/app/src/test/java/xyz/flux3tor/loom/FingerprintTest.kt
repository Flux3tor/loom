package xyz.flux3tor.loom.networking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintTest {

    @Test
    fun normalizeFingerprintAcceptsColonSeparatedHex() {
        val hex64 = (0 until 32).map { "%02x".format(it) }.joinToString("")
        val withColons = Fingerprint.formatFingerprint(hex64).uppercase()
        assertEquals(hex64, Fingerprint.normalizeFingerprint(withColons))
    }

    @Test
    fun normalizeFingerprintStripsHyphensAndSpaces() {
        val hex64 = (0 until 32).map { "%02x".format(it) }.joinToString("")
        var spaced = ""
        for ((i, c) in hex64.withIndex()) {
            if (i > 0 && i % 2 == 0) spaced += " "
            spaced += c
        }
        assertEquals(hex64, Fingerprint.normalizeFingerprint(spaced.replace(" ", "-")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeFingerprintRejectsNonHex() {
        Fingerprint.normalizeFingerprint(
            "zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeFingerprintRejectsWrongLength() {
        Fingerprint.normalizeFingerprint("deadbeef")
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeFingerprintRejectsEmpty() {
        Fingerprint.normalizeFingerprint("")
    }

    @Test(expected = IllegalArgumentException::class)
    fun normalizeFingerprintRejectsWhitespace() {
        Fingerprint.normalizeFingerprint("   ")
    }

    @Test
    fun formatFingerprintInsertsColons() {
        val input = "ab".repeat(32)
        val formatted = Fingerprint.formatFingerprint(input)
        assertEquals(32, formatted.split(":").size)
        assertTrue(formatted.all { it.isDigit() || it in 'a'..'f' || it == ':' })
    }

    @Test
    fun formatFingerprintHandlesExistingColons() {
        val input = "AB:CD:EF:01" + "23".repeat(28)
        val formatted = Fingerprint.formatFingerprint(input)
        assertEquals(32, formatted.split(":").size)
        assertEquals(formatted, formatted.lowercase())
    }

    @Test
    fun formatFingerprintShortInputPassesThrough() {
        assertEquals("deadbeef", Fingerprint.formatFingerprint("deadbeef"))
    }
}
