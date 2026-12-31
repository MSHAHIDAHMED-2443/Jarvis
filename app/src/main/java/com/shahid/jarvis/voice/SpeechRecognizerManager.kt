package com.shahid.jarvis.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed class SpeechResult {
    data class Success(val text: String, val localeUsed: String) : SpeechResult()
    data class Error(val message: String, val code: Int) : SpeechResult()
    data object Cancelled : SpeechResult()
}

/**
 * Wraps Android SpeechRecognizer with:
 * - Instant partial result callback so recognized text shows immediately
 * - Strict 10-second total timeout with a clear Roman Urdu error
 * - Automatic fallback chain: preferred locale (default ur-IN) -> hi-IN -> en-IN
 */
class SpeechRecognizerManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeRecognizer: SpeechRecognizer? = null

    suspend fun listenOnce(
        preferredLocale: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onPartialResult: (String) -> Unit = {}
    ): SpeechResult {
        val locales = buildFallbackChain(preferredLocale)
        var lastError: SpeechResult.Error? = null

        val result = withTimeoutOrNull(timeoutMs) {
            for (locale in locales) {
                when (val attempt = recognizeWithLocale(locale, onPartialResult)) {
                    is SpeechResult.Success -> return@withTimeoutOrNull attempt
                    is SpeechResult.Cancelled -> return@withTimeoutOrNull SpeechResult.Cancelled
                    is SpeechResult.Error -> {
                        lastError = attempt
                        val shouldTryNext = attempt.code == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            attempt.code == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                            attempt.code == SpeechRecognizer.ERROR_NO_MATCH
                        if (!shouldTryNext) return@withTimeoutOrNull attempt
                    }
                }
            }
            lastError ?: SpeechResult.Error("Kuch sunai nahi diya. Dobara boliye.", SpeechRecognizer.ERROR_NO_MATCH)
        }

        if (result == null) {
            cancel()
            return SpeechResult.Error(
                "10 second mein koi awaaz nahi mili. Dobara try karein.",
                ERROR_TIMEOUT
            )
        }
        return result
    }

    fun cancel() {
        mainHandler.post {
            runCatching {
                activeRecognizer?.cancel()
                activeRecognizer?.destroy()
            }
            activeRecognizer = null
        }
    }

    private fun buildFallbackChain(preferred: String): List<String> {
        val chain = linkedSetOf<String>()
        if (preferred.isNotBlank()) chain.add(preferred)
        chain.add("ur-IN")
        chain.add("hi-IN")
        chain.add("en-IN")
        return chain.toList().take(3)
    }

    private suspend fun recognizeWithLocale(
        localeTag: String,
        onPartialResult: (String) -> Unit
    ): SpeechResult = suspendCancellableCoroutine { cont ->
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                if (cont.isActive) {
                    cont.resume(SpeechResult.Error("Speech recognition service available nahi hai.", -1))
                }
                return@post
            }

            runCatching { activeRecognizer?.destroy() }
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            activeRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        onPartialResult(partial)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    cleanup(recognizer)
                    if (cont.isActive) {
                        if (text.isNotEmpty()) {
                            // Push final recognized text immediately too
                            onPartialResult(text)
                            cont.resume(SpeechResult.Success(text, localeTag))
                        } else {
                            cont.resume(SpeechResult.Error("Koi alfaaz samajh nahi aaye. Dobara boliye.", SpeechRecognizer.ERROR_NO_MATCH))
                        }
                    }
                }

                override fun onError(error: Int) {
                    cleanup(recognizer)
                    if (cont.isActive) {
                        if (error == SpeechRecognizer.ERROR_CLIENT) {
                            cont.resume(SpeechResult.Cancelled)
                        } else {
                            cont.resume(SpeechResult.Error(errorMessage(error), error))
                        }
                    }
                }
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }

            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                cleanup(recognizer)
                if (cont.isActive) {
                    cont.resume(SpeechResult.Error("Mic shuru nahi ho saka: ${e.message}", -2))
                }
            }
        }

        cont.invokeOnCancellation {
            cancel()
        }
    }

    private fun cleanup(recognizer: SpeechRecognizer) {
        mainHandler.post {
            runCatching { recognizer.destroy() }
            if (activeRecognizer === recognizer) {
                activeRecognizer = null
            }
        }
    }

    private fun errorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording mein masla aaya."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission nahi hai."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error (Speech)."
        SpeechRecognizer.ERROR_NO_MATCH -> "Kuch samajh nahi aaya, dobara boliye."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy hai."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "10 second mein awaaz nahi aayi."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Language pack available nahi hai."
        else -> "Speech error ($code)."
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 10_000L
        const val ERROR_TIMEOUT = -10
    }
}
