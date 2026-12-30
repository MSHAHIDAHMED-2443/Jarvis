package com.shahid.jarvis

import com.shahid.jarvis.data.ConversationHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationHistoryTest {

    @Test
    fun trimsWindowAndStartsWithUserRole() {
        val history = ConversationHistory(maxMessages = 4)
        history.addUser("msg1")
        history.addAssistant("rep1")
        history.addUser("msg2")
        history.addAssistant("rep2")
        history.addUser("msg3")
        history.addAssistant("rep3")

        val snap = history.snapshot()
        assertEquals(4, snap.size)
        assertEquals("user", snap.first().role)
        assertEquals("msg2", snap.first().content)
        assertEquals("rep3", snap.last().content)
    }

    @Test
    fun clearEmptiesHistory() {
        val history = ConversationHistory()
        history.addUser("hello")
        history.addAssistant("ji shahid")
        history.clear()
        assertTrue(history.snapshot().isEmpty())
    }
}
