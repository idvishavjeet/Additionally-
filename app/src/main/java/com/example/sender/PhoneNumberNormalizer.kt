package com.example.sender

/**
 * Normalizes sender display names and phone numbers so WhatsApp Messenger and WhatsApp Business
 * history displays clean, bidirectional-safe phone identifiers when available.
 */
object PhoneNumberNormalizer {

    private val BIDI_AND_FORMAT_CHARS = Regex("[\\p{Cf}\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val MULTI_SPACE = Regex("\\s+")
    private val PHONE_CANDIDATE_LETTERS = Regex("[a-zA-Z]")

    fun cleanText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.replace(BIDI_AND_FORMAT_CHARS, "")
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    fun normalizeName(raw: String?): String = cleanText(raw).lowercase()

    /**
     * Extracts normalized phone digits when [raw] represents a phone number
     * (contains no alphabetic characters and 7..15 digits).
     */
    fun extractNormalizedDigits(raw: String?): String? {
        val cleaned = cleanText(raw)
        if (cleaned.isEmpty() || PHONE_CANDIDATE_LETTERS.containsMatchIn(cleaned)) {
            return null
        }
        var digits = cleaned.filter { it.isDigit() }
        if (digits.startsWith("00") && digits.length > 8) {
            digits = digits.drop(2)
        }
        return digits.takeIf { it.length in 7..15 }
    }

    fun nationalSignificantDigits(digits: String): String {
        val noLeadingZeros = digits.trimStart('0').ifEmpty { digits }
        return if (noLeadingZeros.length > 10) {
            noLeadingZeros.takeLast(10)
        } else {
            noLeadingZeros
        }
    }

    fun phoneNumbersMatch(first: String?, second: String?): Boolean {
        val d1 = extractNormalizedDigits(first) ?: return false
        val d2 = extractNormalizedDigits(second) ?: return false
        if (d1 == d2) return true
        val n1 = nationalSignificantDigits(d1)
        val n2 = nationalSignificantDigits(d2)
        return n1.length >= 7 && n1 == n2
    }
}
