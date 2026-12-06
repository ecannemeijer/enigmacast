package com.enigmacast.domain.profile

import java.util.Locale

/**
 * A profile's age limit against the TMDB certification already stored on a title.
 * Off leaves playback as it is. A limit does not hide or filter titles: Watch asks
 * for the profile PIN that already exists. Unknown certifications are not blocked.
 * Hotel mode is the caller's flag and is never asked here.
 */
object AgeGate {
    const val OFF = 0

    /** Off, then the steps a household can pick. Stored as the highest age that plays without a PIN. */
    val CHOICES = listOf(OFF, 6, 9, 12, 16, 18)

    fun sanitize(limit: Int): Int = if (limit in CHOICES) limit else OFF

    /**
     * Minimum age implied by a TMDB certification string, or null when it is blank
     * or not a rating this app recognises.
     */
    fun minimumAge(certification: String): Int? {
        val key = certification.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        if (key.isEmpty()) return null
        NAMED[key]?.let { return it }
        val match = NUMBER.matchEntire(key) ?: return null
        val age = match.groupValues[1].toIntOrNull() ?: return null
        return age.takeIf { it in 0..21 }
    }

    /** True when [limit] is on and the certification is older than that limit. */
    fun aboveLimit(certification: String, limit: Int): Boolean {
        val cap = sanitize(limit)
        if (cap == OFF) return false
        val age = minimumAge(certification) ?: return false
        return age > cap
    }

    /**
     * Watch must show the profile PIN. Hotel mode never asks. Without a profile PIN
     * there is nothing to check, so playback stays as it was.
     */
    fun asksPin(certification: String, limit: Int, hotel: Boolean, hasPin: Boolean): Boolean =
        !hotel && hasPin && aboveLimit(certification, limit)

    private val NUMBER = Regex("""^(?:AB |OD LAT |VM|TV-)?-?(\d{1,2})(?:A|\+)?$""")

    private val NAMED = mapOf(
        "G" to 0,
        "U" to 0,
        "AL" to 0,
        "TP" to 0,
        "T" to 0,
        "0" to 0,
        "ALL" to 0,
        "GENEL" to 0,
        "GENEL IZLEYICI" to 0,
        "B.O." to 0,
        "BO" to 0,
        "PG" to 6,
        "TV-Y" to 0,
        "TV-Y7" to 7,
        "TV-Y7-FV" to 7,
        "TV-G" to 0,
        "TV-PG" to 10,
        "PG-13" to 13,
        "TV-14" to 14,
        "VM14" to 14,
        "R" to 17,
        "TV-MA" to 17,
        "NC-17" to 18,
        "R18" to 18,
        "VM18" to 18,
        "NR" to -1,
        "NOT RATED" to -1,
        "UNRATED" to -1,
    ).mapValues { (_, age) -> age.takeIf { it >= 0 } }
}
