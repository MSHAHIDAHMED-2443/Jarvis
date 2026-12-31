package com.shahid.jarvis

import com.shahid.jarvis.ai.GeminiJsonParser
import com.shahid.jarvis.data.JarvisAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiJsonParserTest {

    @Test
    fun parsesStrictJsonWithMultipleActions() {
        val raw = """
            {
              "reply": "Ji Shahid, YouTube khol raha hoon aur 7 baje ka alarm laga raha hoon.",
              "actions": [
                { "type": "youtube_play", "query": "Arijit Singh" },
                { "type": "set_alarm", "hour": 7, "minute": 0, "label": "Fajr" },
                { "type": "toggle_setting", "setting": "flashlight", "enabled": true },
                { "type": "back" },
                { "type": "home" }
              ]
            }
        """.trimIndent()

        val result = GeminiJsonParser.parseJarvisResponse(raw)
        assertEquals("Ji Shahid, YouTube khol raha hoon aur 7 baje ka alarm laga raha hoon.", result.reply)
        assertEquals(5, result.actions.size)
        assertEquals(JarvisAction.YouTubePlay("Arijit Singh"), result.actions[0])
        assertEquals(JarvisAction.SetAlarm(7, 0, "Fajr"), result.actions[1])
        assertEquals(JarvisAction.ToggleSetting("flashlight", true), result.actions[2])
        assertEquals(JarvisAction.Back, result.actions[3])
        assertEquals(JarvisAction.Home, result.actions[4])
    }

    @Test
    fun parsesMarkdownFencedJson() {
        val raw = """
            ```json
            {
              "reply": "Ali ko message bhejne se pehle tasdeeq karunga.",
              "actions": [
                { "type": "whatsapp_message", "contact_name": "Ali", "message": "Assalam-o-Alaikum" }
              ]
            }
            ```
        """.trimIndent()

        val result = GeminiJsonParser.parseJarvisResponse(raw)
        assertEquals(1, result.actions.size)
        val action = result.actions[0] as JarvisAction.WhatsAppMessage
        assertEquals("Ali", action.contactName)
        assertEquals("Assalam-o-Alaikum", action.message)
        assertTrue(action.requiresConfirmation())
    }

    @Test
    fun parsesAllRemainingActionTypes() {
        val raw = """
            {
              "reply": "Sab kar raha hoon.",
              "actions": [
                { "type": "open_app", "package_name": "com.whatsapp" },
                { "type": "call_contact", "contact_name": "Ammi" },
                { "type": "google_search", "query": "Delhi mausam" },
                { "type": "set_timer", "minutes": 5, "label": "Chai" },
                { "type": "open_url", "url": "https://example.com" },
                { "type": "read_screen", "question": "Isme kya likha hai?" },
                { "type": "tap_text", "text": "Send" },
                { "type": "scroll", "direction": "down" }
              ]
            }
        """.trimIndent()

        val result = GeminiJsonParser.parseJarvisResponse(raw)
        assertEquals(8, result.actions.size)
        assertEquals(JarvisAction.OpenApp("com.whatsapp"), result.actions[0])
        assertEquals(JarvisAction.CallContact("Ammi"), result.actions[1])
        assertEquals(JarvisAction.GoogleSearch("Delhi mausam"), result.actions[2])
        assertEquals(JarvisAction.SetTimer(300, "Chai"), result.actions[3])
        assertEquals(JarvisAction.OpenUrl("https://example.com"), result.actions[4])
        assertEquals(JarvisAction.ReadScreen("Isme kya likha hai?"), result.actions[5])
        assertEquals(JarvisAction.TapText("Send"), result.actions[6])
        assertEquals(JarvisAction.Scroll("down"), result.actions[7])
    }

    @Test
    fun ignoresUnknownActionAndFallsBackOnPlainText() {
        val unknown = """{"reply":"Ok","actions":[{"type":"spend_money","amount":500}]}"""
        val res1 = GeminiJsonParser.parseJarvisResponse(unknown)
        assertEquals("Ok", res1.reply)
        assertTrue(res1.actions.isEmpty())

        val plain = "Aaj mausam suhana hai Shahid."
        val res2 = GeminiJsonParser.parseJarvisResponse(plain)
        assertEquals(plain, res2.reply)
        assertTrue(res2.actions.isEmpty())
    }
}
