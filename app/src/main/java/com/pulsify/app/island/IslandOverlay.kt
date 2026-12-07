package com.pulsify.app.island

import com.pulsify.app.core.*

import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.NotificationManager
import android.graphics.PixelFormat
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.net.NetworkInfo
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Owns the island window (a ComposeView) for one host service.
 *
 * [windowType] decides where the window sits:
 *  - TYPE_ACCESSIBILITY_OVERLAY: ABOVE the status bar, so taps reach the island everywhere.
 *    Used by [IslandA11yService].
 *  - TYPE_APPLICATION_OVERLAY: Android places this BELOW the status bar window, so any tap
 *    inside the status bar strip is swallowed by SystemUI and never reaches the island.
 *    Only used as a fallback by [IslandService].
 *
 * Also listens for charging / Bluetooth / headphone events while the island is shown.
 */
/** HyperOS emits this when a screenshot is taken; no public Android broadcast exists. */
private const val SCREENSHOT_ACTION = "miui.intent.TAKE_SCREENSHOT"

class IslandOverlay(
    private val host: Context,
    private val windowType: Int,
) {
    private val wm = host.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density get() = host.resources.displayMetrics.density

    private var owner: OverlayOwner? = null
    private var scope: CoroutineScope? = null
    private var view: ComposeView? = null
    private var params: WindowManager.LayoutParams? = null
    private var heightJob: Job? = null
    // Which listeners are registered right now: only the ones whose banner type is switched on
    private var powerOn = false
    private var batteryOn = false
    private var soundOn = false
    private var systemOn = false
    private var deviceOn = false
    private var torchOn = false
    private var shotOn = false

    val shown: Boolean get() = view != null

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!IslandSettings.isOn(Trigger.Charging)) return
            val connected = when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> true
                Intent.ACTION_POWER_DISCONNECTED -> false
                else -> return
            }
            val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            IslandController.flash(IslandMode.Charging(pct, connected), 3500)
        }
    }

    /**
     * Low battery: warns once at 20% and once at 10%, only while not charging.
     * If the phone is already low when the island starts, nothing pops up (that is not a change).
     */
    private var batteryPrimed = false
    private var lowWarned = 100   // lowest step already shown (20 or 10), 100 = none

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            val pct = level * 100 / scale
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (plugged || pct > 20) {
                lowWarned = 100
                batteryPrimed = true
                return
            }
            val step = if (pct <= 10) 10 else 20
            if (!batteryPrimed) {
                batteryPrimed = true
                lowWarned = step
                return
            }
            if (step < lowWarned) {
                lowWarned = step
                if (IslandSettings.isOn(Trigger.Battery)) {
                    IslandController.flash(IslandMode.LowBattery(pct), 5000)
                }
            }
        }
    }

    /** Silent / vibrate (ringer) and Do Not Disturb. Both are readable without any permission. */
    private var lastRinger = -1
    private var lastFilter = -1
    private var lastAirplane = false
    private var lastLocation = false
    private var lastWifi = false
    private var lastScreenshot = 0L

    @Suppress("DEPRECATION")
    private fun locationOn(c: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 28) {
            runCatching { c.getSystemService(LocationManager::class.java)?.isLocationEnabled == true }
                .getOrDefault(false)
        } else {
            runCatching { Settings.Secure.getInt(c.contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0 }
                .getOrDefault(false)
        }

    /**
     * Wi-Fi connection state without ACCESS_NETWORK_STATE / ACCESS_WIFI_STATE: the sticky
     * WIFI_STATE_CHANGED broadcast reports whether Wi-Fi is on (no permission needed to receive).
     */
    @Suppress("DEPRECATION")
    private fun wifiEnabled(c: Context): Boolean = runCatching {
        c.registerReceiver(null, IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION))
            ?.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1) == WifiManager.WIFI_STATE_ENABLED
    }.getOrDefault(false)

    private val soundReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!IslandSettings.isOn(Trigger.Toggles)) return
            when (i.action) {
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    val mode = c.getSystemService(AudioManager::class.java)?.ringerMode ?: return
                    if (mode == lastRinger) return
                    lastRinger = mode
                    val m = when (mode) {
                        AudioManager.RINGER_MODE_SILENT -> IslandMode.Toggle(ToggleKind.Silent, true)
                        AudioManager.RINGER_MODE_VIBRATE -> IslandMode.Toggle(ToggleKind.Vibrate, true)
                        else -> IslandMode.Toggle(ToggleKind.Silent, false)
                    }
                    IslandController.flash(m, 2500)
                }
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                    val f = c.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter ?: return
                    if (f == lastFilter || f == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return
                    lastFilter = f
                    val on = f != NotificationManager.INTERRUPTION_FILTER_ALL
                    IslandController.flash(IslandMode.Toggle(ToggleKind.Dnd, on), 2500)
                }
            }
        }
    }

    /** Airplane mode + location + Wi-Fi, each with its own switch in the Activities tab. */
    @Suppress("DEPRECATION")
    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                    if (!IslandSettings.isOn(Trigger.Airplane)) return
                    val on = i.getBooleanExtra("state", false)
                    if (on == lastAirplane) return
                    lastAirplane = on
                    IslandController.flash(IslandMode.Toggle(ToggleKind.Airplane, on), 2500)
                }
                LocationManager.MODE_CHANGED_ACTION -> {
                    if (!IslandSettings.isOn(Trigger.Location)) return
                    val on = locationOn(c)
                    if (on == lastLocation) return
                    lastLocation = on
                    IslandController.flash(IslandMode.Toggle(ToggleKind.Location, on), 2500)
                }
                WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                    // Turning Wi-Fi off always means disconnected; avoid a second flash when the
                    // network-state broadcast follows. No ACCESS_WIFI_STATE needed to receive this.
                    if (!IslandSettings.isOn(Trigger.Wifi)) return
                    if (i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1) == WifiManager.WIFI_STATE_DISABLED && lastWifi) {
                        lastWifi = false
                        IslandController.flash(IslandMode.Toggle(ToggleKind.Wifi, false), 2500)
                    }
                }
                WifiManager.NETWORK_STATE_CHANGED_ACTION -> {
                    if (!IslandSettings.isOn(Trigger.Wifi)) return
                    val ni: NetworkInfo? = if (Build.VERSION.SDK_INT >= 33) {
                        i.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                    } else {
                        @Suppress("DEPRECATION") i.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO)
                    }
                    val on = ni?.isConnected == true
                    if (on == lastWifi) return
                    lastWifi = on
                    IslandController.flash(IslandMode.Toggle(ToggleKind.Wifi, on), 2500)
                }
            }
        }
    }

    /** HyperOS sends this from com.miui.screenshot (a system app, not uid 1000), so it must be exported. */
    private val screenshotReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!IslandSettings.isOn(Trigger.Screenshot)) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastScreenshot < 1500L) return   // one capture emits this twice
            lastScreenshot = now
            IslandController.flash(IslandMode.Toggle(ToggleKind.Screenshot, true), 2000)
        }
    }

    /** Flashlight. The first report per camera is the current state, not a change, so it is skipped. */
    private val torchStates = HashMap<String, Boolean>()
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            val prev = torchStates.put(cameraId, enabled)
            if (prev == null || prev == enabled) return
            if (IslandSettings.isOn(Trigger.Toggles)) {
                IslandController.flash(IslandMode.Toggle(ToggleKind.Flashlight, enabled), 2000)
            }
        }
    }

    /** Bluetooth connect + wired headphones. Reading the name needs BLUETOOTH_CONNECT (Android 12+). */
    private val deviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!IslandSettings.isOn(Trigger.Devices)) return
            when (i.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                        i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    val name = runCatching { dev?.name }.getOrNull() ?: "Bluetooth device"
                    val headphones = runCatching {
                        dev?.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
                    }.getOrDefault(false)
                    IslandController.flash(IslandMode.Device(name, headphones), 3500)
                }
                Intent.ACTION_HEADSET_PLUG -> if (i.getIntExtra("state", 0) == 1) {
                    IslandController.flash(
                        IslandMode.Device(i.getStringExtra("name") ?: "Wired headphones", true), 3000
                    )
                }
            }
        }
    }

    fun show() {
        if (view != null) return

        val o = OverlayOwner().also { it.create() }
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Android keeps the window centred as its width animates. Doing it ourselves in a
            // layout-change listener meant one wm.updateViewLayout() per animation frame, which
            // showed up as shake — especially with a slow spring where there are many frames.
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = (IslandSettings.offsetX.value * density).toInt()
            y = (IslandSettings.offsetY.value * density).toInt()
            // Let the window extend into the camera cutout area
            // The island sits at the top and the keyboard at the bottom, so never resize / pan for the IME
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val v = ComposeView(host).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent {
                IslandTheme {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    val mode by IslandController.mode.collectAsState()
                    val level by IslandController.level.collectAsState()
                    val scale by IslandSettings.scale.collectAsState()
                    val widthScale by IslandSettings.widthScale.collectAsState()
                    val heightScale by IslandSettings.heightScale.collectAsState()
                    val corner by IslandSettings.corner.collectAsState()
                    val speed by IslandSettings.animSpeed.collectAsState()
                    val glow by IslandSettings.glow.collectAsState()
                    val haptics by IslandSettings.haptics.collectAsState()
                    val useAppAccent by IslandSettings.islandAppAccent.collectAsState()
                    val replying by IslandController.replying.collectAsState()
                    val queued by IslandController.queued.collectAsState()
                    val secondary by IslandController.secondary.collectAsState()
                    val idlePill by IslandSettings.idlePill.collectAsState()
                    val degraded by IslandHealth.degraded.collectAsState()
                    // Nothing happening -> the island is not on screen at all.
                    // It grows out of the top when an activity starts and shrinks away when it ends.
                    val last = remember { LastMode() }
                    if (mode !is IslandMode.Idle) last.value = mode

                    // PRE-WARM: draw the island once, invisible and tiny, right after the window is added.
                    // The first real composition (icons, theme, springs) is what made the first call /
                    // notification lag. After 2 frames everything is already cached.
                    // Warm the card the user is actually about to expand, not a fixed Call card:
                    // a cold Expanded composition mid-animation is what made expand jitter while
                    // collapse (which only swaps in the cheap compact row) stayed smooth.
                    var warm by remember(mode::class) { mutableStateOf(false) }
                    if (!warm) {
                        LaunchedEffect(Unit) {
                            withFrameNanos { }
                            withFrameNanos { }
                            warm = true
                        }
                        Box(Modifier.size(1.dp).alpha(0f)) {
                            DynamicIslandUi(
                                mode = mode,
                                level = IslandLevel.Expanded,
                                onClick = {},
                            )
                        }
                    }

                    AnimatedVisibility(
                        // Idle pill stays on screen so there is always something to tap (time / date / battery)
                        visible = mode !is IslandMode.Idle || idlePill,
                        // Fast + snappy: no slow spring, appears almost instantly
                        enter = scaleIn(tween(140), 0.6f, TransformOrigin(0.5f, 0f)) + fadeIn(tween(90)),
                        exit = scaleOut(tween(160), 0.6f, TransformOrigin(0.5f, 0f)) + fadeOut(tween(140)),
                    ) {
                    DynamicIslandUi(
                        mode = if (mode is IslandMode.Idle && idlePill) mode else last.value,
                        level = level,
                        scale = scale,
                        widthScale = widthScale,
                        heightScale = heightScale,
                        cornerFactor = corner,
                        animSpeed = speed,
                        glow = glow,
                        haptics = haptics,
                        onClick = IslandController::toggle,
                        onLongPress = IslandController::large,
                        onDismiss = IslandController::dismiss,
                        onPrev = IslandController::prev,
                        onPlayPause = IslandController::playPause,
                        onNext = IslandController::next,
                        onSeek = IslandController::seekTo,
                        onAnswer = IslandController::answerCall,
                        onDecline = IslandController::declineCall,
                        onMarkRead = IslandController::markRead,
                        onReply = IslandController::startReply,
                        onSendReply = IslandController::sendReply,
                        onCancelReply = IslandController::cancelReply,
                        replying = replying,
                        onOpenMedia = IslandController::openMedia,
                        secondary = secondary,
                        queued = queued,
                        onSwipeSide = IslandController::skip,
                        onSwipe = IslandController::swipe,
                        appAccent = if (useAppAccent) MaterialTheme.colorScheme.primary else null,
                        onTargetHeight = ::applyTargetHeight,
                        degraded = degraded,
                    )
                    }
                    }
                }
            }
        }

        // Tap outside the island while typing = cancel the reply (needs FLAG_WATCH_OUTSIDE_TOUCH, set below)
        v.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) IslandController.cancelReply()
            false
        }

        val added = runCatching { wm.addView(v, lp) }
        if (added.isFailure) {
            // e.g. overlay permission revoked. Leave everything clean so show() can be retried.
            s.cancel()
            o.destroy()
            return
        }

        owner = o
        scope = s
        params = lp
        view = v
        syncReceivers()

        // A banner type switched off in Customize must not keep its listener (and wake-ups) alive
        s.launch {
            IslandSettings.triggers.collect { syncReceivers() }
        }

        // Replying needs the keyboard: make the window focusable only while the user is typing
        s.launch {
            IslandController.replying.collect { typing ->
                val p = params ?: return@collect
                val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                val w = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                p.flags = if (typing) (p.flags and f.inv()) or w else (p.flags or f) and w.inv()
                view?.let { runCatching { wm.updateViewLayout(it, p) } }
            }
        }

        // Sliders in the app move the island live
        s.launch {
            combine(IslandSettings.offsetX, IslandSettings.offsetY) { x, y -> x to y }
                .collect { applyPos() }
        }
    }

    /**
     * Give the window its final height before the island grows into it. A WRAP_CONTENT window
     * that grows every frame reallocates its surface, which showed up as shake during expansion;
     * shrinking only reuses the surface, so that is deferred until the collapse animation ends.
     */
    private fun applyTargetHeight(heightDp: Float, durationMs: Int) {
        val p = params ?: return
        val px = (heightDp * density).toInt().coerceAtLeast(1)
        if (p.height == px) return
        heightJob?.cancel()
        if (px >= p.height) {
            p.height = px
            runCatching { wm.updateViewLayout(view, p) }
        } else {
            heightJob = scope?.launch {
                delay((durationMs + 60).toLong())
                val cur = params ?: return@launch
                if (cur.height == px) return@launch
                cur.height = px
                runCatching { wm.updateViewLayout(view, cur) }
            }
        }
    }

    /** Apply the user's X/Y offsets; horizontal centering itself is handled by window gravity. */
    private fun applyPos() {
        val p = params ?: return
        // x is an offset from CENTER_HORIZONTAL now, not an absolute pixel position.
        // The focus box and the island are one centred layout; do not shift the window separately,
        // or the box ends up half off-screen.
        val nx = (IslandSettings.offsetX.value * density).toInt()
        val ny = (IslandSettings.offsetY.value * density).toInt()
        if (p.x != nx || p.y != ny) {
            p.x = nx
            p.y = ny
            runCatching { wm.updateViewLayout(view, p) }
        }
    }

    fun hide() {
        val v = view ?: return
        unregisterReceivers()
        heightJob?.cancel()
        heightJob = null
        scope?.cancel()
        scope = null
        runCatching { wm.removeView(v) }
        view = null
        params = null
        owner?.destroy()
        owner = null
    }

    /**
     * Registers only the listeners whose banner type is switched on, so a feature the user
     * disabled never wakes the app (flashlight, ringer, DND, headset, power, battery).
     * Runs on show() and again whenever the trigger list changes.
     */
    private fun syncReceivers() {
        if (view == null) return

        // Charging / unplugged
        val wantPower = IslandSettings.isOn(Trigger.Charging)
        if (wantPower != powerOn) {
            powerOn = wantPower
            if (wantPower) {
                ContextCompat.registerReceiver(
                    host, powerReceiver,
                    IntentFilter().apply {
                        addAction(Intent.ACTION_POWER_CONNECTED)
                        addAction(Intent.ACTION_POWER_DISCONNECTED)
                    },
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else runCatching { host.unregisterReceiver(powerReceiver) }
        }

        // Low battery
        val wantBattery = IslandSettings.isOn(Trigger.Battery)
        if (wantBattery != batteryOn) {
            batteryOn = wantBattery
            if (wantBattery) {
                // The first (sticky) broadcast is the current level: it primes, it does not warn
                batteryPrimed = false
                lowWarned = 100
                ContextCompat.registerReceiver(
                    host, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else runCatching { host.unregisterReceiver(batteryReceiver) }
        }

        // Bluetooth / wired headphones
        val wantDevice = IslandSettings.isOn(Trigger.Devices)
        if (wantDevice != deviceOn) {
            deviceOn = wantDevice
            if (wantDevice) {
                ContextCompat.registerReceiver(
                    host, deviceReceiver,
                    IntentFilter().apply {
                        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                        addAction(Intent.ACTION_HEADSET_PLUG)
                    },
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else runCatching { host.unregisterReceiver(deviceReceiver) }
        }

        // Silent / vibrate / DND: remember the current state first, so only real changes show up
        val wantSound = IslandSettings.isOn(Trigger.Toggles)
        if (wantSound != soundOn) {
            soundOn = wantSound
            if (wantSound) {
                lastRinger = runCatching { host.getSystemService(AudioManager::class.java).ringerMode }.getOrDefault(-1)
                lastFilter = runCatching {
                    host.getSystemService(NotificationManager::class.java).currentInterruptionFilter
                }.getOrDefault(-1)
                ContextCompat.registerReceiver(
                    host, soundReceiver,
                    IntentFilter().apply {
                        addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                        addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
                    },
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else runCatching { host.unregisterReceiver(soundReceiver) }
        }

        // Airplane mode + location + Wi-Fi: prime current state so only real changes pop up.
        val wantSystem = IslandSettings.isOn(Trigger.Airplane) ||
            IslandSettings.isOn(Trigger.Location) || IslandSettings.isOn(Trigger.Wifi)
        if (wantSystem != systemOn) {
            systemOn = wantSystem
            if (wantSystem) {
                lastAirplane = runCatching {
                    Settings.Global.getInt(host.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
                }.getOrDefault(false)
                lastLocation = locationOn(host)
                lastWifi = wifiEnabled(host)
                ContextCompat.registerReceiver(
                    host, systemReceiver,
                    IntentFilter().apply {
                        addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                        addAction(LocationManager.MODE_CHANGED_ACTION)
                        addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                        addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
                    },
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else runCatching { host.unregisterReceiver(systemReceiver) }
        }

        // Screenshots: HyperOS broadcasts from a system app (uid 10007), so exported is required.
        val wantShot = IslandSettings.isOn(Trigger.Screenshot)
        if (wantShot != shotOn) {
            shotOn = wantShot
            if (wantShot) {
                ContextCompat.registerReceiver(
                    host, screenshotReceiver, IntentFilter(SCREENSHOT_ACTION),
                    ContextCompat.RECEIVER_EXPORTED
                )
            } else runCatching { host.unregisterReceiver(screenshotReceiver) }
        }

        // Flashlight: the first report per camera is the current state, not a change
        val wantTorch = IslandSettings.isOn(Trigger.Toggles)
        if (wantTorch != torchOn) {
            torchOn = wantTorch
            if (wantTorch) {
                torchStates.clear()
                runCatching {
                    host.getSystemService(CameraManager::class.java)
                        .registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
                }
            } else {
                runCatching { host.getSystemService(CameraManager::class.java).unregisterTorchCallback(torchCallback) }
                torchStates.clear()
            }
        }
    }

    private fun unregisterReceivers() {
        if (powerOn) runCatching { host.unregisterReceiver(powerReceiver) }
        if (deviceOn) runCatching { host.unregisterReceiver(deviceReceiver) }
        if (batteryOn) runCatching { host.unregisterReceiver(batteryReceiver) }
        if (soundOn) runCatching { host.unregisterReceiver(soundReceiver) }
        if (systemOn) runCatching { host.unregisterReceiver(systemReceiver) }
        if (shotOn) runCatching { host.unregisterReceiver(screenshotReceiver) }
        if (torchOn) runCatching { host.getSystemService(CameraManager::class.java).unregisterTorchCallback(torchCallback) }
        powerOn = false
        batteryOn = false
        soundOn = false
        systemOn = false
        deviceOn = false
        torchOn = false
        shotOn = false
    }
}

/** Gives Compose (running inside a service window) a lifecycle / saved-state / view-model owner. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry

    fun create() {
        ssc.performAttach()
        ssc.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/** Remembers the last real activity so the island can still draw it while it animates away. */
private class LastMode {
    var value: IslandMode = IslandMode.Idle
}
