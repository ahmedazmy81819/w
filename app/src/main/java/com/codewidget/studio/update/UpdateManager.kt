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
    private const val MAX_DOWNLOAD_ATTEMPTS = 4
    private const val MAX_MANIFEST_ATTEMPTS = 3

    private val json = Json { ignoreUnknownKeys = true }

    fun apkFile(context: Context): File =
        File(File(context.applicationContext.filesDir, "updates"), APK_NAME)

    suspend fun checkAndDownload(context: Context): UpdateStatus = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        try {
            val manifest = fetchManifestWithFallback()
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
            downloadWithRetry(app, apkUrls(manifest.apkUrl), part, manifest)
            val actual = sha256(part)
            if (manifest.sha256.isNotBlank() &&
                !actual.equals(manifest.sha256, ignoreCase = true)
            ) {
                part.delete()
                error("checksum mismatch (got $actual, expected ${manifest.sha256})")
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
                "Update check failed: ${describe(t)}",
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

    private fun describe(t: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = t
        var depth = 0
        while (current != null && depth < 4) {
            val text = "${current.javaClass.simpleName}: ${current.message ?: "no message"}"
            if (parts.none { it == text }) parts.add(text)
            current = current.cause
            depth++
        }
        return parts.joinToString(" <- ")
    }

    private fun manifestUrls(): List<String> {
        val stamp = System.currentTimeMillis() / 60_000
        val base = listOf(
            MANIFEST_URL,
            "https://github.com/ahmedazmy81819/w/raw/refs/heads/main/update.json",
            "https://cdn.jsdelivr.net/gh/ahmedazmy81819/w@main/update.json",
        )
        return base.map { "$it?t=$stamp" }
    }

    /** APK candidates: the manifest URL plus a GitHub web mirror of the same file. */
    private fun apkUrls(apkUrl: String): List<String> {
        val urls = mutableListOf(apkUrl)
        val prefix = "https://raw.githubusercontent.com/ahmedazmy81819/w/main/"
        if (apkUrl.startsWith(prefix)) {
            val name = apkUrl.removePrefix(prefix)
            urls.add("https://github.com/ahmedazmy81819/w/raw/refs/heads/main/$name")
        }
        return urls
    }

    private fun fetchManifestWithFallback(): UpdateManifest {
        val errors = mutableListOf<String>()
        for (url in manifestUrls()) {
            var attempt = 1
            while (attempt <= MAX_MANIFEST_ATTEMPTS) {
                try {
                    return fetchManifest(url)
                } catch (t: Throwable) {
                    if (attempt == MAX_MANIFEST_ATTEMPTS) {
                        errors.add("$url -> ${describe(t)}")
                    }
                }
                attempt++
            }
        }
        error("all manifest URLs failed: ${errors.joinToString(" | ")}")
    }

    private fun fetchManifest(url: String): UpdateManifest {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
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

    /**
     * Downloads the APK to [part]. The partial file is kept between attempts
     * and resumed with a Range request, so a dropped connection does not
     * restart the whole 35 MB download.
     */
    private fun downloadWithRetry(
        context: Context,
        urls: List<String>,
        part: File,
        manifest: UpdateManifest,
    ) {
        val errors = mutableListOf<String>()
        for (attempt in 1..MAX_DOWNLOAD_ATTEMPTS) {
            for (url in urls) {
                try {
                    downloadAttempt(context, url, part, manifest)
                    return
                } catch (t: Throwable) {
                    errors.add("try $attempt $url -> ${describe(t)}")
                }
            }
        }
        part.delete()
        error("download failed: ${errors.takeLast(3).joinToString(" | ")}")
    }

    private fun downloadAttempt(
        context: Context,
        url: String,
        part: File,
        manifest: UpdateManifest,
    ) {
        var existing = if (part.exists()) part.length() else 0L
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Cache-Control", "no-cache")
            if (existing > 0) {
                connection.setRequestProperty("Range", "bytes=$existing-")
            }
            val code = connection.responseCode
            if (code != 200 && code != 206) {
                error("download HTTP $code")
            }
            if (code == 200) {
                // Server sent the whole file from byte 0.
                existing = 0
                part.delete()
            }
            val length = connection.contentLengthLong
            val total = when {
                code == 206 -> connection.getHeaderField("Content-Range")
                    ?.substringAfterLast('/')
                    ?.toLongOrNull()
                    ?: (if (length > 0) existing + length else 0L)
                else -> if (length > 0) length else 0L
            }
            var written = existing
            var lastReport = 0L
            connection.inputStream.use { input ->
                java.io.FileOutputStream(part, existing > 0).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 700) {
                            lastReport = now
                            setStatus(
                                context,
                                UpdateStatus(
                                    UpdateState.DOWNLOADING,
                                    manifest.versionCode,
                                    manifest.versionName,
                                    "Downloading ${manifest.versionName} " +
                                        progressText(written, total),
                                ),
                            )
                        }
                    }
                }
            }
            if (total > 0 && written != total) {
                error("short download $written/$total bytes")
            }
            if (written <= 0) error("empty download")
        } finally {
            connection.disconnect()
        }
    }

    private fun progressText(written: Long, total: Long): String {
        if (total <= 0) return "${mb(written)} MB"
        val percent = (written * 100 / total).toInt()
        return "$percent% (${mb(written)}/${mb(total)} MB)"
    }

    private fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f", bytes / 1048576.0)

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
