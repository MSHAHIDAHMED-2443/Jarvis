package com.shahid.jarvis.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stores Claude API key and sensitive credentials in EncryptedSharedPreferences.
 * Non-sensitive preferences live alongside in the same repository for easy observation.
 */
class SecureSettingsRepository private constructor(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences = createEncryptedPrefs(appContext)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings
        get() = _settings.value

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e(TAG, "EncryptedSharedPreferences init failed, recreating secure store", e)
            // Recover cleanly if Android Keystore key was invalidated after backup/restore
            context.deleteSharedPreferences(SECURE_PREFS_NAME)
            try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    SECURE_PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e2: Exception) {
                Log.e(TAG, "EncryptedSharedPreferences unavailable on this device, falling back to private prefs", e2)
                context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
            }
        }
    }

    private fun loadSettings(): AppSettings {
        val wakeEngineName = prefs.getString(KEY_WAKE_WORD_ENGINE, WakeWordEngineType.VOSK.name)
        val wakeEngine = runCatching { WakeWordEngineType.valueOf(wakeEngineName ?: "") }
            .getOrDefault(WakeWordEngineType.VOSK)

        return AppSettings(
            claudeApiKey = prefs.getString(KEY_CLAUDE_API_KEY, "") ?: "",
            modelName = prefs.getString(KEY_MODEL_NAME, AppSettings.DEFAULT_MODEL)
                ?.takeIf { it.isNotBlank() } ?: AppSettings.DEFAULT_MODEL,
            speechLanguageTag = prefs.getString(KEY_SPEECH_LANG, SpeechLanguageOption.URDU_INDIA.tag)
                ?: SpeechLanguageOption.URDU_INDIA.tag,
            confirmationsEnabled = prefs.getBoolean(KEY_CONFIRMATIONS_ENABLED, true),
            wakeWordEngine = wakeEngine,
            picovoiceAccessKey = prefs.getString(KEY_PICOVOICE_ACCESS_KEY, "") ?: "",
            picovoiceKeywordPath = prefs.getString(KEY_PICOVOICE_KEYWORD_PATH, "") ?: "",
            voskModelPath = prefs.getString(KEY_VOSK_MODEL_PATH, "") ?: "",
            googleSearchApiKey = prefs.getString(KEY_GOOGLE_SEARCH_API_KEY, "") ?: "",
            googleSearchCx = prefs.getString(KEY_GOOGLE_SEARCH_CX, "") ?: "",
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false),
            autoStartService = prefs.getBoolean(KEY_AUTO_START_SERVICE, true)
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putString(KEY_CLAUDE_API_KEY, next.claudeApiKey.trim())
            .putString(KEY_MODEL_NAME, next.modelName.trim().ifBlank { AppSettings.DEFAULT_MODEL })
            .putString(KEY_SPEECH_LANG, next.speechLanguageTag)
            .putBoolean(KEY_CONFIRMATIONS_ENABLED, next.confirmationsEnabled)
            .putString(KEY_WAKE_WORD_ENGINE, next.wakeWordEngine.name)
            .putString(KEY_PICOVOICE_ACCESS_KEY, next.picovoiceAccessKey.trim())
            .putString(KEY_PICOVOICE_KEYWORD_PATH, next.picovoiceKeywordPath.trim())
            .putString(KEY_VOSK_MODEL_PATH, next.voskModelPath.trim())
            .putString(KEY_GOOGLE_SEARCH_API_KEY, next.googleSearchApiKey.trim())
            .putString(KEY_GOOGLE_SEARCH_CX, next.googleSearchCx.trim())
            .putBoolean(KEY_ONBOARDING_COMPLETED, next.onboardingCompleted)
            .putBoolean(KEY_AUTO_START_SERVICE, next.autoStartService)
            .apply()
        _settings.value = next
    }

    companion object {
        private const val TAG = "SecureSettings"
        const val SECURE_PREFS_NAME = "jarvis_secure_prefs"
        private const val FALLBACK_PREFS_NAME = "jarvis_private_prefs"

        private const val KEY_CLAUDE_API_KEY = "claude_api_key"
        private const val KEY_MODEL_NAME = "model_name"
        private const val KEY_SPEECH_LANG = "speech_language_tag"
        private const val KEY_CONFIRMATIONS_ENABLED = "confirmations_enabled"
        private const val KEY_WAKE_WORD_ENGINE = "wake_word_engine"
        private const val KEY_PICOVOICE_ACCESS_KEY = "picovoice_access_key"
        private const val KEY_PICOVOICE_KEYWORD_PATH = "picovoice_keyword_path"
        private const val KEY_VOSK_MODEL_PATH = "vosk_model_path"
        private const val KEY_GOOGLE_SEARCH_API_KEY = "google_search_api_key"
        private const val KEY_GOOGLE_SEARCH_CX = "google_search_cx"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_AUTO_START_SERVICE = "auto_start_service"

        @Volatile
        private var instance: SecureSettingsRepository? = null

        fun getInstance(context: Context): SecureSettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SecureSettingsRepository(context).also { instance = it }
            }
        }
    }
}
