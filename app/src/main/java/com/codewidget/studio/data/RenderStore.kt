package com.codewidget.studio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

/**
 * Phase 0 persistence: render attempt counter, last good bitmap and last error.
 * SharedPreferences are process-safe enough for the prototype and survive
 * process death and reboot.
 */
class RenderStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val lastGoodFile = File(appContext.filesDir, "last_good.png")

    fun nextAttemptId(): Int {
        val next = prefs.getInt(KEY_ATTEMPT, 0) + 1
        prefs.edit().putInt(KEY_ATTEMPT, next).apply()
        return next
    }

    fun saveSuccess(bitmap: Bitmap, renderId: Int, elapsedMs: Long) {
        FileOutputStream(lastGoodFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val now = System.currentTimeMillis()
        prefs.edit()
            .putInt(KEY_LAST_GOOD_ID, renderId)
            .putLong(KEY_LAST_UPDATED, now)
            .putLong(KEY_LAST_ELAPSED, elapsedMs)
            .remove(KEY_LAST_ERROR)
            .apply()
    }

    fun saveFailure(renderId: Int, reason: String, elapsedMs: Long) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_LAST_ERROR, "#$renderId $reason")
            .putLong(KEY_LAST_FAILED_AT, now)
            .apply()
    }

    fun loadLastGood(): Bitmap? =
        if (lastGoodFile.exists()) BitmapFactory.decodeFile(lastGoodFile.absolutePath) else null

    fun attemptCount(): Int = prefs.getInt(KEY_ATTEMPT, 0)
    fun lastGoodId(): Int = prefs.getInt(KEY_LAST_GOOD_ID, 0)
    fun lastError(): String? = prefs.getString(KEY_LAST_ERROR, null)
    fun lastUpdated(): Long = prefs.getLong(KEY_LAST_UPDATED, 0L)
    fun lastFailedAt(): Long = prefs.getLong(KEY_LAST_FAILED_AT, 0L)
    fun lastElapsedMs(): Long = prefs.getLong(KEY_LAST_ELAPSED, 0L)

    companion object {
        private const val PREFS = "cws_phase0"
        private const val KEY_ATTEMPT = "attempt"
        private const val KEY_LAST_GOOD_ID = "last_good_id"
        private const val KEY_LAST_ERROR = "last_error"
        private const val KEY_LAST_UPDATED = "last_updated"
        private const val KEY_LAST_FAILED_AT = "last_failed_at"
        private const val KEY_LAST_ELAPSED = "last_elapsed"
    }
}
