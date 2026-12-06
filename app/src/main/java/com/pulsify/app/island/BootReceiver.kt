package com.pulsify.app.island

import com.pulsify.app.core.IslandSettings
import com.pulsify.app.core.Perms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Starts the health watchdog right after boot when the island was left on.
 *
 * The accessibility service comes back on its own, but [IslandService] (which runs
 * [IslandHealth.watch]) previously started only when the app was opened. That left a window
 * after every reboot where a dead notification listener could not be detected or rebound.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.QUICKBOOT_POWERON"
        ) return

        val app = context.applicationContext
        IslandSettings.init(app)
        if (!IslandSettings.enabled.value) return

        runCatching {
            ContextCompat.startForegroundService(app, Intent(app, IslandService::class.java))
        }
        // The notification listener is bound by the system. Give it a nudge in case HyperOS
        // kept the "enabled" setting but did not rebind after the boot.
        if (Perms.listener(app)) IslandListener.rebind(app)
    }
}
