package com.pulsify.app.island

import com.pulsify.app.MainActivity
import com.pulsify.app.R
import com.pulsify.app.core.*

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps Pulsify alive and shows the "running" notification.
 *
 * The island window itself is normally hosted by [IslandA11yService] (above the status bar,
 * taps work). Only when that service is not connected does this service show the older
 * "draw over other apps" window as a fallback.
 */
class IslandService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fallback: IslandOverlay? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        IslandSettings.init(this)
        IslandController.attach(this)
        startAsForeground()

        val o = IslandOverlay(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        fallback = o
        scope.launch {
            IslandA11yService.connected.collect { a11y ->
                if (a11y || !Perms.overlay(this@IslandService)) o.hide() else o.show()
            }
        }
        scope.launch { IslandHealth.watch(this@IslandService) }
        // Update checks piggyback on this already-running service: one throttled HTTP GET at most
        // every 6 hours, no extra alarm or job. The toggle is read on every tick so opting out
        // takes effect immediately without restarting the service.
        scope.launch {
            while (true) {
                if (IslandSettings.autoUpdate.value) Updater.check(this@IslandService)
                delay(60_000L)
            }
        }
        running.value = true
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            }
        )
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else startForeground(NOTIF_ID, n)
    }

    private fun buildNotification(): Notification {
        val a11yBad = IslandHealth.a11yDegraded.value
        val listenerBad = IslandHealth.listenerDegraded.value && !a11yBad
        val target = if (a11yBad) Perms.accessibilityIntent(this)
        else if (listenerBad) Perms.listenerIntent(this)
        else Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(
            this, 0, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pulsify)
            .setColor(0xFF7B3DF5.toInt())
            .setContentTitle(getString(when {
                a11yBad -> R.string.notif_degraded_title
                listenerBad -> R.string.notif_listener_title
                else -> R.string.notif_title
            }))
            .setContentText(getString(when {
                a11yBad -> R.string.notif_degraded_text
                listenerBad -> R.string.notif_listener_text
                else -> R.string.notif_text
            }))
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setShowWhen(false)
            .setSilent(true)
            .build()
    }

    /** Keep the always-present notification in sync with the accessibility health state. */
    private fun refreshNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        }
    }

    override fun onDestroy() {
        scope.cancel()
        fallback?.hide()
        fallback = null
        running.value = false
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "pulsify_status"
        private const val NOTIF_ID = 2
        private var instance: IslandService? = null

        /** Update the always-present notification when accessibility health changes. */
        fun refreshNotification() { instance?.refreshNotification() }

        /** The app's on/off switch reads the island's real state from here. */
        val running = MutableStateFlow(false)

        /**
         * True while the island is really on: switched on in the app AND hosted by this service
         * or by the accessibility service. After a reboot only the accessibility service is up
         * (this service starts when the app is opened), so the switch must not depend on [running] alone.
         */
        val active: Flow<Boolean> = combine(
            IslandSettings.enabled, running, IslandA11yService.connected
        ) { enabled, svc, a11y -> enabled && (svc || a11y) }

        fun isActive(): Boolean =
            IslandSettings.enabled.value && (running.value || IslandA11yService.connected.value)
    }
}
