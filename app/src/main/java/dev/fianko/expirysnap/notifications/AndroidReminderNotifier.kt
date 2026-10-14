package dev.fianko.expirysnap.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.reminder.ReminderMessage

/**
 * Posts reminders through Android's NotificationManager.
 *
 * Each notification has a stable tag: one per item, one for a group, one for the test. Posting
 * again under the same tag (a retried check, or a closer threshold for the same item) replaces the
 * earlier notification instead of adding a copy, and only alerts the first time.
 */
class AndroidReminderNotifier(context: Context) : ReminderNotifier {
  private val context = context.applicationContext
  private val manager = NotificationManagerCompat.from(this.context)

  override fun ensureChannel() {
    // Re-creating an existing channel only refreshes its name and description (e.g. after a
    // language change); the importance the user chose in system settings is kept.
    manager.createNotificationChannel(
      NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
        .setName(context.getString(R.string.reminder_channel_name))
        .setDescription(context.getString(R.string.reminder_channel_description))
        .build()
    )
  }

  override fun access(): NotificationAccess =
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED -> NotificationAccess.PERMISSION_DENIED
      !manager.areNotificationsEnabled() -> NotificationAccess.APP_BLOCKED
      manager.getNotificationChannelCompat(CHANNEL_ID)?.importance == NotificationManagerCompat.IMPORTANCE_NONE ->
        NotificationAccess.CHANNEL_BLOCKED
      else -> NotificationAccess.ALLOWED
    }

  override fun post(message: ReminderMessage): PostResult {
    ensureChannel()
    if (access() != NotificationAccess.ALLOWED) return PostResult.BLOCKED
    val text = reminderNotificationText(context.resources, message, context.resources.configuration.locales[0])
    when (message) {
      is ReminderMessage.Single -> {
        val itemId = message.reminder.item.id
        notify(itemTag(itemId), build(text, ReminderTarget.Item(itemId)))
      }
      is ReminderMessage.Grouped -> {
        // The group repeats these items, so their older single reminders would be duplicates.
        message.reminders.forEach { manager.cancel(itemTag(it.item.id), NOTIFICATION_ID) }
        notify(GROUP_TAG, build(text, ReminderTarget.ItemList, number = message.reminders.size))
      }
    }
    return PostResult.POSTED
  }

  override fun postTest(): PostResult {
    ensureChannel()
    if (access() != NotificationAccess.ALLOWED) return PostResult.BLOCKED
    val text =
      ReminderNotificationText(
        title = context.getString(R.string.reminder_test_title),
        body = context.getString(R.string.reminder_test_body),
      )
    notify(TEST_TAG, build(text, ReminderTarget.ItemList))
    return PostResult.POSTED
  }

  private fun build(text: ReminderNotificationText, target: ReminderTarget, number: Int = 0): Notification {
    val style =
      if (text.lines.isEmpty()) {
        NotificationCompat.BigTextStyle().bigText(text.body)
      } else {
        NotificationCompat.InboxStyle().setBigContentTitle(text.title).also { inbox ->
          text.lines.forEach(inbox::addLine)
          if (text.hiddenCount > 0) inbox.setSummaryText(context.resources.getQuantityString(R.plurals.reminder_grouped_more, text.hiddenCount, text.hiddenCount))
        }
      }
    return NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_stat_reminder)
      .setColor(ContextCompat.getColor(context, R.color.notification_accent))
      .setContentTitle(text.title)
      .setContentText(text.body)
      .setStyle(style)
      .setNumber(number)
      .setCategory(NotificationCompat.CATEGORY_REMINDER)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setContentIntent(reminderContentIntent(context, target))
      .setAutoCancel(true)
      .setOnlyAlertOnce(true)
      .build()
  }

  // Callers check access() first, which covers the POST_NOTIFICATIONS permission on Android 13+.
  @SuppressLint("MissingPermission")
  private fun notify(tag: String, notification: Notification) {
    manager.notify(tag, NOTIFICATION_ID, notification)
  }

  companion object {
    const val CHANNEL_ID = "expiry_reminders"
    const val NOTIFICATION_ID = 1
    const val GROUP_TAG = "reminder-group"
    const val TEST_TAG = "reminder-test"

    fun itemTag(itemId: Long): String = "reminder-item-$itemId"
  }
}
