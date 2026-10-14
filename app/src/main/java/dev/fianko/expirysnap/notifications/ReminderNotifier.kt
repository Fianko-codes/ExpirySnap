package dev.fianko.expirysnap.notifications

import dev.fianko.expirysnap.domain.reminder.ReminderMessage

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

interface ReminderNotifier {
  /** Creates the reminders channel if needed. Safe to call repeatedly. */
  fun ensureChannel()

  fun access(): NotificationAccess

  /** Posts [message], replacing any earlier notification about the same item or group. */
  fun post(message: ReminderMessage): PostResult

  /** Posts a sample notification. Never touches reminder history. */
  fun postTest(): PostResult
}
