<p align="center">
  <img src="docs/images/hero.png" alt="Pulsify" width="100%">
</p>

# <img src="design/logo_title.png" alt="Pulsify app icon" width="40" height="40" align="top"> Pulsify

**Dynamic Island for Android.** A small pill at the top of the screen that grows into a banner or a card for notifications, calls, music, charging, timers and live activities.

> **Version 1.4** (versionCode 4) · package `com.pulsify.app` · minSdk 26 (Android 8.0) · targetSdk / compileSdk 35 · English + Hindi · **no data collection; the only network access is an optional update check**

Pulsify is developed by [Sharda2004196](https://github.com/Sharda2004196) and is based on [Islandify](https://github.com/bughunter11/Islandify) by bughunter11, licensed under MIT.

## Contents

- [How the island works](#how-the-island-works)
- [What it can show](#what-it-can-show)
- [Idle card and focus timer](#idle-card-and-focus-timer)
- [Customization](#customization)
- [The app](#the-app)
- [Service health and HyperOS](#service-health-and-hyperos)
- [Privacy and permissions](#privacy-and-permissions)
- [Install and first run](#install-and-first-run)
- [Known limitations](#known-limitations)
- [Build from source](#build-from-source)
- [Project layout](#project-layout)
- [Tech stack](#tech-stack)
- [Contributing](#contributing)
- [License](#license)

<!-- SCREENSHOTS — drop fresh Pulsify screenshots into docs/images/ and uncomment this block
## Screenshots

<p align="center">
  <img src="docs/images/01.png" alt="Home" width="30%">
  <img src="docs/images/02.png" alt="Activities" width="30%">
  <img src="docs/images/03.png" alt="Customize" width="30%">
</p>
-->

## How the island works

There are four sizes:

| Level | What it looks like |
|---|---|
| Compact | The small pill. Shows the current activity's icon and a short label. |
| Banner | A slim pop-up with title, subtitle and icon. Used for one-off events. |
| Expanded | A card with more detail and buttons. |
| Large | A taller card with more text and larger artwork. |

When nothing is happening, the pill can stay on screen (the **idle pill**) and open a small pager. When an activity starts, the pill grows into the appropriate level; when it ends, it shrinks away. Expanded cards collapse automatically after a configurable delay (default 6 s; 0 disables it).

The island window is hosted by an accessibility service so it can sit **above** the status bar and receive taps there. If that service is not connected, a foreground service can show a fallback "draw over other apps" window below the status bar; taps in the status-bar strip are swallowed by SystemUI in that mode. The accessibility service does not read or record screen content.

A notification banner carries the source app's real launcher icon. While a banner is on screen, later banners wait in a short queue and a `+N` badge shows how many are waiting. Notifications can optionally stay on the island as a small pill until you tap, swipe, reply or mark them as read.

## What it can show

Every activity below has its own on/off switch in **Activities**. Apps can be blocked individually in **Apps**.

| Activity | What happens |
|---|---|
| Notifications | Banner with app icon, title and text. Expanded cards can offer inline Reply and Mark as read from the notification's own actions. Group summaries and media-transport notifications are skipped; ongoing/silent/service notifications require the "Silent & ongoing notifications" switch. |
| Music and media | Album art, accent colour derived from the art, playback controls, a waveform and a seek bar. Only playing sessions are preferred; blocked apps never appear. |
| Calls | Incoming, outgoing and ongoing calls. Answer and Decline are wired to the call notification's own actions when the dialer exposes them; no call-control permission is requested. |
| Charging | Banner with battery percentage when a charger is connected or removed. |
| Low battery | One warning at 20% and one at 10%, only while not charging. |
| Timer | Countdown for the in-app timer and for a countdown notification posted by a known Clock app. |
| Bluetooth and headphones | Banner when a Bluetooth device or wired headphones connect; the device name is shown when the phone provides it. |
| Silent, DND and flashlight | Banner when ringer mode, Do Not Disturb or the torch changes. The first state report after registration is treated as the current state, not a change. |
| Airplane mode | Banner when airplane mode turns on or off. |
| Location | Banner when location services turn on or off. |
| Wi-Fi | Banner when Wi‑Fi connects to or disconnects from a network. No extra permission — read from system broadcasts. |
| Screenshot | Banner when a screenshot is taken. Uses a HyperOS broadcast, so this works on HyperOS. |
| Downloads | Live progress banner for downloads and uploads read from progress notifications. |
| Navigation | Live directions from Google Maps, Waze or OsmAnd. |
| Delivery and rides | Live order/ride status from allow-listed delivery and ride apps. |
| Silent & ongoing notifications | Optional switch that also allows silent, ongoing and service notifications through. |

Live activities are detected from an allow-list of package names at the bottom of `IslandListener.kt`. Add packages there rather than matching app labels.

## Idle card and focus timer

Tap the idle pill (or an expanded card) to open the card. When no activity is active, the card is a three- or four-page pager:

| Page | Contents |
|---|---|
| Clock | Large time and date. |
| Calendar | A month grid with today highlighted; uses only `java.time`, no calendar permission and no event data. |
| Device stats | Storage free, memory free and uptime. |
| Focus timer | 25 / 50 / 5-minute presets or custom minutes with +/- buttons; start/cancel; a short beep at zero. |

Each page can be enabled or disabled in **Customize → Idle card pages**; at least one page is always shown. On the expanded idle card, swipe **up** for the next page and **down** for the previous one, with wrap-around. Tapping the dots jumps to a page. The interaction restarts the auto-collapse timer.

While a focus session runs, a small ring and time box is drawn to the left of the island **in the same overlay window**. The window is pre-sized so the pill stays centred and the box stays fully visible.

## Customization

All settings are stored in `SharedPreferences("pulsify")` and exposed as `StateFlow`s. Setters do not save automatically; the UI calls `save()` explicitly.

### Shape and placement

- Overall scale, width scale and height scale.
- Corner roundness.
- Left/right and up/down offsets in 1 dp steps, with a re-centre action for aligning with the camera cut-out.

### Island look

- Opacity: Default, 55%, 70%, 85%, 100%.
- Island-only themes: Obsidian, Evergreen, Graphite, Slate, Espresso and Custom (HSV hue, brightness and saturation). These colour the island independently of the app screens.
- Pill design finish: Default, Glass, Acrylic or Blur. These are simulated with translucency and gradient highlights — an overlay window cannot blur the content behind it.

### Behaviour and motion

- Auto-collapse delay for expanded cards.
- Always show the idle pill.
- Keep real notifications on the island until dismissed.
- Let the island use the app accent for its glow.
- Animation speed, accent glow on/off, and light haptic feedback on expand/collapse.

### Gestures

Each of the four swipe directions can be set independently to: do nothing, dismiss/hide, clear all pop-ups, open the card, open the source app, next track, previous track, or play/pause. Defaults are up = dismiss, down = nothing, left = next track, right = previous track. On the expanded idle card, up/down are reserved for paging.

### Per-activity styling

**Customize → Pop-ups & activities** lists every kind of island content. Pick one to change its banner length, height, text size, corner radius, show time, and card width/height. A "reset this banner" action restores defaults.

### App-wide

- Accent source: wallpaper colours (Material You) or a custom hue.
- App background: default, tinted, or custom hue/brightness/saturation.
- App theme: system, light, dark or AMOLED.
- Language: English or Hindi.
- Reset everything.

## The app

| Tab | Contents |
|---|---|
| Home | On/off switch, live preview (pill/banner/card with sample content), permission help, and "Test on the real island" buttons for messages, charging, timer, music, calls, earbuds, low battery and sample live activities. |
| Activities | One toggle per activity listed above. |
| Customize | Shape, island look, idle pages, animation, position, behaviour, gestures, accent, background, theme, language and reset. |
| Apps | Search installed apps (including system apps), block or allow each one, or allow/block all. `QUERY_ALL_PACKAGES` makes apps without a launcher icon visible here. |
| About | Version/build, device and system info, island state, updates (check/download), developer credit, setup status, gesture guide, permission help and links to the developer profile and source code. |

The first launch opens a short setup screen for the required permissions.

## Service health and HyperOS

- A boot receiver starts the foreground service when the island was left on, and nudges the notification listener to rebind.
- `IslandHealth` checks both system bindings every 30 seconds and on returning to the app.
- The notification listener is rebound on startup and every 30 minutes, and a liveness probe (`getActiveNotifications() != null`) detects a binding that still reports "connected" but no longer delivers callbacks.
- An accessibility failure shows an amber dot on the island, changes the always-on status notification, and raises a one-tap alert that opens Accessibility settings.
- A dead notification listener gets its own alert and status-notification text that opens Notification Access settings; it does not show the amber dot. On HyperOS a listener can remain listed as enabled while no longer being live. If notifications suddenly stop expanding the pill while accessibility is still on, re-enable **Notification access** for Pulsify in Settings.

## Privacy and permissions

Everything runs on device. Pulsify sends no data, has no analytics and no cloud services. Its only network use is an **optional update check** against the public GitHub releases API: a small GET about every 6 hours (and a manual "Check now" button), plus downloading the APK when you tap Download. Turn the check off in **About → Updates** for a fully offline app. It does not read or record the screen; the accessibility service exists only to host the overlay above the status bar.

| Permission / access | Why it is requested |
|---|---|
| Notification listener | Read notification events for messages, calls, media and live activities. |
| Accessibility service | Draw the island above the status bar so taps in that strip reach it. |
| Draw over other apps (`SYSTEM_ALERT_WINDOW`) | Fallback overlay when the accessibility service is not connected. |
| Post notifications / foreground service | The always-present "Pulsify is running" notification that keeps the island alive. |
| Nearby devices / Bluetooth | Read connected device names for the Bluetooth banner. |
| Ignore battery optimizations | Ask the system not to stop the island. |
| Query all packages | List apps in the Apps tab so they can be blocked. |
| Receive boot completed | Restart the watchdog after a reboot. |
| Internet (`INTERNET`) | Check GitHub for a new release and download its APK. Nothing is uploaded. |
| Install unknown apps (`REQUEST_INSTALL_PACKAGES`) | Open the downloaded APK with the system installer. Android 8+ asks you to allow this once in Settings. |

No camera, microphone, contacts, call-log, calendar-event or location permissions are requested. Answering and declining calls uses the notification's own buttons.

## Updates

**About → Updates** has a "Check for updates" switch (on by default), a "Check now" button, and a "Skip this version" action. In the background, the foreground service checks the GitHub releases API at most once every 6 hours and posts a notification when a newer version is found; tapping it opens the About tab. Downloading uses Android's `DownloadManager`, and when it finishes the system installer opens (you may first need to allow "Install unknown apps" for Pulsify). Updates install over the old version and keep your settings because the package name and signing key stay the same.

## Install and first run

1. Download the latest APK from [Releases](https://github.com/Sharda2004196/Pulsify/releases) and install it.
2. Open Pulsify and grant the requested access:
   - **Accessibility service** — draws the island above the status bar; it does not read your screen.
   - **Notification access** — lets the island see messages, calls and music.
   - **Show notifications** — the small "Pulsify is running" notification.
   - **Nearby devices** — optional, for Bluetooth device names.
   - **Battery: no restrictions** — reduces the chance of the system stopping the island.
3. If a switch is greyed out, open *App info → three-dot menu → Allow restricted settings* and return.

On HyperOS, battery managers may still stop background services. Use the health alert and the Notification Access toggle described above if the pill stops reacting.

## Known limitations

- Text drawn inside the island itself is English only; the rest of the app is English and Hindi.
- Real priority between concurrent activities is fixed in code: call > timer > live > download > media. It cannot be reordered in the UI.
- Answer and Decline buttons depend on the dialer exposing those actions in its call notification.
- Screenshot detection relies on a HyperOS broadcast and is not available on other ROMs.
- Lyrics are not supported; Android does not provide them to other apps.
- The calendar page is a month grid, not an event list; no calendar permission is requested.
- Camera cut-out alignment varies by phone; use the position offsets if the pill sits too high or low.
- There are no unit tests or instrumentation tests, and no CI.

## Build from source

Requirements: JDK 17, Android SDK 35, and `ANDROID_HOME` pointing at the SDK.

```bash
git clone https://github.com/Sharda2004196/Pulsify.git
cd Pulsify
./gradlew assembleRelease
```

On Windows use `.\gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

- The release build has minification and resource shrinking enabled.
- It is signed with the **debug** key so it installs without a keystore. Add a real signing configuration before publishing.
- Use the release build for performance checks; Compose is several times slower in debug builds.

## Project layout

```
app/src/main/java/com/pulsify/app/
  core/     settings (StateFlow + SharedPreferences), permissions, language wrapper
  island/   controller (single source of truth), notification listener, overlay,
            renderer, palette, health watchdog, boot receiver,
            accessibility and foreground services
  ui/       screens (Home, Activities, Customize, KindCustomize, Apps, About,
            Onboarding), shared components, theme and palette
app/src/main/res/
  values/strings.xml       English
  values-hi/strings.xml    Hindi
  drawable/                launcher icon vectors and status-bar icon
  mipmap-anydpi/           adaptive-icon entry points
```

There is no app-level ViewModel, DI framework, database or networking layer. Screens read the global settings flows directly.

## Tech stack

- Kotlin 2.0.21, Android Gradle Plugin 8.7.3, Gradle 8.9
- Jetpack Compose BOM 2025.05.01, Material 3, Material Icons Extended
- material-kolor 2.0.0 for HCT palettes from a seed colour
- AndroidX Core, Activity, Lifecycle, SavedState, SplashScreen and ProfileInstaller
- Kotlin Coroutines and StateFlow

## Contributing

Issues and pull requests are welcome. Add every new user-visible string to **both** `values/strings.xml` and `values-hi/strings.xml`. Add a new activity to `Trigger` and `IslandKind`, wire it in `IslandListener` or `IslandOverlay`, add a demo and a Home test button, and cover the new mode in `kindOf()` and the renderer.

## License

MIT, see [LICENSE](LICENSE). Based on Islandify © bughunter11.
