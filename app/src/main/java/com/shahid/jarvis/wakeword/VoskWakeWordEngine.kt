package com.shahid.jarvis.wakeword

import android.content.Context
import android.util.Log
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

/**
 * Offline wake word fallback using Vosk grammar keyword spotting for "Hey Shahid".
 * Requires an extracted Vosk model folder (e.g., vosk-model-small-en-in-0.4) stored
 * inside app files or selected from Settings.
 */
class VoskWakeWordEngine(
    private val context: Context,
    private val configuredModelPath: String
) : WakeWordEngine {

    override val name: String = "Vosk Offline"
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var lastTriggerMs: Long = 0L

    override fun start(
        onWakeWordDetected: () -> Unit,
        onStatusChanged: (String) -> Unit
    ): Boolean {
        stop()

        val modelDir = resolveModelDirectory()
        if (modelDir == null) {
            onStatusChanged("Vosk model nahi mila — Settings mein model folder set karein ya button dabayein")
            return false
        }

        return try {
            val loadedModel = model ?: Model(modelDir.absolutePath).also { model = it }
            val grammar = """["hey shahid", "hey shaheed", "he shahid", "ae shahid", "hey jarvis", "[unk]"]"""
            val recognizer = Recognizer(loadedModel, SAMPLE_RATE, grammar)

            val service = SpeechService(recognizer, SAMPLE_RATE)
            speechService = service
            service.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {
                    checkHypothesis(hypothesis, onWakeWordDetected)
                }

                override fun onResult(hypothesis: String?) {
                    checkHypothesis(hypothesis, onWakeWordDetected)
                }

                override fun onFinalResult(hypothesis: String?) {
                    checkHypothesis(hypothesis, onWakeWordDetected)
                }

                override fun onError(exception: Exception?) {
                    Log.e(TAG, "Vosk recognition error", exception)
                    onStatusChanged("Vosk error: ${exception?.message}")
                }

                override fun onTimeout() {}
            })
            onStatusChanged("Vosk offline sun raha hai: 'Hey Shahid'")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Vosk start failed", e)
            onStatusChanged("Vosk start fail: ${e.message}")
            false
        }
    }

    private fun checkHypothesis(jsonHypothesis: String?, onWakeWordDetected: () -> Unit) {
        if (jsonHypothesis.isNullOrBlank()) return
        val lower = jsonHypothesis.lowercase()
        val hit = WAKE_PHRASES.any { lower.contains(it) }
        if (!hit) return

        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < COOLDOWN_MS) return
        lastTriggerMs = now
        Log.i(TAG, "Vosk wake word detected: $jsonHypothesis")
        onWakeWordDetected()
    }

    private fun resolveModelDirectory(): File? {
        val candidates = listOfNotNull(
            configuredModelPath.trim().takeIf { it.isNotEmpty() }?.let { File(it) },
            File(context.filesDir, "vosk-model"),
            File(context.getExternalFilesDir(null), "vosk-model")
        )
        return candidates.firstOrNull { dir ->
            dir.exists() && dir.isDirectory && (
                File(dir, "am").exists() ||
                    File(dir, "conf").exists() ||
                    dir.listFiles()?.isNotEmpty() == true
                )
        }
    }

    override fun stop() {
        runCatching {
            speechService?.stop()
            speechService?.shutdown()
        }
        speechService = null
    }

    override fun release() {
        stop()
        runCatching { model?.close() }
        model = null
    }

    companion object {
        private const val TAG = "VoskWake"
        private const val SAMPLE_RATE = 16000.0f
        private const val COOLDOWN_MS = 2500L
        private val WAKE_PHRASES = listOf(
            "hey shahid",
            "hey shaheed",
            "he shahid",
            "ae shahid",
            "hey jarvis"
        )
    }
}
