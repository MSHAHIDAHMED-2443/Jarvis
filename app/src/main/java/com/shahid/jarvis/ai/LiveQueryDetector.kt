package com.shahid.jarvis.ai

/**
 * Detects whether a command needs live web information via Gemini Google Search grounding.
 * Regular phone-control and casual commands bypass grounding to stay fast and low-cost.
 */
object LiveQueryDetector {

    private val liveKeywords = listOf(
        "weather", "mausam", "temperature", "barish", "rain",
        "news", "khabar", "khabrein", "headline", "breaking",
        "score", "match", "cricket", "ipl", "live", "result",
        "price", "rate", "gold", "petrol", "diesel", "dollar", "bitcoin", "stock", "share", "sensex", "nifty",
        "aaj ka", "aaj ki", "today", "latest", "current", "abhi", "right now", "tonight",
        "election", "update", "flight", "train status", "google par", "google search", "search karo"
    )

    fun needsLiveSearch(userText: String): Boolean {
        val lower = userText.trim().lowercase()
        if (lower.isEmpty()) return false
        // Explicit phone commands never need web search grounding
        if (lower.startsWith("youtube ") || lower.contains("whatsapp") || lower.contains("alarm") || lower.contains("timer")) {
            return false
        }
        return liveKeywords.any { lower.contains(it) }
    }
}
