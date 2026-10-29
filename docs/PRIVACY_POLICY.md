# ExpirySnap privacy policy (DRAFT)

> **Draft for review. Not legal advice.** Items marked **TODO** must be completed by the app's
> owner before publication. This draft describes ExpirySnap 1.0 (versionCode 1) as built from this
> repository; it has not been reviewed for compliance with any specific law (e.g. GDPR, CCPA,
> India's DPDP Act).

- **Operator / developer name:** TODO
- **Contact for privacy questions:** TODO (email or postal address)
- **Policy URL:** TODO (Google Play requires a publicly accessible URL)
- **Effective date:** TODO
- **Last updated:** TODO

## Summary

ExpirySnap is an offline app for recording food expiry, use-by and best-before dates and getting
reminders before them. It has no accounts, no ads, no analytics and no crash reporting. The app
does not request Android's internet permission, so the app itself cannot send your data anywhere.
Your items are stored only on your phone and are not included in Android cloud backups or
device-to-device transfers.

ExpirySnap uses Google's ML Kit text-recognition library to read dates from the camera on your
phone. That library is described below, including what Google documents it collects.

## Information you enter

When you add or edit an item, ExpirySnap stores on your device:

- the item name you type;
- the date and its type (expiry, use-by or best-before);
- its status (active, consumed or discarded);
- when the item was created and last changed (used only for sorting).

You can change or delete any item at any time in the app.

## Camera and date scanning

- The camera is used only while the scanner screen is open, after you choose to scan and allow
  the Camera permission. You can always enter dates by hand instead.
- When you tap Capture, one photo is taken **into the app's memory**. It is not written to your
  photo gallery or to any file by ExpirySnap.
- The photo is read by ML Kit text recognition **on your phone** using a model bundled inside the
  app (no model is downloaded). The photo is released from memory as soon as reading finishes,
  including when you leave the scanner part-way through.
- The text read from the photo and the dates found in it are kept in memory so you can confirm
  them. Android may keep this in the app's saved screen state while the app is in the background.
  It is discarded when you leave the confirmation screen.
- **Nothing is saved until you confirm it.** Only the item name, date and date type you confirm
  are stored. The photo and the full scanned text are never stored.

## Reminders and notifications

- Reminders are off until you turn them on. On Android 13 and later, ExpirySnap asks for the
  notification permission only when you turn reminders on or tap "Allow notifications".
- To decide when to remind you, ExpirySnap checks your saved items in the background about twice a
  day using Android's WorkManager. This runs entirely on the device.
- Reminder notifications show item names and dates. Depending on your phone's lock-screen settings,
  others may be able to see them. You can change this in your phone's notification settings.
- To avoid repeating a reminder, ExpirySnap stores a reminder history on the device: which item and
  date a reminder was sent for, at which interval, and when. Entries for deleted items and for dates
  more than two days in the past are removed automatically.
- To know whether Android can still show its notification permission prompt, ExpirySnap keeps one
  device-only value (the Android version on which the prompt was last declined). It is stored in
  storage that Android never backs up or transfers.

## Where your information is stored

All of the above is stored in ExpirySnap's private app storage on your phone (a local database and a
small settings file). Other apps cannot read it without special system access.

ExpirySnap does not operate any server and does not receive your information.

## Backups and moving to a new phone

ExpirySnap turns off Android's app-data backup:

- your items, reminder history and settings are **not** included in Google cloud backups; and
- they are excluded from Android's device-to-device transfer when you set up a new phone.

**What this means for you:** if you lose your phone, reset it, or move to a new one, your
ExpirySnap items and settings will not be restored. There is currently no export feature.

Limitation: these settings control Android's own backup and transfer features. Some phone makers
provide their own backup or migration tools, and system-level or rooted backups can copy app data
in ways an app cannot control. We have not tested every manufacturer's tool.

## Third-party software

ExpirySnap includes open-source Android Jetpack libraries from Google (for example CameraX, Room,
WorkManager, DataStore and Jetpack Compose). These run inside the app and, as used by ExpirySnap,
do not send data off the device.

ExpirySnap also includes **Google ML Kit Text Recognition** (bundled Latin-script model). Google's
documentation ("ML Kit Android data disclosure",
https://developers.google.com/ml-kit/android-data-disclosure) states that ML Kit collects, for
diagnostics and usage analytics, information such as:

- device information (manufacturer, model, OS version and build);
- app information (package name and app version);
- per-installation identifiers that are "not intended to uniquely identify a user or physical device";
- performance metrics (such as latency), API configuration (such as image format and resolution),
  feature input and output sizes, feature version, event types and error codes.

Google states that this data is encrypted in transit and not transferred to third parties. Google's
documentation does not list your photos or the recognised text among the data collected.

**How ExpirySnap limits this:** ML Kit's diagnostics library would normally add internet and
network-state permissions to the app. ExpirySnap removes both, so the app process (where ML Kit
runs) cannot open network connections. ML Kit still creates a small local diagnostics queue in the
app's private storage; this is excluded from backups and deleted when the app is uninstalled.
We have not independently verified whether ML Kit can pass diagnostics to Google through other
components on the device (such as Google Play services), so we do not claim that no information
ever reaches Google.

ExpirySnap contains no advertising, analytics, crash-reporting, social-media or account SDKs.

## Permissions

| Permission | Why | When |
|---|---|---|
| Camera | Read printed dates | Requested when you first open the scanner |
| Notifications (Android 13+) | Show reminders | Requested when you turn reminders on |
| Run at startup, wake lock | Keep the reminder schedule after a restart (added by WorkManager) | Granted at install; no prompt |

ExpirySnap does not request internet, location, contacts, storage, microphone or account access.

## Deleting your information

- **One item:** open it and tap Delete, or use the item's menu in the list. Its reminder history is
  removed at the next reminder check.
- **Everything:** uninstall ExpirySnap, or use Android Settings → Apps → ExpirySnap → Storage →
  Clear storage. Android deletes all of the app's private data, including the ML Kit diagnostics
  queue. Because backup is off, there is no copy to restore.
- Reminder notifications already showing are removed when you delete, consume or discard the
  item they mention, or turn reminders off.

## Children

ExpirySnap is a general-audience utility and does not knowingly collect information from anyone.
TODO: confirm the target audience declared in Google Play Console.

## Food safety

ExpirySnap records the dates you confirm and reminds you about them. It does not check whether food
is safe to eat, and scanned dates can be misread: always check the package.

## Changes to this policy

If a future version changes what the app collects or where data goes (for example adding backup,
sync or export), this policy will be updated before that version is released, and the "Last
updated" date above will change. TODO: decide how users will be notified (e.g. release notes).

## Contact

TODO: operator name and contact details.
