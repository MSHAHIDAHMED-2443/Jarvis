package com.shahid.jarvis.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.shahid.jarvis.data.SecureSettingsRepository

/**
 * Automatically starts JarvisForegroundService after the phone reboots or app updates.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val settings = SecureSettingsRepository.getInstance(context).current
            if (settings.autoStartService) {
                try {
                    JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_START)
                } catch (e: Exception) {
                    Log.w("JarvisBoot", "Could not auto-start foreground service on boot", e)
                }
            }
        }
    }
}
