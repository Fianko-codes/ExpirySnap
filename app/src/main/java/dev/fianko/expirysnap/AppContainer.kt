package dev.fianko.expirysnap

import android.content.Context
import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.data.reminder.DataStorePermissionRequestHistory
import dev.fianko.expirysnap.data.reminder.DataStoreReminderSettingsRepository
import dev.fianko.expirysnap.data.reminder.PermissionRequestHistory
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.data.reminder.RoomReminderHistory
import dev.fianko.expirysnap.notifications.AndroidReminderNotifier
import dev.fianko.expirysnap.notifications.ReminderCheck
import dev.fianko.expirysnap.notifications.ReminderNotificationSync
import dev.fianko.expirysnap.notifications.ReminderNotifier
import dev.fianko.expirysnap.notifications.ReminderScheduler
import dev.fianko.expirysnap.notifications.ReminderSyncingFoodItemRepository
import dev.fianko.expirysnap.notifications.WorkManagerReminderScheduler
import dev.fianko.expirysnap.notifications.syncWith
import java.time.Clock
import kotlinx.coroutines.sync.Mutex

/** Manual dependency container, created once per process by [ExpirySnapApplication]. */
class AppContainer(context: Context) {
  private val database by lazy { ExpirySnapDatabase.create(context) }

  /** Direct database access, for code that must not trigger a notification sync. */
  private val storedItems: FoodItemRepository by lazy { OfflineFoodItemRepository(database.foodItemDao()) }

  /** What screens use: every change also updates any reminder notification about the item. */
  val foodItemRepository: FoodItemRepository by lazy { ReminderSyncingFoodItemRepository(storedItems, reminderNotificationSync) }

  /** Re-read on each use so time-zone changes are picked up. */
  val clock: () -> Clock = { Clock.systemDefaultZone() }

  val reminderSettings: ReminderSettingsRepository by lazy { DataStoreReminderSettingsRepository.create(context) }

  val reminderNotifier: ReminderNotifier by lazy { AndroidReminderNotifier(context) }

  val reminderScheduler: ReminderScheduler by lazy { WorkManagerReminderScheduler(context) }

  /** Device-local; kept out of backups. */
  val permissionRequestHistory: PermissionRequestHistory by lazy { DataStorePermissionRequestHistory.create(context) }

  /** Serializes posting reminders with correcting them after item changes; one per process. */
  private val notificationLock = Mutex()

  val reminderNotificationSync: ReminderNotificationSync by lazy {
    ReminderNotificationSync(storedItems, reminderNotifier, notificationLock)
  }

  val reminderCheck: ReminderCheck by lazy {
    ReminderCheck(reminderSettings, storedItems, RoomReminderHistory(database.reminderEventDao()), reminderNotifier, clock, notificationLock)
  }

  suspend fun syncReminderSchedule() = reminderScheduler.syncWith(reminderSettings)
}
