package dev.fianko.expirysnap.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.data.reminder.DataStoreReminderSettingsRepository
import dev.fianko.expirysnap.data.reminder.RoomReminderHistory
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real reminder worker on the device and checks what Android actually shows. The worker is
 * triggered directly instead of waiting for its 12-hour period. It uses an in-memory database and a
 * throwaway settings file, so the app's saved items and preferences are never touched.
 */
@RunWith(AndroidJUnit4::class)
class ReminderDeviceTest {

  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val context: Context = instrumentation.targetContext
  private val manager = context.getSystemService(NotificationManager::class.java)
  // A fixed day keeps the test independent of the device's real date.
  private val zone: ZoneId = ZoneId.systemDefault()
  private val today: LocalDate = LocalDate.of(2026, 10, 14)
  private val clock: () -> Clock = { Clock.fixed(today.atTime(9, 0).atZone(zone).toInstant(), zone) }

  private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val settingsFile = File(context.cacheDir, "reminder-device-test.preferences_pb")
  private lateinit var settings: DataStoreReminderSettingsRepository
  private lateinit var database: ExpirySnapDatabase
  private lateinit var items: OfflineFoodItemRepository
  private lateinit var check: ReminderCheck
  private lateinit var notifier: AndroidReminderNotifier
  /** What the app's screens write through: changes also correct showing notifications. */
  private lateinit var syncingItems: ReminderSyncingFoodItemRepository

  @Before
  fun setUp() {
    // Granting (unlike revoking) doesn't restart the app process.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }
    settingsFile.delete()
    settings = DataStoreReminderSettingsRepository(PreferenceDataStoreFactory.create(scope = settingsScope, produceFile = { settingsFile }))
    database = Room.inMemoryDatabaseBuilder(context, ExpirySnapDatabase::class.java).build()
    items = OfflineFoodItemRepository(database.foodItemDao())
    // One notifier and lock shared by the check and the sync, as in the app's container.
    val lock = Mutex()
    notifier = AndroidReminderNotifier(context)
    check = ReminderCheck(settings, items, RoomReminderHistory(database.reminderEventDao()), notifier, clock, lock)
    syncingItems = ReminderSyncingFoodItemRepository(items, ReminderNotificationSync(items, notifier, lock))
    clearReminderNotifications()
  }

  @After
  fun tearDown() {
    clearReminderNotifications()
    database.close()
    settingsScope.cancel()
    settingsFile.delete()
  }

  private fun clearReminderNotifications() {
    reminderNotifications().forEach { manager.cancel(it.tag, it.id) }
    awaitNotifications { it.isEmpty() }
  }

  private fun reminderNotifications(): List<StatusBarNotification> =
    manager.activeNotifications.filter { it.tag?.startsWith("reminder-") == true }

  /**
   * Android applies notify() and cancel() asynchronously, so the active list can lag for a moment.
   * Waits until it satisfies [condition], then returns it.
   */
  private fun awaitNotifications(condition: (List<StatusBarNotification>) -> Boolean): List<StatusBarNotification> {
    val deadline = System.currentTimeMillis() + 5_000
    var shown = reminderNotifications()
    while (!condition(shown) && System.currentTimeMillis() < deadline) {
      Thread.sleep(50)
      shown = reminderNotifications()
    }
    return shown
  }

  private fun runWorker(): ListenableWorker.Result = runBlocking {
    TestListenableWorkerBuilder<ReminderWorker>(context)
      .setWorkerFactory(
        object : WorkerFactory() {
          override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
            ReminderWorker(appContext, workerParameters, check)
        }
      )
      .build()
      .doWork()
  }

  private fun save(id: Long, name: String, daysAway: Long, type: DateType = DateType.USE_BY, status: ItemStatus = ItemStatus.ACTIVE) =
    runBlocking {
      items.addItem(FoodItem(id = id, name = name, date = today.plusDays(daysAway), dateType = type, status = status, createdAt = Instant.EPOCH))
    }

  @Test
  fun dueReminder_isShownOnce_evenWhenWorkerRunsRepeatedly() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Greek yogurt", 3)

    repeat(3) { assertEquals(ListenableWorker.Result.success(), runWorker()) }

    val shown = awaitNotifications { it.isNotEmpty() }
    assertEquals(1, shown.size)
    val notification = shown.single().notification
    assertEquals(AndroidReminderNotifier.CHANNEL_ID, notification.channelId)
    assertEquals("Greek yogurt has 3 days remaining", notification.extras.getCharSequence("android.title").toString())
    assertEquals(AndroidReminderNotifier.itemTag(1), shown.single().tag)
    // Tapping opens one of this app's activities through an immutable PendingIntent.
    val tap = notification.contentIntent
    assertEquals(context.packageName, tap.creatorPackage)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      assertTrue(tap.isActivity)
      assertTrue(tap.isImmutable)
    }
  }

  @Test
  fun severalDueItems_areGroupedIntoOneNotification() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Milk", 1)
    save(2, "Bread", 1, DateType.BEST_BEFORE)

    runWorker()

    val shown = awaitNotifications { it.isNotEmpty() }.single()
    assertEquals(AndroidReminderNotifier.GROUP_TAG, shown.tag)
    assertEquals("2 food dates are approaching", shown.notification.extras.getCharSequence("android.title").toString())
  }

  @Test
  fun consumedItems_produceNoNotification() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Milk", 1, status = ItemStatus.CONSUMED)
    save(2, "Bread", 1, status = ItemStatus.DISCARDED)

    assertEquals(ListenableWorker.Result.success(), runWorker())
    assertTrue(reminderNotifications().isEmpty())
  }

  @Test
  fun disabledReminders_produceNoNotification() {
    // Reminders are off by default.
    save(1, "Milk", 1)

    assertEquals(ListenableWorker.Result.success(), runWorker())
    assertTrue(reminderNotifications().isEmpty())
  }

  @Test
  fun testNotification_isShownWithoutRecordingHistory() = runBlocking {
    assertEquals(PostResult.POSTED, AndroidReminderNotifier(context).postTest())
    assertEquals(AndroidReminderNotifier.TEST_TAG, awaitNotifications { it.isNotEmpty() }.single().tag)
    assertTrue(database.reminderEventDao().getAll().isEmpty())
  }

  // ---- Keeping showing notifications in step with item changes ----

  @Test
  fun deletingAnItem_removesItsNotificationFromTheDevice() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Milk", 1)
    runWorker()
    // Deleted straight away, possibly before Android lists the new notification.
    runBlocking { syncingItems.deleteItem(1) }
    assertTrue(awaitNotifications { it.isEmpty() }.isEmpty())
    // And it stays gone.
    Thread.sleep(500)
    assertTrue(reminderNotifications().isEmpty())
  }

  @Test
  fun consumingOneGroupedItem_rewritesTheGroupWithoutIt() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Milk", 1)
    save(2, "Bread", 1)
    save(3, "Ham", 1)
    runWorker()

    runBlocking { syncingItems.setStatus(2, ItemStatus.CONSUMED, Instant.EPOCH) }

    val group =
      awaitNotifications { list -> list.singleOrNull()?.notification?.extras?.getCharSequence("android.title")?.startsWith("2 ") == true }.single()
    assertEquals(AndroidReminderNotifier.GROUP_TAG, group.tag)
    assertEquals("2 food dates are approaching", group.notification.extras.getCharSequence("android.title").toString())
    val lines = group.notification.extras.getCharSequenceArray("android.textLines")!!.map { it.toString() }
    assertTrue(lines.none { it.startsWith("Bread") })
    assertEquals(2, lines.size)
  }

  @Test
  fun editingTheDate_removesTheStaleNotification() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Milk", 1)
    runWorker()
    runBlocking {
      val milk = items.getItem(1)!!
      syncingItems.updateItem(milk.copy(date = today.plusDays(20)))
    }
    assertTrue(awaitNotifications { it.isEmpty() }.isEmpty())
    Thread.sleep(500)
    assertTrue(reminderNotifications().isEmpty())
  }

  @Test
  fun clearingReminders_leavesTheTestNotificationAlone() {
    runBlocking { settings.setEnabled(true) }
    save(1, "Milk", 1)
    runWorker()
    notifier.postTest()

    runBlocking { ReminderNotificationSync(items, notifier, Mutex()).clearAll() }
    assertEquals(listOf(AndroidReminderNotifier.TEST_TAG), awaitNotifications { it.size == 1 }.map { it.tag })
  }
}
