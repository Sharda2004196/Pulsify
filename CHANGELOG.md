# Changelog

## Unreleased

- Rebranded the app as Pulsify with the new package `com.pulsify.app`. Existing Islandify settings do not carry over.
- Removed the Telegram promo link.
- Charging, low-battery, device, silent/DND and flashlight listeners are now only registered while their banner type is switched on, so a disabled feature no longer wakes the app.
- Album-art color extraction moved off the main thread.
- Playback position no longer re-emits the island state, so the pill stops recomposing every second while music plays. The seek bar reads the live position from the media session.
- Album art and the notification avatar's first letter are cached per value instead of rebuilt on every recomposition.

## 1.3

- Added baseline profile for smoother scrolling and a faster first launch.
- Settings are now saved in the background (debounced) and flushed when the app goes to the background.
- App icons for a first notification load off the main thread (no stutter).
- Larger app icon cache (24 -> 64).
- Island position watchdog polls less often when idle (battery).
- Backup export always includes the latest settings; import is no longer overwritten by a pending save.
- README: corrected target SDK (34), added what's new and a screenshot gallery.

## 1.2

- Previous release.
