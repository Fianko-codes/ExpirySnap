package dev.fianko.expirysnap.notifications

import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.data.reminder.ReminderHistory
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.domain.reminder.dueReminders
import dev.fianko.expirysnap.domain.reminder.reminderHorizon
import dev.fianko.expirysnap.domain.reminder.reminderMessage
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ReminderCheckResult {
  /** Reminders are turned off; nothing was read or posted. */
  data object Disabled : ReminderCheckResult

  /** Android won't show notifications. Nothing was recorded, so a later check can still send. */
  data class Blocked(val access: NotificationAccess) : ReminderCheckResult

  /** No reminder is due that hasn't already been sent. */
  data object NothingDue : ReminderCheckResult

  data class Posted(val reminderCount: Int) : ReminderCheckResult
}

/**
 * One reminder check, as run by [ReminderWorker]: finds the reminders due today, skips any already
 * sent, posts the rest as a single notification, and records them only once posted.
 *
 * [lock] is shared with [ReminderNotificationSync]: reserving, posting and recording happen under
 * it, so an item changed meanwhile has its new notification state applied after this post, never
 * before it.
 */
class ReminderCheck(
  private val settings: ReminderSettingsRepository,
  private val items: FoodItemRepository,
  private val history: ReminderHistory,
  private val notifier: ReminderNotifier,
  private val clock: () -> Clock,
  private val lock: Mutex = Mutex(),
) {
  suspend fun run(): ReminderCheckResult {
    val current = settings.settings.first()
    if (!current.enabled) return ReminderCheckResult.Disabled

    notifier.ensureChannel()
    notifier.access().let { if (it != NotificationAccess.ALLOWED) return ReminderCheckResult.Blocked(it) }

    // Read per check: the device's zone, and so today's date, may have changed since the last one.
    val zonedClock = clock()
    val now = zonedClock.instant()
    val today = LocalDate.now(zonedClock)
    history.prune(today, now)
    if (current.thresholds.isEmpty()) return ReminderCheckResult.NothingDue

    val candidates = items.getActiveItemsDated(today, reminderHorizon(today, current.thresholds))
    val due = dueReminders(candidates, today, current.thresholds)
    if (due.isEmpty()) return ReminderCheckResult.NothingDue

    lock.withLock {
      // Reminders may have been turned off while the items were read; a change made then clears
      // notifications under this lock, so nothing may be posted after it.
      if (!settings.settings.first().enabled) return ReminderCheckResult.Disabled
      // The claim re-checks, in one transaction, that each item is still active with the same date.
      val claim = history.claim(due, now)
      // Names are re-read under the lock too, so a rename made since can't be posted stale. Only
      // the name: the date and status are the ones the claim verified.
      val current = claim.reminders.map { due -> items.getItem(due.item.id)?.let { due.copy(item = due.item.copy(name = it.name)) } ?: due }
      val message = reminderMessage(current) ?: return ReminderCheckResult.NothingDue
      val result =
        try {
          notifier.post(message)
        } catch (e: Throwable) {
          withContext(NonCancellable) { history.release(claim) }
          throw e
        }
      return when (result) {
        PostResult.POSTED -> {
          // Recorded even if the worker is being stopped: the notification is already showing.
          withContext(NonCancellable) { history.markPosted(claim, clock().instant()) }
          ReminderCheckResult.Posted(claim.reminders.size)
        }
        PostResult.BLOCKED -> {
          history.release(claim)
          ReminderCheckResult.Blocked(notifier.access())
        }
      }
    }
  }
}
