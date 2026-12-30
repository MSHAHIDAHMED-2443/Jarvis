package com.shahid.jarvis.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Android TextToSpeech wrapper preferring Urdu / Hindi India with English fallback.
 */
class TextToSpeechManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private val ready = AtomicBoolean(false)
    private var pendingCallbacks = mutableListOf<() -> Unit>()

    init {
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ready.set(true)
            applyBestLocale()
            val callbacks = synchronized(this) {
                val copy = pendingCallbacks.toList()
                pendingCallbacks.clear()
                copy
            }
            callbacks.forEach { it() }
        } else {
            Log.e(TAG, "TextToSpeech init failed with status=$status")
        }
    }

    private fun applyBestLocale() {
        val engine = tts ?: return
        val candidates = listOf(
            Locale("ur", "IN"),
            Locale("ur", "PK"),
            Locale("hi", "IN"),
            Locale("en", "IN"),
            Locale.US
        )
        for (locale in candidates) {
            val res = engine.isLanguageAvailable(locale)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = locale
                engine.setSpeechRate(1.02f)
                engine.setPitch(0.98f)
                Log.i(TAG, "TTS locale selected: $locale")
                return
            }
        }
    }

    suspend fun speak(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureReady()
        val engine = tts ?: return

        suspendCancellableCoroutine { cont ->
            val utteranceId = UUID.randomUUID().toString()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }
            })

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val result = engine.speak(cleaned, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (result == TextToSpeech.ERROR && cont.isActive) {
                cont.resume(Unit)
            }

            cont.invokeOnCancellation {
                runCatching { engine.stop() }
            }
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready.set(false)
    }

    private suspend fun ensureReady() {
        if (ready.get()) return
        suspendCancellableCoroutine { cont ->
            synchronized(this) {
                if (ready.get()) {
                    cont.resume(Unit)
                    return@suspendCancellableCoroutine
                }
                pendingCallbacks.add {
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }
    }

    companion object {
        private const val TAG = "JarvisTTS"
    }
}
