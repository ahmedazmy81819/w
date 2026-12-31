package com.codewidget.studio.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.codewidget.studio.BuildConfig
import com.codewidget.studio.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class UpdateState { IDLE, DOWNLOADING, READY, UP_TO_DATE, ERROR }

data class UpdateStatus(
    val state: UpdateState,
    val versionCode: Int,
    val versionName: String,
    val message: String,
)

/**
 * Checks update.json in the GitHub repository. If the manifest has a newer
 * versionCode than this build, the APK is downloaded to app storage, checked
 * against sha256, and announced with a notification. The user only has to
 * confirm the Android install dialog.
 */
object UpdateManager {

    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/ahmedazmy81819/w/main/update.json"
    const val EXTRA_INSTALL_UPDATE = "com.codewidget.studio.extra.INSTALL_UPDATE"

    private const val PREFS = "cws_update"
    private const val CHANNEL_ID = "cws_updates"
    private const val NOTIFICATION_ID = 2001
    private const val APK_NAME = "update.apk"

    private val json = Json { ignoreUnknownKeys = true }

    fun apkFile(context: Context): File =
        File(File(context.applicationContext.filesDir, "updates"), APK_NAME)

    suspend fun checkAndDownload(context: Context): UpdateStatus = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        try {
            val manifest = fetchManifest()
            if (!manifest.isNewerThan(BuildConfig.VERSION_CODE)) {
                apkFile(app).delete()
                val status = UpdateStatus(
                    UpdateState.UP_TO_DATE,
                    manifest.versionCode,
                    manifest.versionName,
                    "Up to date (latest ${manifest.versionName})",
                )
                setStatus(app, status)
                return@withContext status
            }

            setStatus(
                app,
                UpdateStatus(
                    UpdateState.DOWNLOADING,
                    manifest.versionCode,
                    manifest.versionName,
                    "Downloading ${manifest.versionName}...",
                ),
            )

            val target = apkFile(app)
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, "$APK_NAME.part")
            part.delete()
            download(manifest.apkUrl, part)
            if (manifest.sha256.isNotBlank() &&
                !sha256(part).equals(manifest.sha256, ignoreCase = true)
            ) {
                part.delete()
                error("checksum mismatch")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.delete()
                error("cannot save apk")
            }

            val status = UpdateStatus(
                UpdateState.READY,
                manifest.versionCode,
                manifest.versionName,
                "Update ${manifest.versionName} ready to install",
            )
            setStatus(app, status)
            notifyReady(app, manifest)
            status
        } catch (t: Throwable) {
            val status = UpdateStatus(
                UpdateState.ERROR,
                0,
                "",
                "Update check failed: ${t.javaClass.simpleName}: ${t.message ?: "no message"}",
            )
            setStatus(app, status)
            status
        }
    }

    fun status(context: Context): UpdateStatus {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val state = runCatching {
            UpdateState.valueOf(prefs.getString("state", UpdateState.IDLE.name)!!)
        }.getOrDefault(UpdateState.IDLE)
        return UpdateStatus(
            state = state,
            versionCode = prefs.getInt("versionCode", 0),
            versionName = prefs.getString("versionName", "") ?: "",
            message = prefs.getString("message", "Not checked yet") ?: "Not checked yet",
        )
    }

    fun canInstallPackages(context: Context): Boolean =
        context.applicationContext.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.applicationContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun installIntent(context: Context): Intent? {
        val app = context.applicationContext
        val file = apkFile(app)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun setStatus(context: Context, status: UpdateStatus) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("state", status.state.name)
            .putInt("versionCode", status.versionCode)
            .putString("versionName", status.versionName)
            .putString("message", status.message)
            .apply()
    }

    private fun fetchManifest(): UpdateManifest {
        val url = URL("$MANIFEST_URL?t=${System.currentTimeMillis() / 60_000}")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-cache")
            if (connection.responseCode != 200) {
                error("HTTP ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val manifest = json.decodeFromString<UpdateManifest>(body)
            if (!manifest.apkUrl.startsWith("https://")) error("bad apk url")
            return manifest
        } finally {
            connection.disconnect()
        }
    }

    private fun download(url: String, target: File) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            if (connection.responseCode != 200) {
                error("download HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        } finally {
            connection.disconnect()
        }
        if (target.length() <= 0L) error("empty download")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun notifyReady(context: Context, manifest: UpdateManifest) {
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "App updates",
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_INSTALL_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("CodeWidget Studio update")
            .setContentText("Version ${manifest.versionName} is ready. Tap to install.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }
}
