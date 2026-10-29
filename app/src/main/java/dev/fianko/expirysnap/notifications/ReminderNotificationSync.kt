package dev.fianko.expirysnap.notifications

import android.util.Log
import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.reminder.DueReminder
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps reminder notifications that are still showing in step with the items they mention.
 *
 * After an item changes, each notification mentioning it is checked against the database: an item
 * that was deleted, consumed, discarded or given a different date is dropped from it, a single
 * reminder or a group left with nothing is cancelled, and the rest is rewritten silently. A rename
 * is picked up the same way.
 *
 * [lock] is shared with [ReminderCheck]. A check holds it from reserving reminders until they are
 * posted, and a sync holds it while reading items and updating notifications, so a check can never
 * post about an item after a sync for that item's latest change has finished.
 */
class ReminderNotificationSync(
  /** Must be the plain repository, not one that syncs on change, or syncing would recurse. */
  private val items: FoodItemRepository,
  private val notifier: ReminderNotifier,
  private val lock: Mutex,
) {
  /** Updates notifications mentioning [itemIds]. Call after the change is stored. */
  suspend fun onItemsChanged(itemIds: Set<Long>) {
    lock.withLock {
      for (showing in notifier.showingReminders()) {
        val listed = showing.reminders
        if (listed == null) {
          // Posted by an older version, so its items can't be checked: drop it if it may mention them.
          if (showing.legacyItemId == null || showing.legacyItemId in itemIds) notifier.cancel(showing)
          continue
        }
        if (listed.none { it.itemId in itemIds }) continue
        val stillDue = listed.mapNotNull { shown -> items.getItem(shown.itemId)?.takeIf { it.stillMatches(shown) }?.let { shown.toDue(it) } }
        if (stillDue.isEmpty()) notifier.cancel(showing) else notifier.update(showing, stillDue)
      }
    }
  }

  /** Removes every reminder notification, e.g. when reminders are turned off. Leaves others alone. */
  suspend fun clearAll() {
    lock.withLock { notifier.showingReminders().forEach(notifier::cancel) }
  }

  private fun FoodItem.stillMatches(shown: ShownReminder): Boolean = status == ItemStatus.ACTIVE && date.toEpochDay() == shown.dateEpochDay

  /** Keeps the wording the reminder was posted with; only the item's current name may differ. */
  private fun ShownReminder.toDue(item: FoodItem) = DueReminder(item, threshold, daysRemaining)
}

/**
 * A [FoodItemRepository] that brings reminder notifications up to date after every change, so no
 * screen (list actions, the editor, undo) can leave a notification about an item that changed.
 *
 * The sync runs even if the caller is cancelled once the change may have been stored, and a sync
 * failure never fails the change itself: the user's edit matters more than the notification.
 */
class ReminderSyncingFoodItemRepository(
  private val delegate: FoodItemRepository,
  private val sync: ReminderNotificationSync,
) : FoodItemRepository by delegate {
  // A new item has no notification, and a restored (undone) delete only brings back what the
  // reminder history already covers, so adding needs no sync.
  override suspend fun addItem(item: FoodItem): Long = delegate.addItem(item)

  override suspend fun updateItem(item: FoodItem): Boolean = syncingAfter(item.id) { delegate.updateItem(item) }

  override suspend fun setStatus(id: Long, status: ItemStatus, at: Instant): Boolean = syncingAfter(id) { delegate.setStatus(id, status, at) }

  override suspend fun deleteItem(id: Long): Boolean = syncingAfter(id) { delegate.deleteItem(id) }

  private suspend fun <T> syncingAfter(id: Long, change: suspend () -> T): T =
    try {
      change()
    } finally {
      withContext(NonCancellable) {
        try {
          sync.onItemsChanged(setOf(id))
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          // Logs the failure type only; never item names or ids.
          Log.w(TAG, "Couldn't update reminder notifications after a change: ${e.javaClass.simpleName}")
        }
      }
    }

  private companion object {
    const val TAG = "ReminderSync"
  }
}
