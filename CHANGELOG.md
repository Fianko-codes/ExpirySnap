# Changelog

## [1.0.0-beta01] — 2026-12-11 (versionCode 1)

First closed-beta release (signed APK).

### Features
- Manual food-item entry with edit, delete, mark consumed/discarded, search and undo.
- Camera scanning of printed dates with on-device ML Kit text recognition (offline, bundled model).
- Distinguishes EXP, USE BY and BEST BEFORE from MFG/packing dates; ambiguous dates require a choice.
- Mandatory confirmation before any detected date is saved.
- Reminders 7, 3 or 1 day before, or on the day; grouped and kept in sync with item changes.
- Local Room storage; no internet permission; cloud backup and device transfer disabled.
- Light and dark Material 3 themes; accessibility audit of touch targets and labels.

### Verification (this build)
- `./gradlew clean assembleDebug testDebugUnitTest lintDebug lintRelease assembleRelease`: success.
- Unit tests: 325 run, 0 failures, 0 skipped. Lint: 0 errors, 20 warnings (debug and release).
- `apksigner verify`: valid (APK Signature Scheme v2). Merged permissions: CAMERA, POST_NOTIFICATIONS,
  WAKE_LOCK, RECEIVE_BOOT_COMPLETED, plus the app's own signature permission.

### Known issues
- Launcher icon is still the Android Studio placeholder (see `docs/KNOWN_LIMITATIONS.md` A5).
- R8 minification is off; the APK is ~53 MB because it bundles every ABI.
- Installing over an earlier debug build fails (different signing key): uninstall the debug build
  first, which deletes its local items.
- See `docs/KNOWN_LIMITATIONS.md` for the full list.
