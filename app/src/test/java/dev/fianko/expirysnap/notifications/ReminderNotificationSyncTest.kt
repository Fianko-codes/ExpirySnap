package dev.fianko.expirysnap.notifications

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.data.reminder.RoomReminderHistory
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.testing.FakeReminderNotifier
import dev.fianko.expirysnap.testing.FakeReminderSettingsRepository
import dev.fianko.expirysnap.testing.MutableClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Item changes against the notifications they affect, with a real database, the real reminder
 * check and the repository the app's screens use.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReminderNotificationSyncTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val zone: ZoneId = ZoneId.of("Europe/London")
  private val clock = MutableClock(Instant.parse("2026-10-14T08:00:00Z"), zone)
  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  private val settings = FakeReminderSettingsRepository(ReminderSettings(enabled = true))
  private val notifier = FakeReminderNotifier()
  private val lock = Mutex()
  private lateinit var database: ExpirySnapDatabase
  private lateinit var stored: OfflineFoodItemRepository
  private lateinit var sync: ReminderNotificationSync
  /** What the app's screens write through. */
  private lateinit var items: FoodItemRepository

  @Before
  fun open() {
    context.deleteDatabase(DATABASE_NAME)
    database = Room.databaseBuilder(context, ExpirySnapDatabase::class.java, DATABASE_NAME).build()
    stored = OfflineFoodItemRepository(database.foodItemDao())
    sync = ReminderNotificationSync(stored, notifier, lock)
    items = ReminderSyncingFoodItemRepository(stored, sync)
  }

  @After
  fun close() {
    database.close()
    context.deleteDatabase(DATABASE_NAME)
  }

  private fun newCheck(notifier: ReminderNotifier = this.notifier, items: FoodItemRepository = stored) =
    ReminderCheck(settings, items, RoomReminderHistory(database.reminderEventDao()), notifier, clock.provider(), lock)

  private suspend fun save(id: Long, daysAway: Long, name: String = "Item $id", type: DateType = DateType.USE_BY): FoodItem {
    val item = FoodItem(id = id, name = name, date = today.plusDays(daysAway), dateType = type, createdAt = Instant.EPOCH)
    stored.addItem(item)
    return item
  }

  private val now: Instant
    get() = clock.instant

  private fun group(): ReminderMessage.Grouped? = notifier.showingMessage(AndroidReminderNotifier.GROUP_TAG) as ReminderMessage.Grouped?

  private fun single(id: Long): ReminderMessage.Single? = notifier.showingMessage(AndroidReminderNotifier.itemTag(id)) as ReminderMessage.Single?

  // ---- Single reminders ----

  @Test
  fun deletingAnItem_cancelsItsReminder() = runTest {
    save(1, 1)
    newCheck().run()
    assertTrue(single(1) != null)

    assertTrue(items.deleteItem(1))
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun consumingAnItem_cancelsItsReminder() = runTest {
    save(1, 1)
    newCheck().run()
    items.setStatus(1, ItemStatus.CONSUMED, now)
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun discardingAnItem_cancelsItsReminder() = runTest {
    save(1, 1)
    newCheck().run()
    items.setStatus(1, ItemStatus.DISCARDED, now)
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun editingTheDate_cancelsTheStaleReminder_andTheNewDateIsRemindedAfresh() = runTest {
    val item = save(1, 1)
    newCheck().run()

    items.updateItem(item.copy(date = today.plusDays(3)))
    assertTrue(notifier.showingTags().isEmpty())

    assertEquals(ReminderCheckResult.Posted(1), newCheck().run())
    val reminder = single(1)!!.reminder
    assertEquals(today.plusDays(3), reminder.item.date)
    assertEquals(ReminderThreshold.THREE_DAYS, reminder.threshold)
  }

  @Test
  fun renaming_rewritesTheReminderSilently_withItsOriginalWording() = runTest {
    val item = save(1, 1, name = "Milk")
    newCheck().run()
    clock.instant = clock.instant.plus(Duration.ofHours(3))

    items.updateItem(item.copy(name = "Oat milk"))
    val reminder = single(1)!!.reminder
    assertEquals("Oat milk", reminder.item.name)
    assertEquals(1, reminder.daysRemaining)
    assertEquals(AndroidReminderNotifier.itemTag(1), notifier.updates.single().first)
    // Only the check's own post alerted; the rewrite went through update().
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun restoredItem_isNotRenotifiedForTheSameThreshold_butGetsTheNextOne() = runTest {
    save(1, 3)
    newCheck().run()
    items.setStatus(1, ItemStatus.CONSUMED, now)
    items.setStatus(1, ItemStatus.ACTIVE, now)

    // Restoring doesn't bring back a notification the user already had.
    assertTrue(notifier.showingTags().isEmpty())
    assertEquals(ReminderCheckResult.NothingDue, newCheck().run())

    clock.instant = clock.instant.plus(Duration.ofDays(2))
    assertEquals(ReminderCheckResult.Posted(1), newCheck().run())
    assertEquals(ReminderThreshold.ONE_DAY, single(1)!!.reminder.threshold)
  }

  @Test
  fun undoingADelete_doesNotResendTheReminder() = runTest {
    val item = save(1, 1)
    newCheck().run()
    items.deleteItem(1)
    items.addItem(item)
    assertEquals(ReminderCheckResult.NothingDue, newCheck().run())
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun changingAnItemWithoutANotification_touchesNothing() = runTest {
    save(1, 1)
    val other = save(2, 30)
    newCheck().run()
    items.updateItem(other.copy(name = "Renamed"))
    items.deleteItem(2)
    assertTrue(single(1) != null)
    assertTrue(notifier.updates.isEmpty())
  }

  // ---- Grouped reminders ----

  @Test
  fun groupedReminder_dropsEachChangedItem_untilNoneRemain() = runTest {
    save(1, 1, name = "Apples")
    val bread = save(2, 1, name = "Bread")
    save(3, 3, name = "Cheese")
    newCheck().run()
    assertEquals(listOf(1L, 2L, 3L), group()!!.reminders.map { it.item.id })

    items.deleteItem(2)
    assertEquals(listOf(1L, 3L), group()!!.reminders.map { it.item.id })

    items.setStatus(1, ItemStatus.CONSUMED, now)
    // One left: it stays in the group notification, which now reads "1 food date".
    assertEquals(listOf(3L), group()!!.reminders.map { it.item.id })

    items.updateItem(bread) // No longer stored; nothing to update.
    items.setStatus(3, ItemStatus.DISCARDED, now)
    assertNull(group())
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun groupedReminder_keepsItemsBeyondTheVisibleLines() = runTest {
    for (id in 1L..8L) save(id, 1)
    newCheck().run()
    assertEquals(8, group()!!.reminders.size)

    items.deleteItem(4)
    assertEquals((1L..8L).filter { it != 4L }, group()!!.reminders.map { it.item.id })
  }

  @Test
  fun groupedReminder_dateEditRemovesOnlyThatItem() = runTest {
    val first = save(1, 1)
    save(2, 1)
    newCheck().run()
    items.updateItem(first.copy(date = today.plusDays(10)))
    assertEquals(listOf(2L), group()!!.reminders.map { it.item.id })
  }

  // ---- Notifications from the previous app version ----

  @Test
  fun legacyNotifications_areRemovedWhenTheyMayMentionTheChangedItem() = runTest {
    save(5, 1)
    save(6, 1)
    notifier.showLegacy(AndroidReminderNotifier.itemTag(5), itemId = 5)
    notifier.showLegacy(AndroidReminderNotifier.itemTag(6), itemId = 6)
    notifier.showLegacy(AndroidReminderNotifier.GROUP_TAG, itemId = null)

    items.setStatus(5, ItemStatus.CONSUMED, now)
    // Its own single goes, and so does the group, whose items can't be checked; item 6's stays.
    assertEquals(setOf(AndroidReminderNotifier.itemTag(6)), notifier.showingTags())
  }

  // ---- Turning reminders off ----

  @Test
  fun clearAll_removesEveryReminderNotification() = runTest {
    save(1, 1)
    newCheck().run()
    save(2, 1)
    save(3, 1)
    clock.instant = clock.instant.plus(Duration.ofHours(1))
    newCheck().run()
    notifier.showLegacy("reminder-item-99", itemId = 99)
    assertEquals(3, notifier.showingTags().size)

    sync.clearAll()
    assertTrue(notifier.showingTags().isEmpty())
  }

  // ---- Failures and races ----

  @Test
  fun syncFailure_neverFailsTheUsersChange() = runTest {
    save(1, 1)
    val broken =
      object : ReminderNotifier by notifier {
        override fun showingReminders(): List<ShowingReminders> = throw IllegalStateException("notification service unavailable")
      }
    val brokenItems = ReminderSyncingFoodItemRepository(stored, ReminderNotificationSync(stored, broken, lock))
    assertTrue(brokenItems.deleteItem(1))
    assertNull(stored.getItem(1))
  }

  /**
   * A check is part-way through posting about an item when the user deletes it. Without the
   * shared lock, the deletion's cleanup could run before the post lands and leave a notification
   * about a deleted item showing.
   */
  @Test
  fun deletionDuringARunningCheck_neverLeavesAStaleNotification() = runBlocking {
    save(1, 1)
    val posting = CountDownLatch(1)
    val release = CountDownLatch(1)
    val gated =
      object : ReminderNotifier by notifier {
        override fun post(message: ReminderMessage): PostResult {
          posting.countDown()
          release.await(5, TimeUnit.SECONDS)
          return notifier.post(message)
        }
      }

    withTimeout(10_000) {
      val check = async(Dispatchers.IO) { newCheck(notifier = gated).run() }
      posting.await(5, TimeUnit.SECONDS)
      val delete = async(Dispatchers.IO) { items.deleteItem(1) }
      // Wait until the deletion is stored and its cleanup is waiting for the check.
      while (stored.getItem(1) != null) Thread.sleep(5)
      release.countDown()
      assertEquals(ReminderCheckResult.Posted(1), check.await())
      assertTrue(delete.await())
    }
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun remindersTurnedOffWhileACheckReadsItems_postsNothing() = runTest {
    save(1, 1)
    val turnsOffWhileReading =
      object : FoodItemRepository by stored {
        override suspend fun getActiveItemsDated(from: LocalDate, to: LocalDate): List<FoodItem> {
          val found = stored.getActiveItemsDated(from, to)
          settings.set(ReminderSettings(enabled = false))
          sync.clearAll()
          return found
        }
      }
    assertEquals(ReminderCheckResult.Disabled, newCheck(items = turnsOffWhileReading).run())
    assertTrue(notifier.posted.isEmpty())
    assertTrue(notifier.showingTags().isEmpty())
  }

  @Test
  fun twoChecksAndAnEditAtOnce_postOnce_andShowTheEditedState() = runBlocking {
    val item = save(1, 1, name = "Milk")
    withTimeout(10_000) {
      listOf(
          async(Dispatchers.IO) { newCheck().run() },
          async(Dispatchers.IO) { newCheck().run() },
          async(Dispatchers.IO) { items.updateItem(item.copy(name = "Oat milk")) },
        )
        .awaitAll()
    }
    assertEquals(1, notifier.posted.size)
    // Whichever order they ran in, what's showing names the item as edited.
    assertEquals("Oat milk", single(1)!!.reminder.item.name)
    assertFalse(notifier.showingTags().contains(AndroidReminderNotifier.GROUP_TAG))
  }

  private companion object {
    const val DATABASE_NAME = "sync-test.db"
  }
}
