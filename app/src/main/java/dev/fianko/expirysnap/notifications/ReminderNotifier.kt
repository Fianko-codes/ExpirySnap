package dev.fianko.expirysnap.notifications

import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold

/** Whether reminder notifications can currently reach the user. */
enum class NotificationAccess {
  ALLOWED,
  /** Android 13+: the notification permission isn't granted. */
  PERMISSION_DENIED,
  /** Notifications are turned off for the whole app in system settings. */
  APP_BLOCKED,
  /** The "Expiry reminders" channel is turned off in system settings. */
  CHANNEL_BLOCKED,
}

/**
 * Outcome of handing a notification to Android. [POSTED] means Android accepted it; Android gives
 * apps no confirmation that a notification was actually seen.
 */
enum class PostResult {
  POSTED,
  BLOCKED,
}

/**
 * One reminder listed in a notification that is still showing: which item and date it was about,
 * and the wording it was posted with ([daysRemaining] on the day it was posted).
 */
data class ShownReminder(val itemId: Long, val dateEpochDay: Long, val threshold: ReminderThreshold, val daysRemaining: Int)

/**
 * A reminder notification that is still showing. [reminders] lists every item it mentions, including
 * any beyond the lines Android displays. It is null when the items can't be read back (a
 * notification posted by an older app version); [legacyItemId] is then the item a single reminder
 * was about, or null for a group whose items are unknown.
 */
data class ShowingReminders(val tag: String, val reminders: List<ShownReminder>?, val legacyItemId: Long? = null)

interface ReminderNotifier {
  /** Creates the reminders channel if needed. Safe to call repeatedly. */
  fun ensureChannel()

  fun access(): NotificationAccess

  /** Posts [message], replacing any earlier notification about the same item or group. */
  fun post(message: ReminderMessage): PostResult

  /** Posts a sample notification. Never touches reminder history. */
  fun postTest(): PostResult

  /** Reminder notifications currently showing. The test notification isn't included. */
  fun showingReminders(): List<ShowingReminders>

  /**
   * Rewrites a showing notification so it lists only [reminders] (non-empty), without alerting
   * the user again. A group keeps its place as a group even if one reminder remains.
   */
  fun update(showing: ShowingReminders, reminders: List<DueReminder>)

  fun cancel(showing: ShowingReminders)
}
