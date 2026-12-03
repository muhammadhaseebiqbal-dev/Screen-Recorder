# Changelog

## 5.2

- Fixed: Startup permission flow now waits for Shizuku prompt before requesting other permissions; auto-grants supported permissions when Shizuku is granted.
- Fixed: “All permissions granted” notification now triggers only after automated privileged grant completion (not manual grants) and only once.
- Fixed: Dhizuku controls no longer depend on Shizuku/Root; capability gating allows Dhizuku-authorized features to be enabled independently.
- Fixed: Persistent floating launcher is isolated from Horizontal/Radial recording style; IDLE launcher stays the same simple ball in both styles.
- Fixed: Floating launcher dismiss target now uses precise circular hit-testing and clean circular red highlight.
- Improved: Radial recording control open/collapse animation smoother and more natural.
- Fixed: Renamed videos with non-English/Unicode names no longer disappear from the list; rename and listing now support MediaStore/SAF files correctly.
- Fixed: “All permissions granted” notification now shows once on first successful grant and does not reappear after dismiss.
- Improved: Radial floating control animation is smoother with no abrupt sideways jerk on open/expand.
- Fixed: Controls section last item now uses the correct last-item styling.
- Added: MIT license tag in About screen app info.
- Fixed: The configured countdown is now always visible over the current screen, uses a dark contrasting card, and starts recording immediately when disabled.
- Fixed: Recording start failures no longer crash or leave a bogus session; missing or expired projection tokens and failed capture displays are detected and rolled back cleanly.
- Fixed: A failed startup is no longer reported later as "Recording interrupted"; only sessions that actually reached capture can produce a recovery or removal notice.
- Fixed: An app update or process kill during recording is recovered on the next launch instead of leaving the next recording blocked.
- Added: Once Shizuku, Dhizuku, or Root access is granted, the app automatically grants its required runtime, overlay, notification, and privileged permissions where the selected backend supports them.
- Added: Dhizuku as a third privileged backend alongside Shizuku and Root, with permission requests, status reporting, and per-backend capability checks.
- Changed: The privileged backend row now scrolls horizontally and orders Shizuku, Dhizuku, then Root.
- Removed: The "Hide Floating Ball While Recording" option; the floating ball now always disappears while a countdown or recording is active.
- Fixed: The floating control bar and idle floating ball now follow their own toggles during recording, countdown, and after stopping.
- Fixed: Show taps is enabled only when the option is on and the system setting was previously off, then restored immediately when recording stops.
- Fixed: Show taps is left untouched when the option is off or Developer Options already had it enabled.
- Fixed: Hide status and navigation bars is applied through the privileged settings writer and the original policy is restored after recording.
- Fixed: Privileged settings and audio grants now report real command results instead of assuming success.
- Fixed: Restore commands now use the backend that started the recording.
- Fixed: Enhanced audio and direct recording are skipped when the selected backend cannot grant them.
- Fixed: Floating overlays now apply the saved light/dark theme and dynamic-color setting.
- Fixed: Show taps is restored on the next launch if a recording process dies before cleanup.
- Changed: Removed unused internal preference keys and a redundant Dhizuku permission helper.
- Changed: Theme mode now appears before dynamic colors in the appearance section.
- Fixed: The selected frame rate is clamped to the display refresh and encoder capability, and the capture keepalive now refreshes static frames at the requested rate so the final video keeps the chosen FPS.
- Fixed: Muxer finalization is guarded and idempotent; a failed finalize discards the unfinished session quietly instead of reporting the removed-video error.
- Fixed: The floating overlay now honors the radial or horizontal style immediately and exposes a visible close target during idle drag-to-dismiss.
- Added: A single notification confirms when automatic privileged permission grants complete.
