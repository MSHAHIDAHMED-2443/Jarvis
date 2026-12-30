package com.shahid.jarvis.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shahid.jarvis.JarvisApp
import com.shahid.jarvis.R
import com.shahid.jarvis.data.SecureSettingsRepository
import com.shahid.jarvis.data.WakeWordEngineType
import com.shahid.jarvis.ui.MainActivity
import com.shahid.jarvis.wakeword.PorcupineWakeWordEngine
import com.shahid.jarvis.wakeword.VoskWakeWordEngine
import com.shahid.jarvis.wakeword.WakeWordEngine

/**
 * Always-on foreground service keeping:
 * 1. Persistent notification with Listen & Stop actions
 * 2. Floating circular Jarvis button overlay
 * 3. On-device wake word detection ("Hey Shahid") via Porcupine or Vosk fallback
 */
class JarvisForegroundService : Service() {

    private lateinit var settingsRepo: SecureSettingsRepository
    private lateinit var orchestrator: JarvisOrchestrator
    private lateinit var overlay: FloatingOverlayController
    private var wakeWordEngine: WakeWordEngine? = null
    private var activeWakeConfigKey: String = ""

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SecureSettingsRepository.getInstance(this)
        overlay = FloatingOverlayController(
            context = this,
            onOrbTapped = { orchestrator.startVoiceTurn(playChime = true) },
            onStopTapped = { orchestrator.cancelCurrent() },
            onConfirmTapped = { approved -> orchestrator.resolveConfirmation(approved) }
        )
        orchestrator = JarvisOrchestrator(
            context = this,
            onPauseWakeWord = { pauseWakeWord() },
            onResumeWakeWord = { startOrReloadWakeWord() },
            onUpdateOverlay = { overlay.update() }
        )

        startAsForeground()
        JarvisStateHolder.setServiceRunning(true)
        overlay.show()
        startOrReloadWakeWord()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        overlay.show()

        when (intent?.action) {
            ACTION_LISTEN_NOW -> orchestrator.startVoiceTurn(playChime = true)
            ACTION_STOP_CURRENT -> orchestrator.cancelCurrent()
            ACTION_SUBMIT_TEXT -> {
                val cmd = intent.getStringExtra(EXTRA_COMMAND_TEXT).orEmpty()
                if (cmd.isNotBlank()) orchestrator.submitTextCommand(cmd)
            }
            ACTION_CONFIRM_YES -> orchestrator.resolveConfirmation(true)
            ACTION_CONFIRM_NO -> orchestrator.resolveConfirmation(false)
            ACTION_CLEAR_HISTORY -> orchestrator.clearHistory()
            ACTION_RELOAD_WAKE_WORD -> startOrReloadWakeWord(forceReload = true)
            ACTION_REFRESH_OVERLAY -> overlay.show()
            ACTION_STOP_SERVICE -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> startOrReloadWakeWord()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        JarvisStateHolder.setServiceRunning(false)
        JarvisStateHolder.setWakeWordStatus("Band hai")
        wakeWordEngine?.release()
        wakeWordEngine = null
        orchestrator.shutdown()
        overlay.hide()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForeground() {
        val notification = buildNotification()
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (hasMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            try {
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } catch (e: Exception) {
                Log.w(TAG, "Microphone FGS rejected, starting specialUse only", e)
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMic) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startOrReloadWakeWord(forceReload: Boolean = false) {
        val settings = settingsRepo.current
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            JarvisStateHolder.setWakeWordStatus("Microphone permission nahi hai")
            return
        }

        val configKey = "${settings.wakeWordEngine}|${settings.picovoiceAccessKey}|${settings.picovoiceKeywordPath}|${settings.voskModelPath}"
        if (!forceReload && configKey == activeWakeConfigKey && wakeWordEngine != null) {
            wakeWordEngine?.start(
                onWakeWordDetected = ::onWakeWordHeard,
                onStatusChanged = { JarvisStateHolder.setWakeWordStatus(it) }
            )
            return
        }

        wakeWordEngine?.release()
        wakeWordEngine = null
        activeWakeConfigKey = configKey

        when (settings.wakeWordEngine) {
            WakeWordEngineType.OFF -> {
                JarvisStateHolder.setWakeWordStatus("Wake word band hai (floating button / widget use karein)")
            }
            WakeWordEngineType.PORCUPINE -> {
                val engine = PorcupineWakeWordEngine(
                    context = this,
                    accessKey = settings.picovoiceAccessKey,
                    keywordPath = settings.picovoiceKeywordPath
                )
                val started = engine.start(
                    onWakeWordDetected = ::onWakeWordHeard,
                    onStatusChanged = { JarvisStateHolder.setWakeWordStatus(it) }
                )
                if (started) {
                    wakeWordEngine = engine
                } else {
                    // Automatic fallback to Vosk offline if Porcupine is not configured yet
                    engine.release()
                    val fallback = VoskWakeWordEngine(this, settings.voskModelPath)
                    if (fallback.start(
                            onWakeWordDetected = ::onWakeWordHeard,
                            onStatusChanged = { JarvisStateHolder.setWakeWordStatus(it) }
                        )
                    ) {
                        wakeWordEngine = fallback
                    } else {
                        fallback.release()
                    }
                }
            }
            WakeWordEngineType.VOSK -> {
                val engine = VoskWakeWordEngine(this, settings.voskModelPath)
                if (engine.start(
                        onWakeWordDetected = ::onWakeWordHeard,
                        onStatusChanged = { JarvisStateHolder.setWakeWordStatus(it) }
                    )
                ) {
                    wakeWordEngine = engine
                } else {
                    engine.release()
                }
            }
        }
    }

    private fun pauseWakeWord() {
        wakeWordEngine?.stop()
    }

    private fun onWakeWordHeard() {
        orchestrator.startVoiceTurn(playChime = true)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val listenIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisForegroundService::class.java).setAction(ACTION_LISTEN_NOW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopActionIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, JarvisForegroundService::class.java).setAction(ACTION_STOP_CURRENT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, JarvisApp.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Jarvis taiyaar hai")
            .setContentText("'Hey Shahid' boliye ya button dabayein")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_mic, "Suno", listenIntent)
            .addAction(R.drawable.ic_stop, "Stop", stopActionIntent)
            .build()
    }

    companion object {
        private const val TAG = "JarvisService"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.shahid.jarvis.ACTION_START"
        const val ACTION_LISTEN_NOW = "com.shahid.jarvis.ACTION_LISTEN_NOW"
        const val ACTION_STOP_CURRENT = "com.shahid.jarvis.ACTION_STOP_CURRENT"
        const val ACTION_SUBMIT_TEXT = "com.shahid.jarvis.ACTION_SUBMIT_TEXT"
        const val ACTION_CONFIRM_YES = "com.shahid.jarvis.ACTION_CONFIRM_YES"
        const val ACTION_CONFIRM_NO = "com.shahid.jarvis.ACTION_CONFIRM_NO"
        const val ACTION_CLEAR_HISTORY = "com.shahid.jarvis.ACTION_CLEAR_HISTORY"
        const val ACTION_RELOAD_WAKE_WORD = "com.shahid.jarvis.ACTION_RELOAD_WAKE_WORD"
        const val ACTION_REFRESH_OVERLAY = "com.shahid.jarvis.ACTION_REFRESH_OVERLAY"
        const val ACTION_STOP_SERVICE = "com.shahid.jarvis.ACTION_STOP_SERVICE"
        const val EXTRA_COMMAND_TEXT = "extra_command_text"

        fun sendAction(context: Context, action: String, text: String? = null) {
            val intent = Intent(context, JarvisForegroundService::class.java).apply {
                this.action = action
                if (text != null) putExtra(EXTRA_COMMAND_TEXT, text)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
