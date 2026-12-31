package com.codewidget.studio.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import com.codewidget.studio.R
import com.codewidget.studio.data.RenderStore

class WidgetManager(context: Context) {

    private val appContext = context.applicationContext
    private val appWidgetManager = AppWidgetManager.getInstance(appContext)
    private val component = ComponentName(appContext, ProtoWidgetProvider::class.java)

    fun widgetIds(): IntArray = appWidgetManager.getAppWidgetIds(component)

    fun sizeDp(widgetId: Int): Pair<Int, Int> {
        val options = appWidgetManager.getAppWidgetOptions(widgetId)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
        return width.coerceAtLeast(50) to height.coerceAtLeast(50)
    }

    fun updateAllWidgets() {
        val ids = widgetIds()
        if (ids.isEmpty()) return
        val remoteViews = buildRemoteViews(appContext)
        for (id in ids) {
            appWidgetManager.updateAppWidget(id, remoteViews)
        }
    }

    fun buildRemoteViews(context: Context): RemoteViews {
        val store = RenderStore(context)
        val remoteViews = RemoteViews(context.packageName, R.layout.widget_proto)
        val bitmap = store.loadLastGood()
        if (bitmap != null) {
            remoteViews.setImageViewBitmap(R.id.widget_image, bitmap)
        } else {
            remoteViews.setImageViewResource(R.id.widget_image, android.R.color.transparent)
        }
        val error = store.lastError()
        if (error != null) {
            remoteViews.setViewVisibility(R.id.widget_badge, View.VISIBLE)
            remoteViews.setTextViewText(R.id.widget_badge, "\u26A0 $error")
        } else {
            remoteViews.setViewVisibility(R.id.widget_badge, View.GONE)
        }
        remoteViews.setOnClickPendingIntent(
            R.id.widget_root,
            RefreshScheduler.tapPendingIntent(context),
        )
        return remoteViews
    }
}
