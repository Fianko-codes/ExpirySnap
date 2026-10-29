package dev.fianko.expirysnap.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold

/**
 * Posts reminders through Android's NotificationManager.
 *
 * Each notification has a stable tag: one per item, one for a group, one for the test. Posting
 * again under the same tag (a retried check, or a closer threshold for the same item) replaces the
 * earlier notification instead of adding a copy, and only alerts the first time.
 *
 * Every reminder notification also carries, in its extras, the items and dates it lists, so it
 * can be found and corrected later when one of those items changes.
 *
 * Android applies notify() and cancel() asynchronously: for a moment after either, the list of
 * active notifications still shows the old state. This notifier therefore remembers its own posts
 * and cancels for [RECENT_CHANGE_WINDOW_MS] and lays them over Android's list, so a sync that runs
 * straight after a post can't miss it (and leave a notification about an item that just changed),
 * and one that runs straight after a cancel can't bring the notification back. Use one instance
 * per process.
 */
class AndroidReminderNotifier(
  context: Context,
  private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) : ReminderNotifier {
  private val context = context.applicationContext
  private val manager = NotificationManagerCompat.from(this.context)

  /** Tag → what was last posted under it (null once cancelled) and when. Guarded by itself. */
  private val recentChanges = HashMap<String, RecentChange>()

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
    when (message) {
      is ReminderMessage.Single -> show(itemTag(message.reminder.item.id), message, silent = false)
      is ReminderMessage.Grouped -> {
        // The group repeats these items, so their older single reminders would be duplicates.
        message.reminders.forEach { cancelTag(itemTag(it.item.id)) }
        show(GROUP_TAG, message, silent = false)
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
    notify(TEST_TAG, build(text, ReminderTarget.ItemList, extras = Bundle.EMPTY, silent = false))
    return PostResult.POSTED
  }

  override fun showingReminders(): List<ShowingReminders> {
    val active =
      manager.activeNotifications
        .filter { it.id == NOTIFICATION_ID && (it.tag == GROUP_TAG || it.tag?.startsWith(ITEM_TAG_PREFIX) == true) }
        .map { readShowing(it.tag, it.notification.extras) }
    val now = elapsedRealtime()
    val recent =
      synchronized(recentChanges) {
        recentChanges.values.removeAll { now - it.atMillis > RECENT_CHANGE_WINDOW_MS }
        recentChanges.toMap()
      }
    return withRecentChanges(active, recent)
  }

  override fun update(showing: ShowingReminders, reminders: List<DueReminder>) {
    // Android already hides an app's notifications when they're blocked; nothing can be updated.
    if (reminders.isEmpty() || access() != NotificationAccess.ALLOWED) {
      cancel(showing)
      return
    }
    val message = if (showing.tag == GROUP_TAG) ReminderMessage.Grouped(reminders) else ReminderMessage.Single(reminders.first())
    show(showing.tag, message, silent = true)
  }

  override fun cancel(showing: ShowingReminders) {
    cancelTag(showing.tag)
  }

  private fun cancelTag(tag: String) {
    manager.cancel(tag, NOTIFICATION_ID)
    remember(tag, showing = null)
  }

  private fun remember(tag: String, showing: ShowingReminders?) {
    val now = elapsedRealtime()
    synchronized(recentChanges) { recentChanges[tag] = RecentChange(showing, now) }
  }

  private fun show(tag: String, message: ReminderMessage, silent: Boolean) {
    val text = reminderNotificationText(context.resources, message, context.resources.configuration.locales[0])
    val (target, reminders) =
      when (message) {
        is ReminderMessage.Single -> ReminderTarget.Item(message.reminder.item.id) to listOf(message.reminder)
        is ReminderMessage.Grouped -> ReminderTarget.ItemList to message.reminders
      }
    val number = if (message is ReminderMessage.Grouped) reminders.size else 0
    val extras = writeShown(reminders)
    notify(tag, build(text, target, extras, silent, number))
    remember(tag, readShowing(tag, extras))
  }

  private fun build(
    text: ReminderNotificationText,
    target: ReminderTarget,
    extras: Bundle,
    silent: Boolean,
    number: Int = 0,
  ): Notification {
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
      // A correction after an item changed must never sound or vibrate.
      .setSilent(silent)
      .addExtras(extras)
      .build()
  }

  // Callers check access() first, which covers the POST_NOTIFICATIONS permission on Android 13+.
  @SuppressLint("MissingPermission")
  private fun notify(tag: String, notification: Notification) {
    manager.notify(tag, NOTIFICATION_ID, notification)
  }

  /** A post ([showing]) or cancel (null) made by this notifier at [atMillis] (elapsed realtime). */
  internal class RecentChange(val showing: ShowingReminders?, val atMillis: Long)

  companion object {
    const val CHANNEL_ID = "expiry_reminders"
    const val NOTIFICATION_ID = 1
    const val GROUP_TAG = "reminder-group"
    const val TEST_TAG = "reminder-test"
    private const val ITEM_TAG_PREFIX = "reminder-item-"

    // Extras listing what a notification is about. Only ids, dates and counts: never item names.
    private const val EXTRA_ITEM_IDS = "dev.fianko.expirysnap.reminder.ITEM_IDS"
    private const val EXTRA_DATES = "dev.fianko.expirysnap.reminder.DATE_EPOCH_DAYS"
    private const val EXTRA_THRESHOLDS = "dev.fianko.expirysnap.reminder.THRESHOLDS"
    private const val EXTRA_DAYS_REMAINING = "dev.fianko.expirysnap.reminder.DAYS_REMAINING"

    fun itemTag(itemId: Long): String = "$ITEM_TAG_PREFIX$itemId"

    /** How long a post or cancel is trusted over Android's list; Android normally applies it in milliseconds. */
    internal const val RECENT_CHANGE_WINDOW_MS = 3_000L

    /**
     * Android's [active] reminder notifications, corrected by this notifier's still-recent [recent]
     * changes, which Android may not have applied yet: a recent post replaces or adds its tag, and a
     * recent cancel removes it.
     */
    internal fun withRecentChanges(active: List<ShowingReminders>, recent: Map<String, RecentChange>): List<ShowingReminders> {
      val fromAndroid = active.filter { it.tag !in recent }
      val fromRecent = recent.values.mapNotNull { it.showing }
      return fromAndroid + fromRecent
    }

    internal fun writeShown(reminders: List<DueReminder>): Bundle =
      Bundle().apply {
        putLongArray(EXTRA_ITEM_IDS, reminders.map { it.item.id }.toLongArray())
        putLongArray(EXTRA_DATES, reminders.map { it.item.date.toEpochDay() }.toLongArray())
        putStringArray(EXTRA_THRESHOLDS, reminders.map { it.threshold.name }.toTypedArray())
        putIntArray(EXTRA_DAYS_REMAINING, reminders.map { it.daysRemaining }.toIntArray())
      }

    /**
     * Reads back what [writeShown] stored. A notification without it (posted by an older version)
     * has unknown contents; a single one is still tied to its item through its tag.
     */
    internal fun readShowing(tag: String, extras: Bundle?): ShowingReminders {
      val ids = extras?.getLongArray(EXTRA_ITEM_IDS)
      val dates = extras?.getLongArray(EXTRA_DATES)
      val thresholds =
        extras?.getStringArray(EXTRA_THRESHOLDS)?.mapNotNull { name -> ReminderThreshold.entries.firstOrNull { it.name == name } }
      val days = extras?.getIntArray(EXTRA_DAYS_REMAINING)
      if (ids == null || dates == null || thresholds == null || days == null ||
        dates.size != ids.size || thresholds.size != ids.size || days.size != ids.size
      ) {
        val legacyItemId = if (tag.startsWith(ITEM_TAG_PREFIX)) tag.removePrefix(ITEM_TAG_PREFIX).toLongOrNull() else null
        return ShowingReminders(tag, reminders = null, legacyItemId = legacyItemId)
      }
      return ShowingReminders(tag, ids.indices.map { ShownReminder(ids[it], dates[it], thresholds[it], days[it]) })
    }
  }
}
