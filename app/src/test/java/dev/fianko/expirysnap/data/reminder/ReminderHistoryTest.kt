package dev.fianko.expirysnap.data.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.data.local.ReminderEventEntity
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.ONE_DAY
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.SEVEN_DAYS
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.THREE_DAYS
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReminderHistoryTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val today: LocalDate = LocalDate.of(2026, 10, 14)
  private val now: Instant = Instant.parse("2026-10-14T09:00:00Z")

  private lateinit var database: ExpirySnapDatabase
  private lateinit var history: RoomReminderHistory
  private lateinit var items: OfflineFoodItemRepository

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

  private fun openDatabase() {
    database = Room.databaseBuilder(context, ExpirySnapDatabase::class.java, DATABASE_NAME).build()
    history = RoomReminderHistory(database.reminderEventDao())
    items = OfflineFoodItemRepository(database.foodItemDao())
  }

  private suspend fun saved(id: Long, daysAway: Long, status: ItemStatus = ItemStatus.ACTIVE): FoodItem {
    val item = FoodItem(id = id, name = "Item $id", date = today.plusDays(daysAway), dateType = DateType.USE_BY, status = status, createdAt = now)
    items.addItem(item)
    return item
  }

  private fun due(item: FoodItem, threshold: ReminderThreshold) =
    DueReminder(item, threshold, (item.date.toEpochDay() - today.toEpochDay()).toInt())

  /** Claims and posts, as a successful check would. Returns the reminders that were posted. */
  private suspend fun send(vararg reminders: DueReminder, at: Instant = now): List<DueReminder> {
    val claim = history.claim(reminders.toList(), at)
    history.markPosted(claim, at)
    return claim.reminders
  }

  private suspend fun storedStates(): List<String> = database.reminderEventDao().getAll().map { it.state }

  @Test
  fun firstEligibleReminder_isClaimedAndRecordedOnlyWhenPosted() = runTest {
    val yogurt = saved(1, 3)
    val claim = history.claim(listOf(due(yogurt, THREE_DAYS)), now)
    assertEquals(1, claim.reminders.size)
    assertEquals(listOf(ReminderEventEntity.STATE_CLAIMED), storedStates())

    history.markPosted(claim, now)
    assertEquals(listOf(ReminderEventEntity.STATE_POSTED), storedStates())
  }

  @Test
  fun secondCheck_doesNotRepost() = runTest {
    val yogurt = saved(1, 3)
    assertEquals(1, send(due(yogurt, THREE_DAYS)).size)
    assertTrue(send(due(yogurt, THREE_DAYS), at = now.plusSeconds(12 * 3600)).isEmpty())
  }

  @Test
  fun differentThresholds_produceDistinctReminders() = runTest {
    val yogurt = saved(1, 3)
    assertEquals(1, send(due(yogurt, THREE_DAYS)).size)
    assertEquals(1, send(due(yogurt, ONE_DAY)).size)
    assertEquals(2, database.reminderEventDao().getAll().size)
  }

  @Test
  fun olderThreshold_isNeverSentAfterACloserOne() = runTest {
    // e.g. the user enables "7 days" after the 1-day reminder was already sent.
    val yogurt = saved(1, 1)
    assertEquals(1, send(due(yogurt, ONE_DAY)).size)
    assertTrue(send(due(yogurt, THREE_DAYS)).isEmpty())
    assertTrue(send(due(yogurt, SEVEN_DAYS)).isEmpty())
  }

  @Test
  fun editedDate_startsAfreshAndStaleDateIsNotClaimed() = runTest {
    val yogurt = saved(1, 3)
    send(due(yogurt, THREE_DAYS))

    val edited = yogurt.copy(date = today.plusDays(5))
    items.updateItem(edited)
    // A check still holding the old date can't post about it any more.
    assertTrue(history.claim(listOf(due(yogurt, ONE_DAY)), now).reminders.isEmpty())
    // The new date has no history yet.
    assertEquals(1, send(due(edited, THREE_DAYS)).size)
  }

  @Test
  fun consumedOrDiscardedItem_cannotBeClaimed() = runTest {
    val milk = saved(1, 1)
    val bread = saved(2, 1)
    // Status changes after the check loaded the items.
    items.setStatus(milk.id, ItemStatus.CONSUMED, now)
    items.setStatus(bread.id, ItemStatus.DISCARDED, now)
    assertTrue(history.claim(listOf(due(milk, ONE_DAY), due(bread, ONE_DAY)), now).reminders.isEmpty())
  }

  @Test
  fun deletedItem_cannotBeClaimedAndItsHistoryIsPruned() = runTest {
    val milk = saved(1, 3)
    send(due(milk, THREE_DAYS))
    items.deleteItem(milk.id)

    assertTrue(history.claim(listOf(due(milk, ONE_DAY)), now).reminders.isEmpty())
    history.prune(today, now)
    assertTrue(database.reminderEventDao().getAll().isEmpty())
  }

  @Test
  fun restoredItem_keepsHistoryAndOnlyGetsNewThresholds() = runTest {
    val milk = saved(1, 3)
    send(due(milk, THREE_DAYS))
    items.setStatus(milk.id, ItemStatus.CONSUMED, now)
    items.setStatus(milk.id, ItemStatus.ACTIVE, now)

    assertTrue(send(due(milk, THREE_DAYS)).isEmpty())
    assertEquals(1, send(due(milk, ONE_DAY)).size)
  }

  @Test
  fun releasedClaim_blockedPostingDoesNotCountAsDelivered() = runTest {
    val milk = saved(1, 1)
    val blocked = history.claim(listOf(due(milk, ONE_DAY)), now)
    history.release(blocked)
    assertTrue(database.reminderEventDao().getAll().isEmpty())

    assertEquals(1, send(due(milk, ONE_DAY)).size)
  }

  @Test
  fun liveClaim_blocksAnotherCheck_butAbandonedClaimIsTakenOver() = runTest {
    val milk = saved(1, 1)
    val first = history.claim(listOf(due(milk, ONE_DAY)), now)
    assertEquals(1, first.reminders.size)

    assertTrue(history.claim(listOf(due(milk, ONE_DAY)), now.plusSeconds(60)).reminders.isEmpty())

    // The first check crashed before posting; once the lease has passed another check retries.
    val later = now.plus(ReminderHistory.CLAIM_LEASE).plusSeconds(1)
    val retry = history.claim(listOf(due(milk, ONE_DAY)), later)
    assertEquals(1, retry.reminders.size)
    // The crashed check can no longer finalize the reminder it gave up.
    history.markPosted(first, later)
    history.release(first)
    assertEquals(retry.token, database.reminderEventDao().getAll().single().claimToken)
  }

  @Test
  fun twoChecksRacingForSameReminder_onlyOneWins() = runBlocking {
    val milk = saved(1, 1)
    val reminder = due(milk, ONE_DAY)
    val claims =
      (1..8)
        .map { async(Dispatchers.IO) { history.claim(listOf(reminder), now) } }
        .awaitAll()
    assertEquals(1, claims.count { it.reminders.isNotEmpty() })
    assertEquals(1, database.reminderEventDao().getAll().size)
  }

  @Test
  fun restart_preservesHistory() = runTest {
    val milk = saved(1, 3)
    send(due(milk, THREE_DAYS))

    database.close()
    openDatabase()

    assertTrue(send(due(milk, THREE_DAYS)).isEmpty())
  }

  @Test
  fun prune_keepsRecentHistoryAndDropsOldDatesAndExpiredClaims() = runTest {
    val recent = saved(1, -1) // yesterday: kept, today may move back a day across time zones
    val old = saved(2, -3)
    val abandoned = saved(3, 2)
    val dao = database.reminderEventDao()
    fun row(item: FoodItem, state: String, at: Instant) =
      ReminderEventEntity(item.id, item.date.toEpochDay(), 1, state, "t${item.id}", at.toEpochMilli())
    dao.upsert(row(recent, ReminderEventEntity.STATE_POSTED, now))
    dao.upsert(row(old, ReminderEventEntity.STATE_POSTED, now))
    dao.upsert(row(abandoned, ReminderEventEntity.STATE_CLAIMED, now.minus(ReminderHistory.CLAIM_LEASE).minusSeconds(1)))

    history.prune(today, now)

    assertEquals(listOf(recent.id), dao.getAll().map { it.itemId })
  }

  @Test
  fun activeItemsQuery_returnsOnlyActiveItemsInRange() = runTest {
    saved(1, 0)
    saved(2, 7)
    saved(3, 8)
    saved(4, -1)
    saved(5, 2, status = ItemStatus.CONSUMED)
    saved(6, 2, status = ItemStatus.DISCARDED)

    val result = items.getActiveItemsDated(today, today.plusDays(7))
    assertEquals(setOf(1L, 2L), result.map { it.id }.toSet())
  }

  private companion object {
    const val DATABASE_NAME = "reminder-history-test.db"
  }
}
