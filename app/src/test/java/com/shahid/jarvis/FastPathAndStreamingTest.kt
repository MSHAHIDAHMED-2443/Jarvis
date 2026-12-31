package com.shahid.jarvis

import com.shahid.jarvis.actions.LocalCommandRouter
import com.shahid.jarvis.ai.LiveQueryDetector
import com.shahid.jarvis.ai.StreamingSentenceExtractor
import com.shahid.jarvis.data.JarvisAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastPathAndStreamingTest {

    @Test
    fun routesSimpleCommandsLocally() {
        val flashOn = LocalCommandRouter.tryParse("flashlight on karo")
        assertEquals(JarvisAction.ToggleSetting("flashlight", true), flashOn?.actions?.single())

        val flashOff = LocalCommandRouter.tryParse("torch band")
        assertEquals(JarvisAction.ToggleSetting("flashlight", false), flashOff?.actions?.single())

        val openApp = LocalCommandRouter.tryParse("Camera kholo")
        assertEquals(JarvisAction.OpenApp("Camera"), openApp?.actions?.single())

        val openAppEn = LocalCommandRouter.tryParse("open Spotify")
        assertEquals(JarvisAction.OpenApp("Spotify"), openAppEn?.actions?.single())

        val call = LocalCommandRouter.tryParse("Ammi ko call lagao")
        assertEquals(JarvisAction.CallContact("Ammi"), call?.actions?.single())
        assertTrue(call!!.actions.single().requiresConfirmation())

        val alarm = LocalCommandRouter.tryParse("subah 7:30 ka alarm laga do")
        assertEquals(JarvisAction.SetAlarm(7, 30), alarm?.actions?.single())

        val alarmPm = LocalCommandRouter.tryParse("set alarm 8 pm")
        assertEquals(JarvisAction.SetAlarm(20, 0), alarmPm?.actions?.single())

        val timer = LocalCommandRouter.tryParse("5 minute ka timer lagao")
        assertEquals(JarvisAction.SetTimer(300), timer?.actions?.single())

        val yt = LocalCommandRouter.tryParse("YouTube par Arijit Singh chalao")
        assertEquals(JarvisAction.YouTubePlay("Arijit Singh"), yt?.actions?.single())

        // Compound & WhatsApp commands should go to Gemini, not local shortcut
        assertNull(LocalCommandRouter.tryParse("Ali ko WhatsApp message bhejo salam"))
        assertNull(LocalCommandRouter.tryParse("alarm lagao aur flashlight on karo"))
    }

    @Test
    fun detectsLiveQueriesOnlyWhenNeeded() {
        assertTrue(LiveQueryDetector.needsLiveSearch("aaj Delhi ka mausam kaisa hai"))
        assertTrue(LiveQueryDetector.needsLiveSearch("live cricket score India"))
        assertTrue(LiveQueryDetector.needsLiveSearch("latest gold price today"))
        assertFalse(LiveQueryDetector.needsLiveSearch("Ali ko WhatsApp message bhejo"))
        assertFalse(LiveQueryDetector.needsLiveSearch("subah 7 baje ka alarm laga do"))
        assertFalse(LiveQueryDetector.needsLiveSearch("ek joke sunao"))
    }

    @Test
    fun extractsFirstSentenceImmediatelyFromStreamingJson() {
        val extractor = StreamingSentenceExtractor(isJsonMode = true)
        val emitted = mutableListOf<String>()

        emitted += extractor.feed("{\"reply\":\"Assalam-o-Alaikum Shahid. ")
        assertEquals(listOf("Assalam-o-Alaikum Shahid."), emitted)

        emitted += extractor.feed("Main kaam kar raha hoon!\",\"actions\":")
        assertEquals(
            listOf("Assalam-o-Alaikum Shahid.", "Main kaam kar raha hoon!"),
            emitted
        )

        emitted += extractor.feed("[{\"type\":\"home\"}]}")
        emitted += extractor.finish()
        assertNotNull(extractor.fullReply())
        assertEquals(2, emitted.size)
        assertEquals("Assalam-o-Alaikum Shahid. Main kaam kar raha hoon!", extractor.fullReply())
    }
}
