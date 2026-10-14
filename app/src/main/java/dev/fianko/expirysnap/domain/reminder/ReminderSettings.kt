package dev.fianko.expirysnap.domain.reminder

/**
 * How long before an item's recorded date a reminder is due. Stored by name, so reordering or
 * adding entries never changes what a saved preference means.
 */
enum class ReminderThreshold(val daysBefore: Int) {
  SEVEN_DAYS(7),
  THREE_DAYS(3),
  ONE_DAY(1),
  ON_DATE(0),
}

/** Thresholds used until the user picks their own. */
val DEFAULT_REMINDER_THRESHOLDS: Set<ReminderThreshold> = setOf(ReminderThreshold.THREE_DAYS, ReminderThreshold.ONE_DAY)

/** Global reminder preferences. Reminders stay off until the user explicitly turns them on. */
data class ReminderSettings(
  val enabled: Boolean = false,
  val thresholds: Set<ReminderThreshold> = DEFAULT_REMINDER_THRESHOLDS,
)
