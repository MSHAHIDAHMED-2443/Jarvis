package com.shahid.jarvis.service

import android.content.Context
import android.util.Log
import com.shahid.jarvis.actions.ActionExecutor
import com.shahid.jarvis.actions.LocalCommandRouter
import com.shahid.jarvis.ai.GeminiClient
import com.shahid.jarvis.ai.LiveQueryDetector
import com.shahid.jarvis.data.AssistantState
import com.shahid.jarvis.data.ConversationHistory
import com.shahid.jarvis.data.JarvisAction
import com.shahid.jarvis.data.JarvisResponse
import com.shahid.jarvis.data.PendingConfirmation
import com.shahid.jarvis.data.SecureSettingsRepository
import com.shahid.jarvis.voice.ChimePlayer
import com.shahid.jarvis.voice.ConfirmationDecision
import com.shahid.jarvis.voice.ConfirmationParser
import com.shahid.jarvis.voice.SpeechRecognizerManager
import com.shahid.jarvis.voice.SpeechResult
import com.shahid.jarvis.voice.TextToSpeechManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates the fast Jarvis turn lifecycle:
 * 1. Local command fast-path (open app, call, alarm, timer, flashlight, YouTube) — 0 ms API latency.
 * 2. Live info queries -> Gemini Google Search grounding stream -> speaks at first sentence.
 * 3. General commands -> Gemini streaming structured JSON -> speaks at first sentence -> runs actions.
 * 4. Instant partial transcript updates + 10-second timeouts with Roman Urdu errors.
 */
class JarvisOrchestrator(
    private val context: Context,
    private val onPauseWakeWord: () -> Unit,
    private val onResumeWakeWord: () -> Unit,
    private val onUpdateOverlay: () -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settingsRepo = SecureSettingsRepository.getInstance(context)
    private val geminiClient = GeminiClient()
    private val actionExecutor = ActionExecutor(context, geminiClient)
    private val speechManager = SpeechRecognizerManager(context)
    private val ttsManager = TextToSpeechManager(context)
    private val conversationHistory = ConversationHistory(maxMessages = 8)

    private var activeJob: Job? = null
    private val cancelledFlag = AtomicBoolean(false)
    private var confirmationDeferred: CompletableDeferred<Boolean>? = null

    fun startVoiceTurn(playChime: Boolean = true) {
        if (activeJob?.isActive == true) {
            cancelCurrent()
            return
        }
        cancelledFlag.set(false)
        onPauseWakeWord()

        activeJob = scope.launch {
            try {
                if (playChime) ChimePlayer.playWakeChime()
                JarvisStateHolder.setPendingConfirmation(null)
                JarvisStateHolder.setTranscript("")
                JarvisStateHolder.setState(AssistantState.LISTENING, "Boliye Shahid...")
                onUpdateOverlay()

                val settings = settingsRepo.current
                val speech = speechManager.listenOnce(
                    preferredLocale = settings.speechLanguageTag,
                    timeoutMs = SpeechRecognizerManager.DEFAULT_TIMEOUT_MS
                ) { partial ->
                    // Show recognized text immediately as user speaks
                    JarvisStateHolder.setTranscript(partial)
                    JarvisStateHolder.setState(AssistantState.LISTENING, partial)
                    onUpdateOverlay()
                }

                if (cancelledFlag.get()) return@launch

                when (speech) {
                    is SpeechResult.Success -> {
                        val userText = speech.text
                        JarvisStateHolder.setTranscript(userText)
                        onUpdateOverlay()
                        processCommand(userText)
                    }
                    is SpeechResult.Error -> {
                        JarvisStateHolder.setReply(speech.message)
                        JarvisStateHolder.setState(AssistantState.ERROR, speech.message)
                        onUpdateOverlay()
                        ttsManager.speak(speech.message)
                        delay(1200)
                    }
                    SpeechResult.Cancelled -> {}
                }
            } finally {
                cleanupToIdle()
            }
        }
    }

    fun submitTextCommand(commandText: String) {
        val cleaned = commandText.trim()
        if (cleaned.isEmpty()) return
        if (activeJob?.isActive == true) {
            cancelCurrent()
        }
        cancelledFlag.set(false)
        onPauseWakeWord()

        activeJob = scope.launch {
            try {
                JarvisStateHolder.setPendingConfirmation(null)
                JarvisStateHolder.setTranscript(cleaned)
                onUpdateOverlay()
                processCommand(cleaned)
            } finally {
                cleanupToIdle()
            }
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
    }

    fun cancelCurrent() {
        cancelledFlag.set(true)
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        speechManager.cancel()
        ttsManager.stop()
        activeJob?.cancel()
        activeJob = null
        ChimePlayer.playCancelChime()
        JarvisStateHolder.setPendingConfirmation(null)
        JarvisStateHolder.setState(AssistantState.IDLE, "Cancel kar diya")
        onUpdateOverlay()
        onResumeWakeWord()
    }

    fun clearHistory() {
        conversationHistory.clear()
        JarvisStateHolder.setHistory(emptyList())
    }

    private suspend fun processCommand(userText: String) {
        // 1. Fast local path — handles simple commands without calling Gemini API
        LocalCommandRouter.tryParse(userText)?.let { localResponse ->
            handleLocalResponse(userText, localResponse)
            return
        }

        val settings = settingsRepo.current

        // 2. Live-info fast path — use Gemini Google Search grounding directly & stream speech
        if (LiveQueryDetector.needsLiveSearch(userText)) {
            handleLiveSearchTurn(settings, userText)
            return
        }

        // 3. General structured JSON streaming turn via Gemini API
        JarvisStateHolder.setState(AssistantState.THINKING, "Gemini se jawab la raha hoon...")
        onUpdateOverlay()

        val priorHistory = conversationHistory.snapshot()
        val spokenSoFar = StringBuilder()
        var startedSpeaking = false

        val apiResult = geminiClient.streamJarvis(
            settings = settings,
            userCommand = userText,
            history = priorHistory,
            onSentenceReady = { sentence ->
                if (!cancelledFlag.get()) {
                    if (spokenSoFar.isNotEmpty()) spokenSoFar.append(' ')
                    spokenSoFar.append(sentence)
                    if (!startedSpeaking) {
                        startedSpeaking = true
                        JarvisStateHolder.setState(AssistantState.SPEAKING, spokenSoFar.toString())
                    } else {
                        JarvisStateHolder.setReply(spokenSoFar.toString())
                    }
                    onUpdateOverlay()
                    ttsManager.enqueueSentence(sentence)
                }
            }
        )
        if (cancelledFlag.get()) return

        apiResult.fold(
            onSuccess = { response ->
                conversationHistory.addUser(userText)
                conversationHistory.addAssistant(response.reply)
                JarvisStateHolder.setHistory(conversationHistory.snapshot())
                JarvisStateHolder.setReply(response.reply)

                if (!startedSpeaking && response.reply.isNotBlank()) {
                    JarvisStateHolder.setState(AssistantState.SPEAKING, response.reply)
                    onUpdateOverlay()
                    ttsManager.speak(response.reply)
                } else {
                    ttsManager.awaitAllQueued()
                }
                if (cancelledFlag.get()) return

                if (response.actions.isNotEmpty()) {
                    executeActionSequence(response.actions)
                } else {
                    ChimePlayer.playDoneChime()
                }
            },
            onFailure = { error ->
                val msg = error.message ?: "Gemini API se rabta nahi ho saka."
                Log.e(TAG, "Gemini failure: $msg", error)
                ttsManager.stop()
                JarvisStateHolder.setReply(msg)
                JarvisStateHolder.setState(AssistantState.ERROR, msg)
                onUpdateOverlay()
                ttsManager.speak(msg)
                delay(1500)
            }
        )
    }

    private suspend fun handleLocalResponse(userText: String, response: JarvisResponse) {
        conversationHistory.addUser(userText)
        conversationHistory.addAssistant(response.reply)
        JarvisStateHolder.setHistory(conversationHistory.snapshot())
        JarvisStateHolder.setReply(response.reply)
        JarvisStateHolder.setState(AssistantState.SPEAKING, response.reply)
        onUpdateOverlay()
        ttsManager.speak(response.reply)
        if (cancelledFlag.get()) return

        if (response.actions.isNotEmpty()) {
            executeActionSequence(response.actions)
        } else {
            ChimePlayer.playDoneChime()
        }
    }

    private suspend fun handleLiveSearchTurn(
        settings: com.shahid.jarvis.data.AppSettings,
        userText: String
    ) {
        JarvisStateHolder.setState(AssistantState.THINKING, "Google Search grounding...")
        onUpdateOverlay()

        val spokenSoFar = StringBuilder()
        var startedSpeaking = false
        val result = geminiClient.streamLiveSearchAnswer(settings, userText) { sentence ->
            if (!cancelledFlag.get()) {
                if (spokenSoFar.isNotEmpty()) spokenSoFar.append(' ')
                spokenSoFar.append(sentence)
                startedSpeaking = true
                JarvisStateHolder.setReply(spokenSoFar.toString())
                JarvisStateHolder.setState(AssistantState.SPEAKING, spokenSoFar.toString())
                onUpdateOverlay()
                ttsManager.enqueueSentence(sentence)
            }
        }
        if (cancelledFlag.get()) return

        result.fold(
            onSuccess = { fullReply ->
                conversationHistory.addUser(userText)
                conversationHistory.addAssistant(fullReply)
                JarvisStateHolder.setHistory(conversationHistory.snapshot())
                JarvisStateHolder.setReply(fullReply)
                if (!startedSpeaking) {
                    JarvisStateHolder.setState(AssistantState.SPEAKING, fullReply)
                    onUpdateOverlay()
                    ttsManager.speak(fullReply)
                } else {
                    ttsManager.awaitAllQueued()
                }
                ChimePlayer.playDoneChime()
            },
            onFailure = { error ->
                val msg = error.message ?: "Live search fail ho gayi."
                ttsManager.stop()
                JarvisStateHolder.setReply(msg)
                JarvisStateHolder.setState(AssistantState.ERROR, msg)
                onUpdateOverlay()
                ttsManager.speak(msg)
                delay(1400)
            }
        )
    }

    private suspend fun executeActionSequence(actions: List<JarvisAction>) {
        val settings = settingsRepo.current
        val resultsSummary = mutableListOf<String>()

        for (action in actions) {
            if (cancelledFlag.get()) return

            // Mandatory confirmation gate for WhatsApp messages and phone calls
            if (action.requiresConfirmation() && settings.confirmationsEnabled) {
                val prompt = buildConfirmationPrompt(action)
                val approved = waitForUserConfirmation(action, prompt)
                if (cancelledFlag.get()) return
                if (!approved) {
                    val cancelledMsg = "Theek hai Shahid, ${action.shortLabel()} cancel kar diya."
                    JarvisStateHolder.setReply(cancelledMsg)
                    JarvisStateHolder.setState(AssistantState.SPEAKING, cancelledMsg)
                    onUpdateOverlay()
                    ttsManager.speak(cancelledMsg)
                    resultsSummary.add(cancelledMsg)
                    continue
                }
            }

            JarvisStateHolder.setState(AssistantState.EXECUTING, action.shortLabel())
            onUpdateOverlay()

            val result = actionExecutor.execute(
                action = action,
                settings = settings,
                isCancelled = { cancelledFlag.get() },
                onStreamSentence = { sentence ->
                    if (!cancelledFlag.get()) {
                        JarvisStateHolder.setState(AssistantState.SPEAKING, sentence)
                        onUpdateOverlay()
                        ttsManager.enqueueSentence(sentence)
                    }
                }
            )
            if (cancelledFlag.get()) return

            if (result.alreadySpoken) {
                ttsManager.awaitAllQueued()
                JarvisStateHolder.setReply(result.messageRomanUrdu)
                conversationHistory.addAssistant(result.messageRomanUrdu)
                JarvisStateHolder.setHistory(conversationHistory.snapshot())
            } else if (result.spokenOverride != null) {
                JarvisStateHolder.setReply(result.spokenOverride)
                JarvisStateHolder.setState(AssistantState.SPEAKING, result.spokenOverride)
                onUpdateOverlay()
                ttsManager.speak(result.spokenOverride)
                conversationHistory.addAssistant(result.spokenOverride)
                JarvisStateHolder.setHistory(conversationHistory.snapshot())
            } else {
                resultsSummary.add(result.messageRomanUrdu)
            }
        }

        if (resultsSummary.isNotEmpty() && !cancelledFlag.get()) {
            val confirmation = resultsSummary.joinToString(" ")
            JarvisStateHolder.setReply(confirmation)
            JarvisStateHolder.setState(AssistantState.SPEAKING, confirmation)
            onUpdateOverlay()
            ttsManager.speak(confirmation)
            ChimePlayer.playDoneChime()
        }
    }

    private suspend fun waitForUserConfirmation(
        action: JarvisAction,
        prompt: String
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmationDeferred = deferred

        JarvisStateHolder.setPendingConfirmation(PendingConfirmation(prompt, action))
        JarvisStateHolder.setReply(prompt)
        JarvisStateHolder.setState(AssistantState.CONFIRMING, prompt)
        onUpdateOverlay()

        ttsManager.speak(prompt)
        if (cancelledFlag.get() || deferred.isCompleted) {
            JarvisStateHolder.setPendingConfirmation(null)
            return deferred.isCompleted && deferred.await()
        }

        val voiceListenerJob = scope.launch {
            val speech = speechManager.listenOnce(
                preferredLocale = settingsRepo.current.speechLanguageTag,
                timeoutMs = SpeechRecognizerManager.DEFAULT_TIMEOUT_MS
            )
            if (!deferred.isCompleted && speech is SpeechResult.Success) {
                when (ConfirmationParser.parse(speech.text)) {
                    ConfirmationDecision.YES -> deferred.complete(true)
                    ConfirmationDecision.NO -> deferred.complete(false)
                    ConfirmationDecision.UNKNOWN -> {
                        JarvisStateHolder.setState(
                            AssistantState.CONFIRMING,
                            "Samajh nahi aaya — Haan ya Nahi button dabayein."
                        )
                        onUpdateOverlay()
                    }
                }
            }
        }

        val approved = try {
            deferred.await()
        } finally {
            voiceListenerJob.cancel()
            speechManager.cancel()
            confirmationDeferred = null
            JarvisStateHolder.setPendingConfirmation(null)
        }
        return approved
    }

    private fun buildConfirmationPrompt(action: JarvisAction): String = when (action) {
        is JarvisAction.WhatsAppMessage ->
            "Shahid, kya main ${action.contactName} ko ye message bhej doon: '${action.message}'? Haan ya nahi boliye."
        is JarvisAction.CallContact ->
            "Shahid, kya main ${action.contactName} ko call laga doon? Haan ya nahi boliye."
        else ->
            "Kya main ye action kar doon: ${action.shortLabel()}? Haan ya nahi boliye."
    }

    private fun cleanupToIdle() {
        JarvisStateHolder.setPendingConfirmation(null)
        JarvisStateHolder.setState(AssistantState.IDLE, "")
        onUpdateOverlay()
        if (!cancelledFlag.get()) {
            onResumeWakeWord()
        }
    }

    fun shutdown() {
        cancelCurrent()
        ttsManager.shutdown()
    }

    companion object {
        private const val TAG = "JarvisOrchestrator"
    }
}
