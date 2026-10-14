package dev.fianko.expirysnap.notifications

import android.content.res.Resources
import android.text.format.DateFormat
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Localized text for a reminder notification. [lines] are only used for grouped reminders. */
internal data class ReminderNotificationText(
  val title: String,
  val body: String,
  val lines: List<String> = emptyList(),
  val hiddenCount: Int = 0,
)

/** Lines shown in an expanded group; Android's inbox style shows at most five. */
internal const val MAX_GROUP_LINES = 5

internal fun reminderNotificationText(resources: Resources, message: ReminderMessage, locale: Locale): ReminderNotificationText =
  when (message) {
    is ReminderMessage.Single -> singleText(resources, message.reminder, locale)
    is ReminderMessage.Grouped -> {
      val count = message.reminders.size
      val shown = message.reminders.take(MAX_GROUP_LINES)
      ReminderNotificationText(
        title = resources.getQuantityString(R.plurals.reminder_grouped_title, count, count),
        body = resources.getString(R.string.reminder_grouped_body),
        lines = shown.map { groupLine(resources, it) },
        hiddenCount = count - shown.size,
      )
    }
  }

private fun singleText(resources: Resources, reminder: DueReminder, locale: Locale): ReminderNotificationText {
  val name = reminder.item.name
  val days = reminder.daysRemaining
  return when (reminder.item.dateType) {
    // A best-before date is about quality, so the text asks for a review rather than counting down.
    DateType.BEST_BEFORE ->
      ReminderNotificationText(
        title =
          when (days) {
            0 -> resources.getString(R.string.reminder_single_best_before_today, name)
            1 -> resources.getString(R.string.reminder_single_best_before_tomorrow, name)
            else -> resources.getQuantityString(R.plurals.reminder_single_best_before_in_days, days, name, days)
          },
        body = resources.getString(R.string.reminder_single_best_before_body),
      )
    DateType.EXPIRY,
    DateType.USE_BY -> {
      val useBy = reminder.item.dateType == DateType.USE_BY
      val date = monthDayFormatter(locale).format(reminder.item.date)
      ReminderNotificationText(
        title =
          if (days == 0) {
            resources.getString(if (useBy) R.string.reminder_single_use_by_today else R.string.reminder_single_expiry_today, name)
          } else {
            resources.getQuantityString(R.plurals.reminder_single_days_remaining, days, name, days)
          },
        body = resources.getString(if (useBy) R.string.reminder_single_use_by_body else R.string.reminder_single_expiry_body, date),
      )
    }
  }
}

private fun groupLine(resources: Resources, reminder: DueReminder): String {
  val name = reminder.item.name
  val kind =
    resources.getString(
      when (reminder.item.dateType) {
        DateType.EXPIRY -> R.string.reminder_date_kind_expiry
        DateType.USE_BY -> R.string.reminder_date_kind_use_by
        DateType.BEST_BEFORE -> R.string.reminder_date_kind_best_before
      }
    )
  return when (val days = reminder.daysRemaining) {
    0 -> resources.getString(R.string.reminder_line_today, name, kind)
    1 -> resources.getString(R.string.reminder_line_tomorrow, name, kind)
    else -> resources.getQuantityString(R.plurals.reminder_line_in_days, days, name, kind, days)
  }
}

/** Month and day in the locale's own order, e.g. "October 17" or "17 October". */
private fun monthDayFormatter(locale: Locale): DateTimeFormatter =
  DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMd"), locale)
