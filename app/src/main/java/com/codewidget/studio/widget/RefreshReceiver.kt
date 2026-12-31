package com.codewidget.studio.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class RefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (!WidgetManager(app).let { it.widgetIds().isNotEmpty() }) return

        when (intent.action) {
            ACTION_ALARM -> {
                RefreshScheduler.enqueueRender(app)
                RefreshScheduler.scheduleNextAlarm(app)
            }
            ACTION_TAP -> {
                RefreshScheduler.enqueueRender(app)
            }
        }
    }

    companion object {
        const val ACTION_ALARM = "com.codewidget.studio.action.PROTO_ALARM"
        const val ACTION_TAP = "com.codewidget.studio.action.PROTO_TAP"
    }
}
