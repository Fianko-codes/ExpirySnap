package dev.fianko.expirysnap.notifications

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Opens the system screen where the user can fix [access]: the reminders channel when only it is
 * off, otherwise the app's notification settings. Falls back to the app's details screen on
 * devices without those screens. Does nothing when [access] is [NotificationAccess.ALLOWED].
 */
fun Context.openNotificationSettings(access: NotificationAccess) {
  val intent =
    when (access) {
      NotificationAccess.ALLOWED -> return
      NotificationAccess.CHANNEL_BLOCKED ->
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
          .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
          .putExtra(Settings.EXTRA_CHANNEL_ID, AndroidReminderNotifier.CHANNEL_ID)
      NotificationAccess.PERMISSION_DENIED,
      NotificationAccess.APP_BLOCKED ->
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    }
  if (!tryStart(intent)) {
    tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
  }
}

private fun Context.tryStart(intent: Intent): Boolean =
  try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { this !is Activity } ?: 0))
    true
  } catch (_: ActivityNotFoundException) {
    false
  }
