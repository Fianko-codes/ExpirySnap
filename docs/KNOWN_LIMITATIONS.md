# Known limitations — ExpirySnap 1.0 (beta candidate)

What ExpirySnap does not do, or does only approximately, as of milestone 4. Each entry says what the
user sees and what to do about it. Severity: **High** = could mislead about a date or lose data;
**Medium** = noticeable but recoverable; **Low** = cosmetic or rare.

## Data and backup

| # | Limitation | Severity | User impact / workaround |
|---|---|---|---|
| D1 | **No backup or transfer.** Android cloud backup and device-to-device transfer are both turned off (`allowBackup=false` plus explicit `data_extraction_rules.xml`/`backup_rules.xml` exclusions). | Medium | Items and settings are not restored after a factory reset, on a new phone, or after reinstalling. There is no export. This is the intended local-only policy for v1. |
| D2 | **Manufacturer migration tools are untested.** Exclusions apply to Android's own backup and transfer. OEM tools (e.g. Xiaomi/HyperOS backup, Samsung Smart Switch) or root/system-level backups may copy app data in their own way. | Low | Data might be copied by such tools, or might not. Not verified on any OEM tool. |
| D3 | **Cross-platform (Android→iOS) transfer**, available from Android 16 QPR2, has no `<cross-platform-transfer>` section in the rules. There is no iOS app to receive data. | Low | None expected; revisit if an iOS app is ever built. |
| D4 | **Existing cloud backups** made by earlier builds (which had `allowBackup=true`) are not deleted by this version. | Low | Such a backup may remain in the user's Google account until Google removes it. Only matters for testers who installed earlier builds. |

## Scanning and date reading

| # | Limitation | Severity | User impact / workaround |
|---|---|---|---|
| S1 | **Real-package accuracy is not yet measured.** Parser tests and on-device tests use synthetic text and rendered images. See `OCR_FIELD_TEST_PROTOCOL.md` (not yet run). | High | Treat every scanned date as a suggestion; the confirmation step is mandatory. |
| S2 | **Relative dates are not supported** ("BEST BEFORE 6 MONTHS FROM MFG"). The label is set aside so the manufacture date is never proposed as the best-before date. | Medium | The user sees "Only a manufacturing date found" (or an unlabelled date to review) and enters the date by hand. |
| S3 | **Two-digit years are read as 20xx** and always shown with "The year was printed with two digits… Check it." | Medium | Correct for virtually all current food dates. A year-first two-digit format (YY/MM/DD, used in some countries) is read as DD/MM/YY and can give a wrong date; the warning asks the user to check. |
| S4 | **An unlabelled "08/26"** (month and two-digit year) is ignored, since it is as likely a size, ratio or code. With a label (EXP 08/26) it is offered as a month to clarify. | Low | User enters the date by hand if only an unlabelled MM/YY is printed. |
| S5 | **Day/month order** is never guessed from the phone's locale. Ambiguous dates (03/04/2027) must be clarified unless another date on the pack settles it. | Low | One extra tap. Intentional. |
| S6 | **Latin script only.** The bundled ML Kit model reads Latin-script text; month names in other scripts are not recognised. | Medium | Enter the date by hand. |
| S7 | **The frame is only an aiming guide.** The whole photo is read; text outside the frame is used too (this helps pair dates with labels). The on-screen hint says so. | Low | — |
| S8 | **Rejected dates can still use up a label** in rare layouts such as "EXP 31/02/2027 01/02/2027" (the valid second date is then unlabelled and needs review). | Low | Shown for review rather than as a confident result. |
| S9 | Dot-matrix, embossed and laser-etched dates are often hard for OCR. | Medium | Retry with the torch, or enter manually. |
| S10 | **Scanner memory.** The first scan loads ML Kit's model (native heap ~20 → ~89 MB on a POCO X6). It stays flat across later scans and falls to ~38 MB when the scanner closes; the ~16 MB kept is ML Kit's runtime, loaded once per process. An emulator showed slow per-scan creep that real hardware did not. | Low | No action needed; re-check on a low-RAM device. |

## Reminders and notifications

| # | Limitation | Severity | User impact / workaround |
|---|---|---|---|
| R1 | **Timing is approximate.** The check runs about every 12 hours through WorkManager; Android may defer it (Doze, battery saver). | Medium | A reminder can arrive hours later than the threshold day begins. Stated in Settings. |
| R2 | **Aggressive battery management** (e.g. Xiaomi/HyperOS "Autostart" off, or a force-stopped app) can stop background work until the app is opened again. | Medium | Reminders may not arrive. Users may need to allow background activity for ExpirySnap. Not yet documented in-app. |
| R3 | **Relative wording ages.** A reminder that said "tomorrow" still says so the next day if left in the shade (Android notifications are static). | Low | The next check posts the closer threshold, which replaces it. |
| R4 | **Undo doesn't bring back a notification.** Consuming/deleting an item removes its reminder; undoing restores the item but not the notification already removed. The item stays eligible for its next, closer reminder. | Low | Intentional: the user has just seen it. |
| R5 | **Notifications from the previous build** (before M4) carry no item details. When any item changes, an old grouped reminder is removed rather than rewritten. | Low | One-time, only for upgraders with a reminder still showing. |
| R6 | **Permission prompt edge case (Android 13+).** Android reports "never asked" and "denied for good" identically. After a prompt is answered with no option to ask again, the next tap opens system settings. Dismissing the very first prompt (tapping outside it) looks the same, so it also leads to settings, where notifications can still be allowed. If permission was revoked in system settings after being granted, the first "Allow" tap may show nothing (Android declines silently); the next tap opens settings. | Low | Recovery through system settings always works; the app never re-prompts on launch. |
| R7 | Notification text includes item names and may be visible on the lock screen depending on system settings. | Low | Users control this in Android notification settings. |
| R8 | **Android applies notification posts and cancels asynchronously.** To avoid missing a just-posted reminder, the app trusts its own posts and cancels for 3 seconds over Android's list. If a user dismisses a reminder within 3 s of it appearing **and** an item it lists changes in that same window, the corrected reminder can reappear. | Low | Extremely narrow; the user can dismiss it again. |

## Privacy

| # | Limitation | Severity | User impact / workaround |
|---|---|---|---|
| P1 | **ML Kit diagnostics.** Google documents that ML Kit collects device/app information, per-installation identifiers and performance metrics. ExpirySnap removes the internet and network-state permissions, and Android's per-app network accounting on the test phone recorded **no traffic at all for ExpirySnap's UID** across M2–M4 use, including dozens of scans. Relaying through another component (e.g. Google Play services, a different UID) has **not** been ruled out. | Low | Do not claim "zero data collection" in the store listing until that is ruled out. See `RELEASE_CHECKLIST.md` §4. |

## Platform and release

| # | Limitation | Severity | User impact / workaround |
|---|---|---|---|
| A1 | **Real hardware:** one phone only (POCO X6, HyperOS, Android 16), where the M4 device suite passed 32/32. The UI audit ran mostly on emulators (Android 15 and 12), including emulated small (360×640 dp) and tablet (800×1280 dp) windows. No Android 8–11 run, and no foldable or real tablet. | Medium | See `TEST_MATRIX.md`. |
| A2 | English only. Dates are formatted with the device locale; other UI text isn't translated. | Low | — |
| A3 | Release build is not minified (R8 off) and has no `proguard-rules.pro`. The signing key lives outside the repository (by design), so only a machine with `~/.config/expirysnap/keystore.properties` can produce signed releases. | Low | See `RELEASE_CHECKLIST.md`. |
| A4 | ExpirySnap does not judge food safety. Best-before is a quality date; use-by/expiry dates are shown as recorded. | — | Stated in-app and in the store description. |
| A5 | **The launcher icon is the Android Studio template placeholder** (green grid with the Android robot), seen in system settings during M4. No branded icon exists. | Medium | Release blocker for a public listing; see `RELEASE_CHECKLIST.md` §7 for icon requirements. |
| A6 | On large screens the list is not width-limited, so rows stretch across a tablet window. Everything works; it just isn't tailored. | Low | Optional polish: cap content width (e.g. 640dp) on wide windows. |
| A7 | The debug APK is ~59 MB because it bundles ML Kit's text model and native libraries for every ABI. | Low | Upload an Android App Bundle so Play delivers per-ABI splits. Not measured for release. |
