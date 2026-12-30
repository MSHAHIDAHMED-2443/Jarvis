package com.shahid.jarvis.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.shahid.jarvis.R
import com.shahid.jarvis.service.JarvisForegroundService

/**
 * Home screen widget with one mic button that starts Jarvis listening immediately.
 */
class JarvisWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_MIC) {
            val serviceIntent = Intent(context, JarvisForegroundService::class.java).apply {
                action = JarvisForegroundService.ACTION_LISTEN_NOW
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }

    companion object {
        const val ACTION_WIDGET_MIC = "com.shahid.jarvis.ACTION_WIDGET_MIC"

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_jarvis)
            val micIntent = Intent(context, JarvisWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_MIC
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                micIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_mic_button, pendingIntent)
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        fun requestPin(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                manager.isRequestPinAppWidgetSupported
            ) {
                val provider = ComponentName(context, JarvisWidgetProvider::class.java)
                return manager.requestPinAppWidget(provider, null, null)
            }
            return false
        }
    }
}
