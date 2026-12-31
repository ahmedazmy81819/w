package com.codewidget.studio.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        if (WidgetManager(app).widgetIds().isEmpty()) return
        RefreshScheduler.scheduleNextAlarm(app, 3_000L)
    }
}
