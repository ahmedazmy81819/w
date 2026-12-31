package com.codewidget.studio.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.codewidget.studio.engine.RenderWorker
import java.util.concurrent.TimeUnit

/**
 * Phase 0 test scheduler. The real 15/30/60 min scheduler comes in Phase 1.
 * The prototype uses one-shot inexact wake-up alarms every 15 s so the gate
 * test (20 refreshes in a row with screen off) finishes quickly.
 */
object RefreshScheduler {

    const val PROTO_INTERVAL_MS = 15_000L
    const val ALARM_REQUEST_CODE = 1001
    const val TAP_REQUEST_CODE = 1002

    fun enqueueRender(context: Context) {
        val request = OneTimeWorkRequestBuilder<RenderWorker>()
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueue(request)
    }

    fun scheduleNextAlarm(context: Context, delayMs: Long = PROTO_INTERVAL_MS) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.set(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delayMs,
            alarmPendingIntent(app),
        )
    }

    fun cancelAlarm(context: Context) {
        val app = context.applicationContext
        app.getSystemService(AlarmManager::class.java)?.cancel(alarmPendingIntent(app))
    }

    fun tapPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, RefreshReceiver::class.java).setAction(RefreshReceiver.ACTION_TAP)
        return PendingIntent.getBroadcast(
            context,
            TAP_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun alarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, RefreshReceiver::class.java).setAction(RefreshReceiver.ACTION_ALARM)
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
