package dev.fianko.expirysnap.domain.reminder

import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.daysRemaining
import java.time.LocalDate

/** An active item whose reminder [threshold] applies today, [daysRemaining] days before its date. */
data class DueReminder(val item: FoodItem, val threshold: ReminderThreshold, val daysRemaining: Int)

/**
 * The enabled threshold that applies when [daysRemaining] days are left: the closest one that has
 * been reached. Null once the date has passed, or while the date is further away than every enabled
 * threshold.
 *
 * Picking the closest reached threshold means a check that runs late (the phone was off, or Android
 * deferred background work) sends the reminder that fits now, never a stale earlier one: with 7, 3
 * and 1 day enabled and 1 day left, only the 1-day threshold applies.
 */
fun applicableThreshold(daysRemaining: Long, enabled: Set<ReminderThreshold>): ReminderThreshold? =
  if (daysRemaining < 0) null else enabled.filter { it.daysBefore >= daysRemaining }.minByOrNull { it.daysBefore }

/**
 * Reminders that apply on [today], nearest date first. At most one per item.
 *
 * Only [ItemStatus.ACTIVE] items are considered; consumed and discarded items never produce
 * reminders, and neither do items whose date has passed (overdue items aren't re-notified). Whether
 * a reminder was already sent is decided separately, against the stored reminder history.
 */
fun dueReminders(items: List<FoodItem>, today: LocalDate, enabled: Set<ReminderThreshold>): List<DueReminder> =
  items
    .mapNotNull { item ->
      if (item.status != ItemStatus.ACTIVE) return@mapNotNull null
      val days = item.daysRemaining(today)
      applicableThreshold(days, enabled)?.let { DueReminder(item, it, days.toInt()) }
    }
    .sortedWith(NearestReminderFirst)

/** The furthest date, relative to [today], that any enabled threshold can apply to. */
fun reminderHorizon(today: LocalDate, enabled: Set<ReminderThreshold>): LocalDate =
  today.plusDays((enabled.maxOfOrNull { it.daysBefore } ?: 0).toLong())

/** What one notification says about the reminders posted by a single check. */
sealed interface ReminderMessage {
  /** A single item, named in the notification. */
  data class Single(val reminder: DueReminder) : ReminderMessage

  /** Several items, grouped into one notification instead of one each. Nearest date first. */
  data class Grouped(val reminders: List<DueReminder>) : ReminderMessage
}

fun reminderMessage(reminders: List<DueReminder>): ReminderMessage? =
  when (reminders.size) {
    0 -> null
    1 -> ReminderMessage.Single(reminders.single())
    else -> ReminderMessage.Grouped(reminders.sortedWith(NearestReminderFirst))
  }

private val NearestReminderFirst: Comparator<DueReminder> =
  compareBy<DueReminder> { it.daysRemaining }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.item.name }.thenBy { it.item.id }
