package com.shahid.jarvis.data

enum class AssistantState(val labelRomanUrdu: String) {
    IDLE("Taiyaar"),
    LISTENING("Sun raha hoon..."),
    THINKING("Soch raha hoon..."),
    CONFIRMING("Tasdeeq ka intezar..."),
    EXECUTING("Kaam kar raha hoon..."),
    SPEAKING("Bol raha hoon..."),
    ERROR("Koi masla aaya")
}

enum class WakeWordEngineType(val displayName: String) {
    VOSK("Vosk Offline (Default — Koi key nahi chahiye)"),
    PORCUPINE("Picovoice Porcupine (Optional — AccessKey + .ppn)"),
    OFF("Band (Sirf button/widget)")
}

enum class SpeechLanguageOption(val tag: String, val displayName: String) {
    URDU_INDIA("ur-IN", "Urdu (India) - Default"),
    HINDI_INDIA("hi-IN", "Hindi (India)"),
    ENGLISH_INDIA("en-IN", "English (India)"),
    URDU_PAKISTAN("ur-PK", "Urdu (Pakistan)"),
    ENGLISH_US("en-US", "English (US)")
}

data class AppSettings(
    val geminiApiKey: String = "",
    val modelName: String = DEFAULT_MODEL,
    val speechLanguageTag: String = SpeechLanguageOption.URDU_INDIA.tag,
    val confirmationsEnabled: Boolean = true,
    val wakeWordEngine: WakeWordEngineType = WakeWordEngineType.VOSK,
    val picovoiceAccessKey: String = "",
    val picovoiceKeywordPath: String = "",
    val voskModelPath: String = "",
    val onboardingCompleted: Boolean = false,
    val autoStartService: Boolean = true
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        val PRESET_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-3.1-flash-lite"
        )
    }
}

sealed class JarvisAction {
    data class OpenApp(val app: String) : JarvisAction()
    data class WhatsAppMessage(val contactName: String, val message: String) : JarvisAction()
    data class CallContact(val contactName: String) : JarvisAction()
    data class YouTubePlay(val query: String) : JarvisAction()
    data class GoogleSearch(val query: String) : JarvisAction()
    data class SetAlarm(
        val hour: Int,
        val minute: Int,
        val label: String = "",
        val days: List<Int> = emptyList()
    ) : JarvisAction()
    data class SetTimer(val seconds: Int, val label: String = "") : JarvisAction()
    data class OpenUrl(val url: String) : JarvisAction()
    data class ToggleSetting(val setting: String, val enabled: Boolean? = null) : JarvisAction()
    data class ReadScreen(val question: String = "") : JarvisAction()
    data class TapText(val text: String) : JarvisAction()
    data class Scroll(val direction: String = "down") : JarvisAction()
    data object Back : JarvisAction()
    data object Home : JarvisAction()

    fun requiresConfirmation(): Boolean = when (this) {
        is WhatsAppMessage, is CallContact -> true
        else -> false
    }

    fun shortLabel(): String = when (this) {
        is OpenApp -> "App kholna: $app"
        is WhatsAppMessage -> "WhatsApp ($contactName): $message"
        is CallContact -> "Call: $contactName"
        is YouTubePlay -> "YouTube: $query"
        is GoogleSearch -> "Google search: $query"
        is SetAlarm -> "Alarm: %02d:%02d".format(hour, minute)
        is SetTimer -> "Timer: ${seconds}s"
        is OpenUrl -> "Link kholna: $url"
        is ToggleSetting -> "Setting: $setting"
        is ReadScreen -> "Screen parhna"
        is TapText -> "Tap: $text"
        is Scroll -> "Scroll: $direction"
        Back -> "Back"
        Home -> "Home"
    }
}

data class JarvisResponse(
    val reply: String,
    val actions: List<JarvisAction> = emptyList()
)

data class ChatTurn(
    val role: String, // "user" or "model"
    val content: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class PendingConfirmation(
    val promptRomanUrdu: String,
    val action: JarvisAction
)

data class JarvisUiState(
    val assistantState: AssistantState = AssistantState.IDLE,
    val serviceRunning: Boolean = false,
    val wakeWordStatus: String = "Band hai",
    val lastTranscript: String = "",
    val lastReply: String = "",
    val statusDetail: String = "",
    val pendingConfirmation: PendingConfirmation? = null,
    val history: List<ChatTurn> = emptyList(),
    val errorMessage: String? = null
)
