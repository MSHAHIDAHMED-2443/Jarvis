package com.shahid.jarvis.actions

import com.shahid.jarvis.data.JarvisAction
import com.shahid.jarvis.data.JarvisResponse

/**
 * Fast local command router for simple single-step commands.
 * Runs BEFORE calling the Gemini API so common commands execute instantly (0 ms API latency).
 *
 * Handles:
 * - Flashlight on/off
 * - Open app
 * - Call contact (still goes through confirmation gate!)
 * - Set alarm
 * - Set timer
 * - YouTube search / play
 */
object LocalCommandRouter {

    fun tryParse(rawCommand: String): JarvisResponse? {
        val text = rawCommand.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase().replace(Regex("\\s+"), " ")

        // Don't hijack compound commands or WhatsApp messages
        if (lower.contains("whatsapp") ||
            lower.contains(" aur ") ||
            lower.contains(" and ") ||
            lower.contains("message") ||
            lower.contains("msg") ||
            lower.contains("bhej")
        ) {
            return null
        }

        parseFlashlight(lower)?.let { return it }
        parseTimer(lower)?.let { return it }
        parseAlarm(lower)?.let { return it }
        parseYouTube(text, lower)?.let { return it }
        parseCall(text, lower)?.let { return it }
        parseOpenApp(text, lower)?.let { return it }

        return null
    }

    private fun parseFlashlight(lower: String): JarvisResponse? {
        val mentionsFlash = Regex("\\b(flashlight|torch|flash\\s*light|flash|light)\\b").containsMatchIn(lower)
        if (!mentionsFlash) return null

        val turnOff = Regex("\\b(off|band|bujha|stop|close|disable)\\b").containsMatchIn(lower)
        val turnOn = Regex("\\b(on|chalu|jalao|jala|start|open|enable)\\b").containsMatchIn(lower)
        if (!turnOn && !turnOff) return null

        val enable = if (turnOff) false else true
        val reply = if (enable) "Flashlight on kar raha hoon." else "Flashlight band kar raha hoon."
        return JarvisResponse(
            reply = reply,
            actions = listOf(JarvisAction.ToggleSetting("flashlight", enable))
        )
    }

    private fun parseTimer(lower: String): JarvisResponse? {
        if (!Regex("\\b(timer|countdown)\\b").containsMatchIn(lower)) return null

        var totalSeconds = 0
        Regex("(\\d+)\\s*(?:hour|hours|hr|hrs|ghanta|ghante)").find(lower)?.let {
            totalSeconds += (it.groupValues[1].toIntOrNull() ?: 0) * 3600
        }
        Regex("(\\d+)\\s*(?:minute|minutes|min|mins|m|minat)").find(lower)?.let {
            totalSeconds += (it.groupValues[1].toIntOrNull() ?: 0) * 60
        }
        Regex("(\\d+)\\s*(?:second|seconds|sec|secs|s)").find(lower)?.let {
            totalSeconds += it.groupValues[1].toIntOrNull() ?: 0
        }
        if (totalSeconds <= 0) return null

        val label = if (totalSeconds >= 60 && totalSeconds % 60 == 0) {
            "${totalSeconds / 60} minute"
        } else {
            "$totalSeconds second"
        }
        return JarvisResponse(
            reply = "$label ka timer laga raha hoon.",
            actions = listOf(JarvisAction.SetTimer(totalSeconds))
        )
    }

    private fun parseAlarm(lower: String): JarvisResponse? {
        if (!Regex("\\b(alarm|utha|jagao)\\b").containsMatchIn(lower)) return null

        val match = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?").find(lower)
            ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val mer = match.groupValues[3].replace(".", "")

        val isEvening = lower.contains("shaam") || lower.contains("sham") ||
            lower.contains("raat") || lower.contains("dopahar") || mer == "pm"
        val isMorning = lower.contains("subah") || lower.contains("fajr") || mer == "am"

        if (isEvening && hour in 1..11) hour += 12
        else if (isMorning && hour == 12) hour = 0

        if (hour !in 0..23 || minute !in 0..59) return null
        val formatted = "%02d:%02d".format(hour, minute)
        return JarvisResponse(
            reply = "$formatted ka alarm laga raha hoon.",
            actions = listOf(JarvisAction.SetAlarm(hour, minute))
        )
    }

    private fun parseYouTube(original: String, lower: String): JarvisResponse? {
        // "youtube par X chalao/search karo/lagao" or "play X on youtube"
        val patterns = listOf(
            Regex("^(?:open\\s+)?youtube\\s+(?:par|pe|mein|search|play|for)\\s+(.+?)(?:\\s+(?:chalao|lagao|bajao|search\\s*karo|play\\s*karo|play|karo|dikhao))?$", RegexOption.IGNORE_CASE),
            Regex("^(?:play|search)\\s+(.+?)\\s+(?:on|in)\\s+youtube$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+youtube\\s+(?:par|pe)\\s+(?:chalao|lagao|bajao|search\\s*karo|dikhao)$", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val match = regex.find(original.trim())
            if (match != null) {
                val query = match.groupValues[1].trim().trim('"', '\'', '.', '?')
                if (query.isNotEmpty() && query.length <= 80 && !lower.contains("youtube open") && !lower.contains("youtube khol")) {
                    return JarvisResponse(
                        reply = "YouTube par $query chala raha hoon.",
                        actions = listOf(JarvisAction.YouTubePlay(query))
                    )
                }
            }
        }
        return null
    }

    private fun parseCall(original: String, lower: String): JarvisResponse? {
        val patterns = listOf(
            Regex("^(?:call|dial|ring|phone)\\s+(.+?)(?:\\s+(?:ko|please|jarvis))?$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+ko\\s+(?:call|phone)\\s*(?:karo|lagao|milao|kardo|kar\\s*do)?$", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val match = regex.find(original.trim())
            if (match != null) {
                val contact = match.groupValues[1].trim()
                    .replace(Regex("^(?:please|jarvis|bhai)\\s+", RegexOption.IGNORE_CASE), "")
                    .trim('.', '?', ' ')
                if (contact.isNotEmpty() &&
                    contact.length <= 40 &&
                    !lower.contains("history") &&
                    !lower.contains("log")
                ) {
                    return JarvisResponse(
                        reply = "$contact ko call lagane se pehle tasdeeq karunga.",
                        actions = listOf(JarvisAction.CallContact(contact))
                    )
                }
            }
        }
        return null
    }

    private fun parseOpenApp(original: String, lower: String): JarvisResponse? {
        // Skip "open url" / links
        if (lower.contains("http://") || lower.contains("https://") || lower.contains(".com")) {
            return null
        }

        val patterns = listOf(
            Regex("^(?:open|launch|start)\\s+([a-zA-Z0-9 ._+\\-]{2,35})(?:\\s+app)?$", RegexOption.IGNORE_CASE),
            Regex("^([a-zA-Z0-9 ._+\\-]{2,35})\\s+(?:app\\s+)?(?:kholo|khol\\s*do|open\\s*karo|chalu\\s*karo)$", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val match = regex.find(original.trim())
            if (match != null) {
                val app = match.groupValues[1].trim()
                    .replace(Regex("\\s+(?:app|please)$", RegexOption.IGNORE_CASE), "")
                    .trim()
                val lowerApp = app.lowercase()
                if (lowerApp in setOf("it", "this", "that", "ye", "wo", "flashlight", "torch", "light", "flash", "wifi", "wi-fi", "bluetooth")) {
                    return null
                }
                if (app.length in 2..32 && app.split(" ").size <= 3) {
                    return JarvisResponse(
                        reply = "$app khol raha hoon.",
                        actions = listOf(JarvisAction.OpenApp(app))
                    )
                }
            }
        }
        return null
    }
}
