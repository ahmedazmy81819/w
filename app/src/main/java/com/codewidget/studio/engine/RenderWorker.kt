package com.codewidget.studio.engine

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.codewidget.studio.data.RenderStore
import com.codewidget.studio.widget.WidgetManager

/**
 * The only Phase 0 render entry point. Renders every placed prototype widget
 * with its own options size and updates all of them afterwards.
 */
class RenderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val widgetManager = WidgetManager(context)
        val widgetIds = widgetManager.widgetIds()
        if (widgetIds.isEmpty()) return Result.success()

        val store = RenderStore(context)
        for (widgetId in widgetIds) {
            val (widthDp, heightDp) = widgetManager.sizeDp(widgetId)
            val renderId = store.nextAttemptId()
            when (val result = RenderEngine.render(context, renderId, widthDp, heightDp)) {
                is RenderResult.Success -> store.saveSuccess(result.bitmap, renderId, result.elapsedMs)
                is RenderResult.Failure -> store.saveFailure(renderId, result.reason, result.elapsedMs)
            }
        }
        widgetManager.updateAllWidgets()
        return Result.success()
    }
}
