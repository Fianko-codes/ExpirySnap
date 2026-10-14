package dev.fianko.expirysnap.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class FoodItemRepositoryTest {
  private lateinit var db: ExpirySnapDatabase
  private lateinit var repository: FoodItemRepository

  @Before
  fun setUp() {
    db =
      Room.inMemoryDatabaseBuilder(
          ApplicationProvider.getApplicationContext<Context>(),
          ExpirySnapDatabase::class.java,
        )
        .allowMainThreadQueries()
        .build()
    repository = OfflineFoodItemRepository(db.foodItemDao())
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun item(
    name: String,
    date: LocalDate,
    type: DateType = DateType.EXPIRY,
    status: ItemStatus = ItemStatus.ACTIVE,
  ) =
    FoodItem(
      name = name,
      date = date,
      dateType = type,
      status = status,
      createdAt = Instant.ofEpochMilli(1_790_000_000_000),
      updatedAt = Instant.ofEpochMilli(1_790_000_000_000),
    )

  @Test
  fun emptyDatabase() = runTest {
    assertTrue(repository.observeItems().first().isEmpty())
    assertNull(repository.getItem(999))
  }

  @Test
  fun addAndGet() = runTest {
    val original = item("Milk", LocalDate.of(2026, 10, 18), DateType.USE_BY)

    val id = repository.addItem(original)

    assertTrue(id > 0)
    assertEquals(original.copy(id = id), repository.getItem(id))
  }

  @Test
  fun observeOrderedByDateThenName() = runTest {
    repository.addItem(item("banana", LocalDate.of(2026, 10, 20)))
    repository.addItem(item("Apple", LocalDate.of(2026, 10, 20)))
    repository.addItem(item("Cheese", LocalDate.of(2026, 10, 15)))

    val names = repository.observeItems().first().map { it.name }

    assertEquals(listOf("Cheese", "Apple", "banana"), names)
  }

  @Test
  fun updateItem() = runTest {
    val id = repository.addItem(item("Milk", LocalDate.of(2026, 10, 18)))
    val saved = repository.getItem(id)!!

    val updated =
      repository.updateItem(
        saved.copy(
          name = "Oat milk",
          date = LocalDate.of(2026, 11, 1),
          dateType = DateType.BEST_BEFORE,
        )
      )

    assertTrue(updated)
    val reloaded = repository.getItem(id)!!
    assertEquals("Oat milk", reloaded.name)
    assertEquals(LocalDate.of(2026, 11, 1), reloaded.date)
    assertEquals(DateType.BEST_BEFORE, reloaded.dateType)
  }

  @Test
  fun updateMissingReturnsFalse() = runTest {
    val updated = repository.updateItem(item("Ghost", LocalDate.of(2026, 1, 1)).copy(id = 42))

    assertFalse(updated)
    assertTrue(repository.observeItems().first().isEmpty())
  }

  @Test
  fun setStatus() = runTest {
    val id = repository.addItem(item("Yogurt", LocalDate.of(2026, 10, 30)))
    val before = repository.getItem(id)!!
    val at = Instant.ofEpochMilli(1_791_000_000_000)

    val changed = repository.setStatus(id, ItemStatus.CONSUMED, at)

    assertTrue(changed)
    val after = repository.getItem(id)!!
    assertEquals(ItemStatus.CONSUMED, after.status)
    assertEquals(at, after.updatedAt)
    assertEquals(before.createdAt, after.createdAt)
  }

  @Test
  fun setStatusMissingReturnsFalse() = runTest {
    val at = Instant.ofEpochMilli(1_791_000_000_000)

    assertFalse(repository.setStatus(999, ItemStatus.DISCARDED, at))
  }

  @Test
  fun deleteAndUndo() = runTest {
    val id = repository.addItem(item("Bread", LocalDate.of(2026, 10, 16)))
    val saved = repository.getItem(id)!!

    assertTrue(repository.deleteItem(id))
    assertNull(repository.getItem(id))
    assertFalse(repository.deleteItem(id))

    // Undo re-inserts the item with its original id.
    assertEquals(id, repository.addItem(saved))
    assertEquals(saved, repository.getItem(id))
  }

  @Test
  fun datesAreCalendarDates() = runTest {
    val leapId = repository.addItem(item("Leap", LocalDate.of(2028, 2, 29)))
    val oldId = repository.addItem(item("Old", LocalDate.of(1999, 12, 31)))

    assertEquals(LocalDate.of(2028, 2, 29), repository.getItem(leapId)!!.date)
    assertEquals(LocalDate.of(1999, 12, 31), repository.getItem(oldId)!!.date)
  }
}
