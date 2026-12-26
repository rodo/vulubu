package org.quiedeville.vulubu.core.model

import java.security.SecureRandom
import java.util.UUID

/** UUID v7 (time-ordered), generated on the phone for entries and manual works. */
object Uuid7 {
    private val random = SecureRandom()

    fun next(nowMillis: Long = System.currentTimeMillis()): UUID {
        val bytes = ByteArray(16).also(random::nextBytes)
        for (i in 0 until 6) bytes[i] = (nowMillis ushr (40 - 8 * i)).toByte()
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte() // version 7
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte() // IETF variant
        var msb = 0L
        var lsb = 0L
        for (i in 0 until 8) msb = (msb shl 8) or (bytes[i].toLong() and 0xFF)
        for (i in 8 until 16) lsb = (lsb shl 8) or (bytes[i].toLong() and 0xFF)
        return UUID(msb, lsb)
    }

    /** Creation time of a UUID v7 (its first 48 bits), or null for another id. */
    fun timeMillis(id: String): Long? {
        val hex = id.replace("-", "")
        if (hex.length != 32 || hex[12] != '7') return null
        return hex.take(12).toLongOrNull(16)
    }
}
