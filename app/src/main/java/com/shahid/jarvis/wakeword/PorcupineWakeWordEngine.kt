package com.shahid.jarvis.wakeword

import ai.picovoice.porcupine.PorcupineException
import ai.picovoice.porcupine.PorcupineManager
import android.content.Context
import android.util.Log
import java.io.File

/**
 * Picovoice Porcupine wake word engine using a custom "Hey Shahid" (.ppn) file
 * and free-tier AccessKey configured in Settings.
 */
class PorcupineWakeWordEngine(
    private val context: Context,
    private val accessKey: String,
    private val keywordPath: String
) : WakeWordEngine {

    override val name: String = "Picovoice Porcupine"
    private var manager: PorcupineManager? = null

    override fun start(
        onWakeWordDetected: () -> Unit,
        onStatusChanged: (String) -> Unit
    ): Boolean {
        stop()

        val key = accessKey.trim()
        val ppnFile = keywordPath.trim()

        if (key.isEmpty()) {
            onStatusChanged("Porcupine AccessKey Settings mein daalein (ya Vosk use karein)")
            return false
        }
        if (ppnFile.isEmpty() || !File(ppnFile).exists()) {
            onStatusChanged("Hey Shahid .ppn file Settings mein select karein (ya Vosk use karein)")
            return false
        }

        return try {
            manager = PorcupineManager.Builder()
                .setAccessKey(key)
                .setKeywordPath(ppnFile)
                .setSensitivity(0.6f)
                .build(context) {
                    Log.i(TAG, "Porcupine wake word detected: Hey Shahid")
                    onWakeWordDetected()
                }
            manager?.start()
            onStatusChanged("Porcupine sun raha hai: 'Hey Shahid'")
            true
        } catch (e: PorcupineException) {
            Log.e(TAG, "Porcupine start error", e)
            onStatusChanged("Porcupine error: ${e.message ?: "check key/.ppn"}")
            false
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected Porcupine error", e)
            onStatusChanged("Porcupine fail: ${e.message}")
            false
        }
    }

    override fun stop() {
        runCatching { manager?.stop() }
    }

    override fun release() {
        runCatching {
            manager?.stop()
            manager?.delete()
        }
        manager = null
    }

    companion object {
        private const val TAG = "PorcupineWake"
    }
}
