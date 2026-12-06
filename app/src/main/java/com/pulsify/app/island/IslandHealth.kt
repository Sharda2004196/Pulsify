package com.pulsify.app.island

import com.pulsify.app.R
import com.pulsify.app.core.IslandSettings
import com.pulsify.app.core.Perms

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay

/**
 * Watches the two system bindings the island depends on. HyperOS can leave the notification
 * listener "enabled" but unbound, and can switch accessibility off while the app is simply
 * running in the background. We cannot re-enable accessibility ourselves, but we can rebind the
 * listener and tell the user exactly what to do for the other one.
 */
object IslandHealth {
    /** True while a system binding the island needs is broken (drives the amber dot). */
    val degraded = MutableStateFlow(false)

    /** True while accessibility is off and the island is running in fallback mode. */
    val a11yDegraded = MutableStateFlow(false)

    /** True while notification access is enabled but the listener is unbound / dead. */
    val listenerDegraded = MutableStateFlow(false)

    private const val CHANNEL = "pulsify_health"
    private const val ID = 9001
    private const val LISTENER_ID = 9002
    private const val INTERVAL_MS = 30_000L
    // HyperOS can leave the listener "connected" while no callbacks are delivered. Rebind on a
    // slow interval as well, so a stale binding heals without the user noticing anything.
    private const val REBIND_EVERY_MS = 30L * 60 * 1000L
    private var lastRebind = 0L
    // A service that is enabled in Settings but not actually bound is broken too. Require a few
    // consecutive misses so a normal startup connection delay does not raise a false alert.
    private var a11yMisses = 0
    // Notification access can stay "enabled" while HyperOS leaves the service unbound. Only warn
    // after a couple of consecutive misses so a normal connection delay isn't a false alarm.
    private var listenerMisses = 0

    fun check(c: Context) {
        val a11ySettingOn = Perms.accessibilityOn(c)
        if (a11ySettingOn && IslandA11yService.connected.value) a11yMisses = 0
        else if (a11ySettingOn) a11yMisses++
        val a11yHealthy = a11ySettingOn && a11yMisses < 3
        val a11yBad = IslandSettings.enabled.value && !a11yHealthy
        a11yDegraded.value = a11yBad

        val listenerOn = Perms.listener(c)
        val listenerLive = IslandListener.trulyConnected()
        if (listenerOn && listenerLive) listenerMisses = 0
        else if (listenerOn) listenerMisses++
        val listenerBad = IslandSettings.enabled.value && (!listenerOn || listenerMisses >= 2)
        listenerDegraded.value = listenerBad

        // Only an accessibility failure shows the amber dot. Notification-listener trouble gets
        // its own alert / status-notification text instead.
        degraded.value = a11yBad

        if (!IslandSettings.enabled.value) {
            NotificationManagerCompat.from(c).cancel(ID)
            NotificationManagerCompat.from(c).cancel(LISTENER_ID)
            IslandService.refreshNotification()
            return
        }

        // "Registered but not bound" is only one failure mode. HyperOS also keeps the binding
        // reported as live while callbacks silently stop, so rebind on a slow interval too.
        if (listenerOn) {
            val now = android.os.SystemClock.elapsedRealtime()
            val stale = !IslandListener.connected.value || !listenerLive
            if (stale || now - lastRebind >= REBIND_EVERY_MS) {
                IslandListener.rebind(c)
                lastRebind = now
            }
        }

        if (a11yBad) warn(c) else NotificationManagerCompat.from(c).cancel(ID)
        if (listenerBad) warnListener(c) else NotificationManagerCompat.from(c).cancel(LISTENER_ID)
        IslandService.refreshNotification()
    }

    /** Runs from the foreground service, which is alive for as long as the island is on. */
    suspend fun watch(c: Context) {
        while (true) {
            check(c)
            delay(INTERVAL_MS)
        }
    }

    private fun channel(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                c.getString(R.string.health_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
        )
    }

    private fun warn(c: Context) {
        if (!Perms.post(c)) return
        channel(c)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0
        val open = PendingIntent.getActivity(
            c, 0, Perms.accessibilityIntent(c), flags
        )
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pulsify)
            .setContentTitle(c.getString(R.string.health_title))
            .setContentText(c.getString(R.string.health_body))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(ID, n) }
    }

    /** Notification access registered but unbound: tell the user exactly where to re-enable it. */
    private fun warnListener(c: Context) {
        if (!Perms.post(c)) return
        channel(c)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0
        val open = PendingIntent.getActivity(c, 1, Perms.listenerIntent(c), flags)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pulsify)
            .setContentTitle(c.getString(R.string.listener_health_title))
            .setContentText(c.getString(R.string.listener_health_body))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(LISTENER_ID, n) }
    }
}
