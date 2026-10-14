package dev.fianko.expirysnap.notifications

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.data.reminder.ReminderHistory
import dev.fianko.expirysnap.data.reminder.RoomReminderHistory
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.ONE_DAY
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.SEVEN_DAYS
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.THREE_DAYS
import dev.fianko.expirysnap.testing.FakeReminderNotifier
import dev.fianko.expirysnap.testing.FakeReminderSettingsRepository
import dev.fianko.expirysnap.testing.MutableClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** End-to-end reminder checks against a real Room database, with notifications recorded by a fake. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReminderCheckTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val zone: ZoneId = ZoneId.of("Europe/London")
  // 09:00 local time on 14 October 2026.
  private val clock = MutableClock(Instant.parse("2026-10-14T08:00:00Z"), zone)
  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  private val settings = FakeReminderSettingsRepository(ReminderSettings(enabled = true))
  private val notifier = FakeReminderNotifier()
  private lateinit var database: ExpirySnapDatabase
  private lateinit var items: OfflineFoodItemRepository
  private lateinit var check: ReminderCheck

  @Before
  fun open() {
    context.deleteDatabase(DATABASE_NAME)
    openDatabase()
  }

  @After
  fun close() {
    database.close()
    context.deleteDatabase(DATABASE_NAME)
  }

  /** Opening again on the same file is how an app restart looks to the check. */
  private fun openDatabase() {
    database = Room.databaseBuilder(context, ExpirySnapDatabase::class.java, DATABASE_NAME).build()
    items = OfflineFoodItemRepository(database.foodItemDao())
    check = newCheck()
  }

  private fun newCheck() = ReminderCheck(settings, items, RoomReminderHistory(database.reminderEventDao()), notifier, clock.provider())

  private suspend fun save(
    id: Long,
    daysAway: Long,
    type: DateType = DateType.USE_BY,
    name: String = "Item $id",
    status: ItemStatus = ItemStatus.ACTIVE,
  ): FoodItem {
    val item = FoodItem(id = id, name = name, date = today.plusDays(daysAway), dateType = type, status = status, createdAt = Instant.EPOCH)
    items.addItem(item)
    return item
  }

  private fun advanceDays(days: Long) {
    clock.instant = clock.instant.plus(Duration.ofDays(days))
  }

  private fun lastSingle(): ReminderMessage.Single = notifier.posted.last() as ReminderMessage.Single

  @Test
  fun disabledByDefault_postsNothing() = runTest {
    settings.set(ReminderSettings())
    save(1, 1)
    assertEquals(ReminderCheckResult.Disabled, check.run())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun firstEligibleReminder_isPosted_andSecondCheckDoesNotRepost() = runTest {
    save(1, 3, name = "Greek yogurt")

    assertEquals(ReminderCheckResult.Posted(1), check.run())
    assertEquals(THREE_DAYS, lastSingle().reminder.threshold)

    clock.instant = clock.instant.plus(Duration.ofHours(12))
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun appRestart_preservesHistory() = runTest {
    save(1, 3)
    check.run()

    database.close()
    openDatabase()

    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun laterThreshold_producesSecondDistinctReminder() = runTest {
    save(1, 3)
    check.run()
    advanceDays(1) // 2 days left: still the 3-day reminder, already sent
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    advanceDays(1) // 1 day left
    assertEquals(ReminderCheckResult.Posted(1), check.run())
    assertEquals(ONE_DAY, lastSingle().reminder.threshold)
    assertEquals(2, notifier.posted.size)
  }

  @Test
  fun missedChecks_sendOnlyTheMostRelevantReminder() = runTest {
    settings.set(ReminderSettings(enabled = true, thresholds = setOf(SEVEN_DAYS, THREE_DAYS, ONE_DAY)))
    save(1, 8)
    check.run()
    assertTrue(notifier.posted.isEmpty())

    // The phone was off for a week; the next check runs with 1 day left.
    advanceDays(7)
    assertEquals(ReminderCheckResult.Posted(1), check.run())
    assertEquals(1, notifier.posted.size)
    assertEquals(ONE_DAY, lastSingle().reminder.threshold)

    // The skipped 7- and 3-day reminders are never sent afterwards.
    assertEquals(ReminderCheckResult.NothingDue, check.run())
  }

  @Test
  fun severalDueItems_areGroupedIntoOneNotification() = runTest {
    save(1, 3, name = "Yogurt")
    save(2, 1, name = "Bread", type = DateType.BEST_BEFORE)
    save(3, 0, name = "Milk")
    settings.set(ReminderSettings(enabled = true, thresholds = ReminderThreshold.entries.toSet()))

    assertEquals(ReminderCheckResult.Posted(3), check.run())
    val grouped = notifier.posted.single() as ReminderMessage.Grouped
    assertEquals(listOf("Milk", "Bread", "Yogurt"), grouped.reminders.map { it.item.name })
  }

  @Test
  fun onlyNewReminders_areIncludedInLaterNotification() = runTest {
    save(1, 3, name = "Yogurt")
    check.run()
    save(2, 3, name = "Cheese")
    check.run()
    assertEquals("Cheese", lastSingle().reminder.item.name)
  }

  @Test
  fun consumedDiscardedAndPastItems_neverProduceReminders() = runTest {
    save(1, 1, status = ItemStatus.CONSUMED)
    save(2, 1, status = ItemStatus.DISCARDED)
    save(3, -1)
    save(4, -10)
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun itemConsumedBeforeItsReminder_isSkipped() = runTest {
    val milk = save(1, 4)
    check.run()
    items.setStatus(milk.id, ItemStatus.CONSUMED, Instant.EPOCH)
    advanceDays(1)
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun deletedItem_producesNoReminder() = runTest {
    val milk = save(1, 1)
    items.deleteItem(milk.id)
    assertEquals(ReminderCheckResult.NothingDue, check.run())
  }

  @Test
  fun restoredItem_getsNewThresholdButNotRepeatOfSentOne() = runTest {
    val milk = save(1, 3)
    check.run()
    items.setStatus(milk.id, ItemStatus.CONSUMED, Instant.EPOCH)
    items.setStatus(milk.id, ItemStatus.ACTIVE, Instant.EPOCH)
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    advanceDays(2)
    assertEquals(ReminderCheckResult.Posted(1), check.run())
    assertEquals(ONE_DAY, lastSingle().reminder.threshold)
  }

  @Test
  fun editedDate_isRemindedAgainstNewDateOnly() = runTest {
    val yogurt = save(1, 3)
    check.run()
    // The user corrects the date to tomorrow: the 1-day reminder for the new date applies.
    items.updateItem(yogurt.copy(date = today.plusDays(1)))
    assertEquals(ReminderCheckResult.Posted(1), check.run())
    assertEquals(today.plusDays(1), lastSingle().reminder.item.date)

    // Moved further out: nothing is due for the new date yet, and nothing stale is re-sent.
    items.updateItem(yogurt.copy(date = today.plusDays(6)))
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertEquals(2, notifier.posted.size)
  }

  @Test
  fun deniedPermission_isNotRecordedAsDelivered() = runTest {
    save(1, 1)
    notifier.access = NotificationAccess.PERMISSION_DENIED
    assertEquals(ReminderCheckResult.Blocked(NotificationAccess.PERMISSION_DENIED), check.run())
    assertTrue(database.reminderEventDao().getAll().isEmpty())

    notifier.access = NotificationAccess.ALLOWED
    assertEquals(ReminderCheckResult.Posted(1), check.run())
  }

  @Test
  fun disabledChannel_isBlockedAndRetriedLater() = runTest {
    save(1, 1)
    notifier.access = NotificationAccess.CHANNEL_BLOCKED
    assertEquals(ReminderCheckResult.Blocked(NotificationAccess.CHANNEL_BLOCKED), check.run())
    notifier.access = NotificationAccess.ALLOWED
    assertEquals(ReminderCheckResult.Posted(1), check.run())
  }

  @Test
  fun permissionRevokedWhilePosting_releasesClaim() = runTest {
    save(1, 1)
    notifier.blockNextPost = true
    check.run()
    assertTrue(database.reminderEventDao().getAll().isEmpty())
    assertEquals(ReminderCheckResult.Posted(1), check.run())
  }

  @Test
  fun postingFailure_releasesClaimSoRetryCanSend() = runTest {
    save(1, 1)
    notifier.failNextPost = IllegalStateException("boom")
    try {
      check.run()
      fail("expected the failure to propagate so the worker can retry")
    } catch (expected: IllegalStateException) {
      // The worker turns this into a retry.
    }
    assertTrue(database.reminderEventDao().getAll().isEmpty())
    assertEquals(ReminderCheckResult.Posted(1), check.run())
  }

  @Test
  fun changingIntervals_changesWhatIsDue() = runTest {
    save(1, 5)
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    settings.set(ReminderSettings(enabled = true, thresholds = setOf(SEVEN_DAYS, THREE_DAYS, ONE_DAY)))
    assertEquals(ReminderCheckResult.Posted(1), check.run())
    assertEquals(SEVEN_DAYS, lastSingle().reminder.threshold)
  }

  @Test
  fun noIntervalsEnabled_postsNothing() = runTest {
    save(1, 0)
    save(2, 1)
    settings.set(ReminderSettings(enabled = true, thresholds = emptySet()))
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun disablingReminders_stopsFurtherPosts() = runTest {
    save(1, 3)
    save(2, 1)
    settings.set(ReminderSettings(enabled = false))
    assertEquals(ReminderCheckResult.Disabled, check.run())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun timeZoneChange_doesNotResendSameThreshold() = runTest {
    // 21:00 in New York on 14 October; the item is dated the 15th, so 1 day remains.
    clock.instant = Instant.parse("2026-10-15T01:00:00Z")
    clock.zoneId = ZoneId.of("America/New_York")
    save(1, 1)
    assertEquals(ReminderCheckResult.Posted(1), check.run())

    // A flight to Tokyo makes it the 15th locally. With 3 and 1 day enabled the 1-day reminder still
    // applies, and it was already sent.
    clock.zoneId = ZoneId.of("Asia/Tokyo")
    assertEquals(ReminderCheckResult.NothingDue, check.run())
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun dateBoundary_justBeforeAndAfterLocalMidnight() = runTest {
    save(1, 2)
    clock.instant = Instant.parse("2026-10-14T22:59:59Z") // 23:59:59 in London (BST)
    assertEquals(ReminderCheckResult.Posted(1), check.run()) // 2 days left: the 3-day threshold
    clock.instant = Instant.parse("2026-10-14T23:00:00Z") // midnight, now the 15th
    assertEquals(ReminderCheckResult.Posted(1), check.run()) // 1 day left
    assertEquals(ONE_DAY, lastSingle().reminder.threshold)
  }

  @Test
  fun twoChecksAtOnce_postTheReminderOnce() = runBlocking {
    save(1, 1)
    val other = newCheck()
    val results = listOf(async(Dispatchers.IO) { check.run() }, async(Dispatchers.IO) { other.run() }).awaitAll()
    assertEquals(1, results.count { it is ReminderCheckResult.Posted })
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun crashBetweenClaimAndPost_isRetriedAfterLease() = runTest {
    val milk = save(1, 1)
    // A previous run claimed the reminder, then the process died before posting.
    val history = RoomReminderHistory(database.reminderEventDao())
    history.claim(dev.fianko.expirysnap.domain.reminder.dueReminders(listOf(milk), today, setOf(ONE_DAY)), clock.instant)

    assertEquals(ReminderCheckResult.NothingDue, check.run())
    clock.instant = clock.instant.plus(ReminderHistory.CLAIM_LEASE).plusSeconds(1)
    assertEquals(ReminderCheckResult.Posted(1), check.run())
  }

  private companion object {
    const val DATABASE_NAME = "reminder-check-test.db"
  }
}
