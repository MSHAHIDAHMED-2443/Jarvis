package com.shahid.jarvis.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Android TextToSpeech wrapper preferring Urdu / Hindi India with English fallback.
 * Supports streaming sentence-by-sentence playback via enqueueSentence() so Jarvis
 * starts speaking as soon as the first sentence arrives from Gemini.
 */
class TextToSpeechManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private val ready = AtomicBoolean(false)
    private val pendingCallbacks = mutableListOf<() -> Unit>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    init {
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ready.set(true)
            val engine = tts
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    id?.let { inFlight.remove(it)?.complete(Unit) }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    id?.let { inFlight.remove(it)?.complete(Unit) }
                }

                override fun onError(id: String?, errorCode: Int) {
                    id?.let { inFlight.remove(it)?.complete(Unit) }
                }
            })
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
                engine.setSpeechRate(1.05f)
                engine.setPitch(0.98f)
                Log.i(TAG, "TTS locale selected: $locale")
                return
            }
        }
    }

    /**
     * Speaks text immediately, clearing any previous queued speech, and suspends until done.
     */
    suspend fun speak(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureReady()
        val deferred = enqueueInternal(cleaned, TextToSpeech.QUEUE_FLUSH) ?: return
        try {
            deferred.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            stop()
            throw e
        }
    }

    /**
     * Queues a streamed sentence so TTS starts immediately at the first sentence without waiting
     * for the full response. Returns a deferred that completes when this sentence finishes speaking.
     */
    fun enqueueSentence(sentence: String): CompletableDeferred<Unit>? {
        val cleaned = sentence.trim()
        if (cleaned.isEmpty() || !ready.get()) return null
        return enqueueInternal(cleaned, TextToSpeech.QUEUE_ADD)
    }

    /**
     * Suspends until all currently queued streaming sentences have finished speaking.
     */
    suspend fun awaitAllQueued() {
        while (inFlight.isNotEmpty()) {
            val pending = inFlight.values.toList()
            if (pending.isEmpty()) break
            pending.forEach { deferred ->
                runCatching { deferred.await() }
            }
        }
    }

    private fun enqueueInternal(text: String, queueMode: Int): CompletableDeferred<Unit>? {
        val engine = tts ?: return null
        val utteranceId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Unit>()
        if (queueMode == TextToSpeech.QUEUE_FLUSH) {
            clearInFlight()
        }
        inFlight[utteranceId] = deferred

        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val result = engine.speak(text, queueMode, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            inFlight.remove(utteranceId)?.complete(Unit)
            return null
        }
        return deferred
    }

    private fun clearInFlight() {
        val keys = inFlight.keys.toList()
        keys.forEach { key ->
            inFlight.remove(key)?.complete(Unit)
        }
    }

    fun stop() {
        clearInFlight()
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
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
