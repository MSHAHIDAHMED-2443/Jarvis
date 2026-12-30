package com.shahid.jarvis.voice

/**
 * Recognizes spoken confirmation replies in Roman Urdu, Hindi/Hinglish, and English.
 */
enum class ConfirmationDecision {
    YES,
    NO,
    UNKNOWN
}

object ConfirmationParser {

    private val yesTokens = setOf(
        "haan", "han", "ha", "haa", "haanji", "hanji", "ji", "yes", "yeah", "yep",
        "ok", "okay", "sure", "confirm", "send", "bhej", "bhejo", "theek", "thik",
        "karo", "kardo", "call", "bilkul", "हाँ", "हां", "जी", "ہاں", "جی"
    )

    private val noTokens = setOf(
        "nahi", "nahin", "na", "no", "nope", "cancel", "stop", "ruko", "ruk",
        "mat", "band", "dont", "don't", "never", "rehne", "नहीं", "ना", "نہیں", "مت"
    )

    fun parse(spokenText: String): ConfirmationDecision {
        val cleaned = spokenText.lowercase()
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s']"), " ")
            .trim()
        if (cleaned.isEmpty()) return ConfirmationDecision.UNKNOWN

        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }

        // Check negative phrases first for safety (e.g. "nahi bhej" must be NO, never YES)
        if (tokens.any { it in noTokens }) {
            return ConfirmationDecision.NO
        }
        if (cleaned.contains("mat bhej") || cleaned.contains("na bhej") || cleaned.contains("rehne do")) {
            return ConfirmationDecision.NO
        }
        if (tokens.any { it in yesTokens }) {
            return ConfirmationDecision.YES
        }
        if (cleaned.contains("kar do") || cleaned.contains("bhej do") || cleaned.contains("laga do")) {
            return ConfirmationDecision.YES
        }
        return ConfirmationDecision.UNKNOWN
    }
}
