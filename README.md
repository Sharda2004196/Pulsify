# Pulsify

<p align="center">
  <img src="docs/images/hero.png" alt="Pulsify" width="100%">
</p>

**Dynamic Island for Android.** A small black pill at the top of the screen that grows into a banner or card for notifications, calls, music, charging, timers and live activities. Everything can be customized, and the app is available in **English and Hindi**.

Built with Kotlin, Jetpack Compose and Material 3. Offline by design — no INTERNET permission.

> Package: `com.pulsify.app` | Android 8.0+ (API 26) | Target SDK 35

Pulsify is developed by [Sharda2004196](https://github.com/Sharda2004196) and is based on [Islandify](https://github.com/bughunter11/Islandify) by bughunter11 (MIT licensed).

<!-- SCREENSHOTS — drop fresh Pulsify screenshots into docs/images/ and uncomment this block
## Screenshots

<p align="center">
  <img src="docs/images/01.png" alt="Home" width="30%">
  <img src="docs/images/02.png" alt="Activities" width="30%">
  <img src="docs/images/03.png" alt="Customize" width="30%">
</p>
-->

## What the island shows

All activities can be toggled individually in the **Activities** tab. Apps can be blocked in the **Apps** tab.

| Activity | What happens |
|---|---|
| Notifications | Pop-up banner with the source app's icon, title and text. Inline Reply and Mark as read work from the expanded card. |
| Music and media | Album art, accent color, playback controls, a waveform and a seek bar. |
| Calls | Incoming, outgoing and ongoing calls with Answer / Decline when the dialer exposes them. |
| Charging | Banner on plug in / unplug with battery percent. |
| Low battery | Warning at 20% and 10% while not charging. |
| Timer | In-app timer and countdown read from the Clock app's notification. |
| Bluetooth and headphones | Banner when Bluetooth devices or wired headphones connect. |
| Quick toggles | Silent, vibrate, Do Not Disturb, flashlight, airplane mode, location and screenshot. |
| Downloads | Live progress banner for downloads and uploads. |
| Navigation | Live directions from Google Maps, Waze and OsmAnd. |
| Delivery and rides | Live order / ride status from Zomato, Swiggy, Uber and similar apps. |
| Silent & ongoing notifications | Optional: also show silent, ongoing and service notifications. |

**Idle card.** Tap the idle pill to open a pager with Clock, Calendar, Device stats (storage / memory / uptime) and a Focus timer (25 / 50 / 5 presets or custom minutes). Swipe up for the next page, down for the previous one.

**Island look.** Six dark themes, opacity presets, accent colors, corner roundness, scale, position offsets and per-activity show time / sizing.

## Gestures

| Gesture | Default |
|---|---|
| Tap pill / banner | Expand into a card |
| Tap card | Open the source app |
| Long-press | Large card |
| Swipe up on idle card | Next page |
| Swipe down on idle card | Previous page |
| Swipe up elsewhere | Dismiss / hide |
| Swipe left / right | Next / previous track |

Swipe actions can be customized for each direction in **Customize**.

## The app

- **Home:** on/off switch, live preview, quick test buttons for the real island, and permission help.
- **Activities:** enable or disable each activity.
- **Customize:** shape, size, position, pop-ups, island theme/opacity, idle pages, gestures and behavior.
- **Apps:** search installed apps, show system apps, block or allow each one.
- **About:** setup status, device info, gestures, developer credit and help.

First launch opens a short permission setup screen.

## Install

1. Download the latest APK from the [Releases](../../releases) page and install it.
2. Open Pulsify and grant the requested permissions:
   - **Accessibility service** draws the island above the status bar so taps work; it does not read your screen.
   - **Notification access** lets the island see messages, calls and music.
   - **Show notifications** for the small "Pulsify is running" notification that keeps the island alive.
   - **Nearby devices (Bluetooth)** is optional, for earbud names.
   - **Battery: no restrictions** stops the system from closing the island.
3. If a switch is greyed out: *App info > three-dot menu > Allow restricted settings*.

On HyperOS, if notifications suddenly stop expanding the pill while accessibility is still on, re-enable **Notification access** for Pulsify in Settings. Pulsify also shows an alert when it detects a dead binding.

## Known limits

- Text drawn inside the island itself is English only; the rest of the app is English and Hindi.
- Answer / Mute / Speaker depend on the dialer exposing those notification actions.
- Screenshot detection uses a HyperOS broadcast, so it works on HyperOS but not on all ROMs.
- Lyrics are not supported; Android does not provide them to other apps.
- Camera cut-out alignment varies by phone; adjust the position sliders if needed.

## Build from source

Requirements: JDK 17 and Android SDK 35 (`ANDROID_HOME`).

```bash
git clone https://github.com/Sharda2004196/Pulsify.git
cd Pulsify
./gradlew assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`. The release build is signed with the debug key for testing; add a real signing config before publishing. Use a release build for performance checks — debug Compose is much slower.

## Tech stack

Kotlin 2.0.21, AGP 8.7.3, Gradle 8.9, Jetpack Compose (BOM 2025.05.01), Material 3, material-kolor, Kotlin Coroutines and StateFlow.

## Privacy

Everything runs on device. Pulsify does **not** request INTERNET permission, cannot send your notifications anywhere, and does not record your screen.

## License

MIT, see [LICENSE](LICENSE). Based on Islandify © bughunter11.
