package com.shahid.jarvis.data

/**
 * Keeps a short rolling window of the most recent conversation turns so follow-up
 * commands like "aur usko bhi bhej do" resolve naturally.
 */
class ConversationHistory(private val maxMessages: Int = 10) {

    private val turns = ArrayDeque<ChatTurn>()

    @Synchronized
    fun addUser(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        turns.addLast(ChatTurn(role = "user", content = cleaned))
        trim()
    }

    @Synchronized
    fun addAssistant(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        turns.addLast(ChatTurn(role = "assistant", content = cleaned))
        trim()
    }

    @Synchronized
    fun snapshot(): List<ChatTurn> = turns.toList()

    @Synchronized
    fun clear() {
        turns.clear()
    }

    private fun trim() {
        while (turns.size > maxMessages) {
            turns.removeFirst()
        }
        // Anthropic Messages API expects conversation history to start with a user turn
        while (turns.isNotEmpty() && turns.first().role != "user") {
            turns.removeFirst()
        }
    }
}
