package com.shahid.jarvis

import com.shahid.jarvis.voice.ConfirmationDecision
import com.shahid.jarvis.voice.ConfirmationParser
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfirmationParserTest {

    @Test
    fun recognizesAffirmativeReplies() {
        assertEquals(ConfirmationDecision.YES, ConfirmationParser.parse("haan"))
        assertEquals(ConfirmationDecision.YES, ConfirmationParser.parse("Haan bhej do"))
        assertEquals(ConfirmationDecision.YES, ConfirmationParser.parse("Yes, send it"))
        assertEquals(ConfirmationDecision.YES, ConfirmationParser.parse("ji bilkul"))
        assertEquals(ConfirmationDecision.YES, ConfirmationParser.parse("ہاں"))
        assertEquals(ConfirmationDecision.YES, ConfirmationParser.parse("हाँ"))
    }

    @Test
    fun prioritizesNegativeSafetyPhrases() {
        assertEquals(ConfirmationDecision.NO, ConfirmationParser.parse("nahi"))
        assertEquals(ConfirmationDecision.NO, ConfirmationParser.parse("nahi bhej do"))
        assertEquals(ConfirmationDecision.NO, ConfirmationParser.parse("No cancel"))
        assertEquals(ConfirmationDecision.NO, ConfirmationParser.parse("mat bhejo"))
        assertEquals(ConfirmationDecision.NO, ConfirmationParser.parse("rehne do"))
        assertEquals(ConfirmationDecision.NO, ConfirmationParser.parse("نہیں"))
    }

    @Test
    fun returnsUnknownForUnrelatedText() {
        assertEquals(ConfirmationDecision.UNKNOWN, ConfirmationParser.parse("kya time hua hai"))
        assertEquals(ConfirmationDecision.UNKNOWN, ConfirmationParser.parse(""))
    }
}
