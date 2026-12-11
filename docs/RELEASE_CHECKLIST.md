# Release checklist — ExpirySnap closed beta

For preparing a **closed beta** on Google Play. Nothing here has been uploaded or published. Items
marked ✅ were verified in milestone 4 (see `TEST_MATRIX.md` for evidence); ☐ items are still to do
by the owner. Do not commit signing keys, keystore passwords or `local.properties`.

## 1. App identity and build configuration

| Item | Current value | Status |
|---|---|---|
| Application ID | `dev.fianko.expirysnap` | ✅ Final. Never change after the first Play upload. |
| App label | "ExpirySnap" (`@string/app_name`) | ✅ |
| versionCode / versionName | `1` / `"1.0.0-beta01"` (`app/build.gradle.kts`) | ✅ First beta, tagged `v1.0.0-beta01`. Every later upload needs a higher versionCode. |
| minSdk / targetSdk / compileSdk | 26 / 36 / 36 | ✅ targetSdk 36 meets current Play requirements for new apps (check the Play Console notice at upload time). minSdk unchanged. |
| Release build type | `isMinifyEnabled = false`; only the default optimize rules are referenced | ☐ Optional for beta. If enabling R8, add `app/proguard-rules.pro` and reference it, then run the full device suite on a minified build. Navigation keys use kotlinx.serialization, and Room and ML Kit ship consumer rules. |
| Debuggable | `false` for release (AGP default) | ✅ |
| Signing | Upload key kept **outside** the repo at `~/.config/expirysnap/` (`expirysnap-upload.jks` + `keystore.properties`), read by Gradle; override the path with `-Pexpirysnap.signing=<file>`. Without the file, release builds are unsigned. Cert SHA-256 `F4:E9:3E:2E:…:52:96:DD`. | ✅ v1.0.0-beta01 APK signed (v2 scheme). ☐ **Back up both files offline**: losing them means existing installs can't be updated. ☐ Enrol in Play App Signing when uploading the AAB. |
| Launcher icon | Adaptive icon with monochrome layer (`mipmap-anydpi/ic_launcher.xml`), but its artwork is **the Android Studio template placeholder** (green grid + Android robot) | ☐ **Blocker for a public listing.** See §7 for icon requirements. No branding was invented in M4. |

## 2. Manifest and permissions

Merged release manifest, verified by `BackupPolicyTest.mergedManifest_requestsOnlyExpectedPermissions`:

| Permission | Source | Purpose |
|---|---|---|
| `CAMERA` | app | Scanning dates (optional feature, `camera.any required=false`) |
| `POST_NOTIFICATIONS` | app | Reminders (Android 13+) |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | WorkManager | Periodic reminder check survives reboot |
| `<package>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | AndroidX Core | Signature permission protecting the app's own receivers |

Removed on purpose with `tools:node="remove"`: `INTERNET`, `ACCESS_NETWORK_STATE` (ML Kit diagnostics)
and `FOREGROUND_SERVICE` (WorkManager, unused).

- ✅ `MainActivity` is the only exported component (launcher). It is `singleTop`, so notification taps
  and launcher opens reuse one instance. `windowSoftInputMode="adjustResize"` sits on the activity.
- ☐ Re-check the merged manifest whenever a dependency is added (the permission test will fail).

## 3. Backup and data policy

- ✅ `android:allowBackup="false"`.
- ✅ `android:dataExtractionRules="@xml/data_extraction_rules"` (Android 12+): `<cloud-backup>` and
  `<device-transfer>` both exclude every domain.
- ✅ `android:fullBackupContent="@xml/backup_rules"` (Android 11 and lower): excludes every domain.
- ✅ Device-specific permission-prompt history is in `noBackupFilesDir`.
- ✅ Tests: `BackupPolicyTest` (unit), `BackupPolicyDeviceTest` (device).
- ☐ The listing and onboarding must say that items don't move to a new phone (`KNOWN_LIMITATIONS.md` D1).

## 4. Privacy policy and Data safety

- ☐ Complete the TODOs in `docs/PRIVACY_POLICY.md` (operator, contact, effective date) and host it at
  a public URL. Play requires the URL in the listing and in the app content section.
- ☐ **Data safety form.** Things to consider (the owner is responsible for the answers):
  - ExpirySnap's own code transmits nothing: no internet permission, no server, no accounts.
  - Google ML Kit documents that it collects device information, app information, per-installation
    identifiers, performance metrics and API configuration for diagnostics/analytics, encrypted in
    transit and not shared with third parties. The app removes network access from its own process,
    but transmission via other on-device components has **not** been ruled out.
  - Evidence so far (M4): Android's per-app network accounting on the test phone shows **no traffic
    for ExpirySnap's UID** since install, across many scans. A control app on the same phone had MBs.
  - Not yet ruled out: diagnostics relayed by another component such as Google Play services (a
    different UID). Before answering "No data collected", check with a device-wide capture while
    scanning. If that can't be done, declare ML Kit's diagnostics categories conservatively, per
    Google's guidance.
  - Data is not encrypted in transit because none is sent by the app. On-device data relies on
    Android's app sandbox and file-based encryption, with no extra app-level encryption.
  - Users can delete their data: in-app delete, or uninstall / clear storage.
- ☐ Store listing must not claim: "100% accurate", "guarantees food safety", "perfect detection",
  "zero data collection" (until §4 is verified).

## 5. Accessibility

- ✅ Touch targets ≥ 48dp on audited controls. Icons beside text are decorative (`null` description);
  standalone icons are labelled.
- ✅ Status is shown by text as well as colour in list rows. Filter and section headings are
  announced as headings with counts.
- ☐ Owner TalkBack pass on a second device, using the `TEST_MATRIX.md` checklist.

## 6. Testing gates before uploading a beta build

- ☐ `./gradlew clean assembleDebug testDebugUnitTest lintDebug`: all green, lint 0 errors.
- ☐ Device suite with `./gradlew installDebug installDebugAndroidTest` and
  `adb shell am instrument -w -r dev.fianko.expirysnap.test/androidx.test.runner.AndroidJUnitRunner`.
  Don't use `connectedDebugAndroidTest` on a phone with real data: it uninstalls the app afterwards.
- ☐ Upgrade test: install the previous beta, add items, install the new build over it, confirm
  items/dates/settings are kept.
- ☐ `OCR_FIELD_TEST_PROTOCOL.md` completed with ≥ 30 packages and **0 Unsafe** results.
- ☐ Build the signed release (AAB) and install it through Play's internal testing track before the
  closed track.

## 7. Play Store assets still needed

- ☐ App icon 512×512 PNG (32-bit, no transparency issues), consistent with the adaptive icon. A
  store-quality icon should: keep the deep-green brand colour; read clearly at 48dp and in monochrome
  (themed icons); keep the key shape inside the adaptive-icon safe zone (central 66dp of 108dp); and
  avoid text. Branding was not changed in M4.
- ☐ Feature graphic 1024×500.
- ☐ Phone screenshots (at least 2; Play allows up to 8), light and dark: Home list, scanner,
  confirmation screen, reminder settings. Use made-up items only.
- ☐ Short description (≤ 80 chars) and full description (≤ 4000 chars). Draft below.
- ☐ Category (suggest: Food & Drink or Productivity), contact email, privacy policy URL, content
  rating questionnaire, target audience, ads declaration (**no ads**).
- ☐ Closed-testing tester list and feedback channel.

## 8. Draft store listing

**Short description (≤ 80 chars)**

> Track food expiry dates, scan them with your camera, and get reminders. Offline.

**Full description**

> ExpirySnap helps you keep track of the dates printed on your food, so you can use things before
> they go to waste.
>
> **Add items your way**
> • Type a name and pick the date, or point your camera at the printed date and let ExpirySnap read it.
> • Recognises common labels such as EXP, USE BY and BEST BEFORE, and ignores manufacturing and packing dates.
> • You always confirm the date before anything is saved. When the print is unclear (for example
>   03/04/2027), ExpirySnap asks rather than guesses.
>
> **See what needs using first**
> • Items are sorted by date, with clear sections for dates that have passed or are coming up soon.
> • Mark items as consumed or discarded, search, and undo mistakes.
> • Light and dark themes.
>
> **Reminders before the date**
> • Choose when to be reminded: 7, 3 or 1 day before, or on the day.
> • Reminders are grouped so you aren't flooded, and they update when you change or remove an item.
>
> **Private by design**
> • No account, no ads, no analytics.
> • The app has no internet permission. Your items stay on your phone and are not backed up to the
>   cloud, so they won't move to a new phone.
> • Text recognition runs on your device using Google ML Kit. See the privacy policy for details.
>
> **Please note**
> • Reading dates from packaging isn't perfect. Always check the date against the package.
> • ExpirySnap reminds you of the dates you saved. It can't tell whether food is safe to eat; a
>   best-before date is about quality, while use-by dates are about safety.

## 9. Things not to do (from project rules)

Do not: generate or commit production signing credentials; upload to Google Play from automation;
add AdMob, analytics, crash reporting, subscriptions, authentication or cloud sync; change the
application ID; raise minSdk without approval.
