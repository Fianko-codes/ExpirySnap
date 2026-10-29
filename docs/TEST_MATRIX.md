# Test matrix — ExpirySnap milestone 4

Results recorded on 2026-10-14 from actual runs. "Not run" means exactly that: no result is claimed.

## 1. Environments

| ID | Environment | Used for |
|---|---|---|
| H | Linux host, Gradle wrapper 9.1.0, AGP 9.0.1, JDK 17 toolchain | Build, unit tests (JVM + Robolectric, SDK 35), lint |
| E35 | Emulator `ExpirySnap_API35`: Android 15 (API 35), google_apis x86_64, 1080×2400 @ 420 dpi, headless, software GPU | Instrumented suite, M3→M4 upgrade, live notification and permission flows, visual audit |
| E31 | Emulator `ExpirySnap_API31`: Android 12 (API 31), AOSP x86_64, 1080×2340, headless | Instrumented suite, pre-Android-13 notification behaviour, duplicate-activity reproduction, performance probes |
| P | POCO X6 5G, HyperOS, Android 16 (API 36), the owner's personal phone | M3 baseline run; M3→M4 in-place update; final M4 instrumented run; real-hardware performance; network accounting check; dark-theme screenshots |

## 2. Automated results

| Suite | Command | Environment | Result |
|---|---|---|---|
| Baseline build (M3) | `./gradlew clean assembleDebug` | H | ✅ success |
| Baseline unit tests (M3) | `./gradlew testDebugUnitTest --rerun` | H | ✅ 268 / 268 |
| Baseline lint (M3) | `./gradlew lintDebug` | H | ✅ 0 errors, 16 warnings |
| Baseline instrumented (M3) | `am instrument` | P | ✅ 19 / 19 |
| **Final build** | `./gradlew clean assembleDebug` | H | ✅ success |
| **Final unit tests** | `./gradlew testDebugUnitTest --rerun` | H | ✅ **325 / 325**, 0 failures, 0 errors, 0 skipped |
| **Final lint** | `./gradlew lintDebug` | H | ✅ **0 errors**, 13 warnings (all "newer version available": 8 GradleDependency, 3 NewerVersionAvailable, 2 AndroidGradlePluginVersion) |
| **Final instrumented** | `am instrument` | E35 | ✅ **32 / 32** |
| Instrumented (before the 2 large-text tests were added; same app code) | `am instrument` | E31 | ✅ 30 / 30 |
| **Final instrumented on real hardware** | `am instrument` | P | ✅ **32 / 32** |

An earlier E35 run failed 4 notification-sync device tests. They exposed a real race (Android applies
`notify()`/`cancel()` asynchronously), which was fixed before the 32/32 run. Seven scanner tests in that same
run failed because the camera-permission grant collided with a UI-dump connection; that was an environment
issue, resolved by granting the permission with `pm grant` first.

### Unit tests by class (final run)

| Class | Tests | Failures |
|---|---|---|
| `ReminderNavigationTest` | 6 | 0 |
| `data.BackupPolicyTest` (new) | 7 | 0 |
| `data.DatabasePersistenceTest` | 1 | 0 |
| `data.FoodItemRepositoryTest` | 9 | 0 |
| `data.local.DatabaseMigrationTest` | 1 | 0 |
| `data.local.FoodItemEntityMappingTest` | 2 | 0 |
| `data.reminder.PermissionRequestHistoryTest` (new) | 2 | 0 |
| `data.reminder.ReminderHistoryTest` | 14 | 0 |
| `data.reminder.ReminderSettingsRepositoryTest` | 6 (+1) | 0 |
| `domain.DateConversionsTest` | 7 | 0 |
| `domain.ExpiryStatusTest` | 14 | 0 |
| `domain.ItemListTest` | 13 | 0 |
| `domain.ItemValidationTest` | 16 | 0 |
| `domain.TodayFlowTest` | 3 | 0 |
| `domain.reminder.ReminderPlannerTest` | 20 | 0 |
| `domain.scan.ExpiryDateParserTest` | 67 (+13) | 0 |
| `notifications.AndroidReminderNotifierTest` | 18 (+9) | 0 |
| `notifications.ReminderCheckTest` | 23 | 0 |
| `notifications.ReminderNotificationSyncTest` (new) | 17 | 0 |
| `notifications.ReminderNotificationTextTest` | 8 | 0 |
| `notifications.ReminderTargetTest` | 2 | 0 |
| `notifications.ReminderWorkManagerTest` | 12 | 0 |
| `ui.editor.ItemEditorScanTest` | 13 | 0 |
| `ui.editor.ItemEditorViewModelTest` | 12 | 0 |
| `ui.list.ItemListViewModelTest` | 12 | 0 |
| `ui.settings.SettingsViewModelTest` | 20 (+8 net) | 0 |
| **Total** | **325** | **0** |

Two M3 tests of the removed `notification_prompt_shown` mechanism (`promptShown_isRemembered`,
`permissionPrompt_onlyWhenItCanAppear`) were replaced by tests of the new live-state behaviour. The
prompt-flag assertions in `ReminderSettingsRepositoryTest` were replaced by a migration test. No other
test was deleted or weakened.

### Instrumented tests (32)

`BackupPolicyDeviceTest` (2, new) · `DatabaseMigrationDeviceTest` (1) · `ReminderDeviceTest` (9; 4 new sync tests) ·
`ReminderTapDeviceTest` (2, new) · `OcrPipelineDeviceTest` (8) · `ScannerFlowDeviceTest` (7; 3 new: rapid
open/close, close while reading, repeated captures) · `SettingsFlowDeviceTest` (1) · `ItemRowLargeTextDeviceTest` (2, new).

## 3. Required M4 test areas → evidence

| Area | Case | Evidence |
|---|---|---|
| Permission | Fresh install | `SettingsViewModelTest.freshInstall_offersThePrompt`; E35 prompt shown |
| | Permission denied | `deniedOnce_promptIsOfferedAgain`, `deniedForGood_opensSettings_evenAfterRelaunch`; E35: deny → "Open notification settings" → system page |
| | Permission revoked | `grantedInSystemSettings_thenRevoked_promptIsOfferedAgain`; E35 `pm revoke` → "Allow notifications" → prompt appears |
| | Permission restored | E35: enabled in system settings → "Allowed", blocked record cleared, immediate check posted a reminder |
| | Stale request history | `ReminderSettingsRepositoryTest.legacyPromptFlag_isRemoved_andUserSettingsAreKept`; E35 upgrade removed the M3 key |
| | Settings changed externally | `grantedInSystemSettings_…`, `rationaleFromAndroid_overridesAStaleBlockedRecord` |
| | OS upgrade | `blockedRecordFromAnOlderAndroidVersion_isIgnoredAfterUpgrade` |
| | Pre-Android 13 | `permissionAction_coversEveryAccessStateAndVersion`; E31: no prompt, app-level block → banner + settings |
| Notifications | Delete clears | `ReminderNotificationSyncTest`, `ReminderDeviceTest.deletingAnItem_…`; E35 live (editor delete) |
| | Consumed / discarded clear | `consumingAnItem_…`, `discardingAnItem_…`; E35 live (list menu) |
| | Date edit clears stale | `editingTheDate_…` (unit + device) |
| | Restored stays eligible | `restoredItem_isNotRenotifiedForTheSameThreshold_butGetsTheNextOne` |
| | Grouped summary updates | `groupedReminder_dropsEachChangedItem_untilNoneRemain`, `…keepsItemsBeyondTheVisibleLines`; device `consumingOneGroupedItem_…`; E35 live ("2 food dates" → "1 food date") |
| | Reminders off clears only reminders | `disabling_clearsShowingReminderNotifications`, device `clearingReminders_leavesTheTestNotificationAlone`; E35 live |
| | Deleted-item tap is safe | `ReminderTapDeviceTest.reminderForADeletedItem_…` |
| | No duplicate activity | `ReminderTapDeviceTest.reminderTappedWhileTheAppIsOpen_…`; E31: M3 stacked 2 instances, M4 keeps 1; E35: M4 keeps 1 |
| | Concurrent checks / mutation races | `twoChecksAtOnce_postTheReminderOnce`, `deletionDuringARunningCheck_…`, `twoChecksAndAnEditAtOnce_…`, `remindersTurnedOffWhileACheckReadsItems_…`, async-overlay tests |
| Backup | Policy and rules | `BackupPolicyTest` (flags, both XML files, manifest wiring, exact permission set); `BackupPolicyDeviceTest`; `pkgFlags` lose `ALLOW_BACKUP` on E35/E31 |
| | Data survives update | E35 manual: M3 build (commit ccc0fcd) with 4 items + settings → `adb install -r` M4 → DB rows identical; settings kept. P: the owner's M3 install updated in place; `ALLOW_BACKUP` dropped, both permission grants kept, stale prompt key removed on first launch |
| | Permission state not restored | Permission history in `noBackupFilesDir` (unit + device test) |
| | Restore / device transfer | ⛔ Not run (no safe way on the test devices). Covered by configuration tests only |
| OCR | Repeated scans, orientation, cleanup, errors | `ScannerFlowDeviceTest`, `OcrPipelineDeviceTest` (sideways, blur, large, blank); E31: 15 consecutive captures without failure |
| | Parser edge cases | `ExpiryDateParserTest` (relative labels, USE BEFORE, 2-digit years, MM/YY, duplicates, out-of-order lines) |
| | **Real packages** | ⛔ **Not run.** See `OCR_FIELD_TEST_PROTOCOL.md` |
| UX | Navigation | `ReminderNavigationTest`, `ReminderTapDeviceTest`, `SettingsFlowDeviceTest` |
| | Settings persistence | `ReminderSettingsRepositoryTest`; E35 upgrade |
| | Large font | `ItemRowLargeTextDeviceTest`; visual audit below |
| | Permission-denied fallbacks | Camera: manual flows in M2 + code fix (one-time grant expiry); notifications: E35/E31 above |

## 4. Visual and accessibility audit (E35, inspected screenshots)

| Screen | Light 100% | Dark 200% | Small 360×640dp @130% | Tablet 800×1280dp | Result |
|---|---|---|---|---|---|
| First-run empty state | ✅ (M3 build) | — | — | — | OK |
| Home list | ✅ | ✅ after fix | ✅ after fix | ✅ | **Fixed:** dates were truncated ("Oct 1…") at large text |
| Date-passed filter | ✅ | — | — | — | New hint text OK |
| Item editor | ✅ | ✅ after fix | — | — | **Fixed:** uneven segmented control at large text; selection now also bold / radio |
| Settings | ✅ | ✅ | — | — | OK; banner and buttons wrap |
| Permission banners | ✅ (13+ revoked, 12 app-blocked) | — | — | — | OK |
| Deleted-item screen | ✅ | — | — | — | OK |
| Scanner | ✅ guide text | — | — | — | OK (emulator camera shows a test pattern) |
| Scan confirmation | ⛔ not inspected in M4 (no printed label on the emulator camera) | | | | |

Locale date formatting (per-app locale, E35): en-US "Oct 13, 2026", en-GB "13 Oct 2026", de-DE "13.10.2026".
12/24-hour preference: not applicable, the app displays no times of day.
TalkBack walk-through: ⛔ not run (semantics verified only via the UI tree: labels, roles, headings).

## 5. Performance

### Real hardware (P: POCO X6, debug build, unminified)

| Metric | Method | Value |
|---|---|---|
| Cold launch | `am start -W` after `force-stop`, 5 runs | 988 – 1,479 ms (median 1,115 ms; the slowest was the first launch after install) |
| Scanner open → camera ready | Temporary Compose probe: tap "Scan item" → Capture enabled, 3 sessions | 517 ms (first), 308 ms, 290 ms. Cross-check from CameraX log: tap → `onGraphStarted` ≈ 800 ms on a cold camera |
| Capture → result shown | Same probe, 15 captures | First capture per session 1,085 – 1,642 ms (ML Kit warm-up); then 750 – 843 ms. The camera was not aimed at a label, so every result was a "no date/text" card; timing on a real label may differ |
| Native memory across scans | `Debug.getNativeHeapAllocatedSize()` | ~20 MB before the first scan → ~88–90 MB after it (model load) → **flat** across 5 scans → ~38 MB after closing, stable over 3 sessions. No leak observed |
| Network traffic by the app | `dumpsys netstats detail` for ExpirySnap's UID vs a control app | ExpirySnap UID 10356: **0 entries** since install. Control (Instagram): 14 entries, MBs of traffic |
| Battery | — | ⛔ Not measured. Background work is one ~12-hourly WorkManager check |

The probe was removed from the repository after the run.

### Emulator (E31; not representative)

| Metric | Value |
|---|---|
| Cold launch, debug build (5 runs) | 2,105 – 2,302 ms |
| Capture → result | 26 – 35 s per cycle (software GPU, x86 ML Kit): **not meaningful** |
| Memory | Native heap crept ~2 MB per scan within a session. **Not reproduced on real hardware** (see above) |

## 6. Still to run before a beta upload

1. `OCR_FIELD_TEST_PROTOCOL.md` with ≥ 30 real packages (also gives real-label OCR timings).
2. TalkBack pass.
3. Signed release build (AAB) smoke test on internal testing.
4. Optional: rule out diagnostics relayed through Google Play services (outside ExpirySnap's UID) before answering the Data safety form.

Done on the phone in M4: the 32/32 device suite, the in-place upgrade, performance, network accounting, and dark-theme screenshots of Home and Settings. The list, editor and scanner were only inspected on emulators.
