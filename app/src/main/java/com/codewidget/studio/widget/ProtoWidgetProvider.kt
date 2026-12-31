package com.codewidget.studio.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

class ProtoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val app = context.applicationContext
        RefreshScheduler.scheduleNextAlarm(app)
        RefreshScheduler.enqueueRender(app)
    }

    override fun onEnabled(context: Context) {
        val app = context.applicationContext
        RefreshScheduler.scheduleNextAlarm(app)
        RefreshScheduler.enqueueRender(app)
    }

    override fun onDisabled(context: Context) {
        RefreshScheduler.cancelAlarm(context)
    }
}
