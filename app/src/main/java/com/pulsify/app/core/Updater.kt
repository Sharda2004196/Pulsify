package com.pulsify.app.core

import com.pulsify.app.R
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks the latest Pulsify GitHub release and offers to download its APK. This is the only
 * network feature in the app; no data is uploaded and no analytics are sent.
 *
 * The check is throttled to once every 6 hours (also when called from the existing foreground
 * service watchdog), so there is no extra alarm, job or background loop.
 */
data class ReleaseInfo(val tag: String, val version: String, val apkUrl: String)

object Updater {
    private const val PREFS = "pulsify_updater"
    private const val KEY_LAST_CHECK = "lastCheckMs"
    const val KEY_DOWNLOAD_ID = "downloadId"
    private const val KEY_DISMISSED = "dismissedVersion"
    const val CHANNEL = "pulsify_update"
    const val NOTIF_ID = 9101
    const val EXTRA_OPEN_UPDATE = "openUpdate"
    const val ACTION_INSTALL = "com.pulsify.app.INSTALL_UPDATE"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val RELEASES_URL =
        "https://api.github.com/repos/Sharda2004196/Pulsify/releases/latest"

    private val _available = MutableStateFlow<ReleaseInfo?>(null)
    val available: StateFlow<ReleaseInfo?> = _available
    private val _lastCheckOk = MutableStateFlow<Boolean?>(null)
    val lastCheckOk: StateFlow<Boolean?> = _lastCheckOk

    fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun installedVersion(c: Context): String = runCatching {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0"
    }.getOrDefault("0")

    /** Dot-separated numeric compare: 1.3 > 1.2 > 1.2.1? No: 1.2.1 > 1.2. */
    fun versionNewer(candidate: String, installed: String): Boolean {
        fun parts(s: String) = s.trim().removePrefix("v").split(".")
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Returns the release when a newer one was found. Safe to call every watchdog tick. */
    suspend fun check(c: Context, force: Boolean = false): ReleaseInfo? = withContext(Dispatchers.IO) {
        val prefs = prefs(c)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST_CHECK, 0L) < CHECK_INTERVAL_MS) {
            return@withContext _available.value
        }
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()

        runCatching {
            val conn = URL(RELEASES_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", "Pulsify/${installedVersion(c)}")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "")
            val version = tag.removePrefix("v")
            var apkUrl: String? = null
            json.optJSONArray("assets")?.let { assets ->
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url", "")
                        break
                    }
                }
            }
            if (version.isBlank() || apkUrl.isNullOrBlank()) return@runCatching null

            val installed = installedVersion(c)
            if (!versionNewer(version, installed)) {
                _available.value = null
                return@runCatching null
            }
            if (prefs.getString(KEY_DISMISSED, null) == version) return@runCatching null

            val release = ReleaseInfo(tag, version, apkUrl!!)
            _available.value = release
            postNotification(c, release)
            release
        }.onSuccess { _lastCheckOk.value = true }
            .onFailure { _lastCheckOk.value = false }
            .getOrNull()
    }

    fun dismiss(c: Context, version: String) {
        prefs(c).edit().putString(KEY_DISMISSED, version).apply()
        _available.value = null
    }

    fun startDownload(c: Context, release: ReleaseInfo) {
        val dm = c.getSystemService(DownloadManager::class.java) ?: return
        val req = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("Pulsify ${release.version}")
            .setDescription("Downloading the Pulsify update")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "Pulsify-${release.version}.apk"
            )
        val id = dm.enqueue(req)
        prefs(c).edit().putLong(KEY_DOWNLOAD_ID, id).apply()
    }

    private fun postNotification(c: Context, r: ReleaseInfo) {
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL, c.getString(R.string.update_channel), android.app.NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = c.getString(R.string.update_channel_desc) }
            c.getSystemService(android.app.NotificationManager::class.java)
                ?.createNotificationChannel(channel)
        }
        val launch = c.packageManager.getLaunchIntentForPackage(c.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE, true)
        } ?: return
        val pi = android.app.PendingIntent.getActivity(
            c, 9102, launch,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pulsify)
            .setContentTitle(c.getString(R.string.update_notif_title))
            .setContentText(c.getString(R.string.update_notif_body, r.version))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        nm.notify(NOTIF_ID, n)
    }
}

/** Launches the package installer when our APK download completes. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id == -1L || id != Updater.prefs(c).getLong(Updater.KEY_DOWNLOAD_ID, -1L)) return
        val dm = c.getSystemService(DownloadManager::class.java) ?: return
        val uri = dm.getUriForDownloadedFile(id) ?: return
        if (!Perms.canInstall(c)) {
            Perms.openInstallSettings(c)
            return
        }
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { c.startActivity(install) }
    }
}
