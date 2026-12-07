# Changelog

## 1.4 (2026-12-07)

- Fixed app icons falling back to a letter avatar after a fresh install: the Activity now attaches the controller before previews resolve icons, and failed icon lookups are no longer cached.

## 1.3 (2026-12-07)

- Rebranded the app as Pulsify with the new package `com.pulsify.app`. Existing Islandify settings do not carry over.
- Added pill design finishes: Default, Glass, Acrylic and Blur, layered over the island theme and opacity.
- Added Wi-Fi connect/disconnect banners with their own Activities toggle.
- Added in-app update checks against GitHub Releases: optional on/off switch (on by default), background notification when a new version appears, and download/install from inside the app. This is the app's only network use; no data is collected.
- Release builds now use a dedicated Pulsify release keystore instead of the debug key.
- Hardened service health: boot receiver restarts the watchdog after a reboot, and a stale notification listener is rebound and gets its own alert.
- Home, Customize and About demo notifications use the real WhatsApp launcher icon.
- Performance: trigger-gated listeners, album-art accent and app icon resolved off the main thread, no recomposition on playback-position-only changes, cached art and BreakIterator.
- README and repo assets updated: new icon, new hero, accurate feature list.

## 1.2

- First public Pulsify release on GitHub.
