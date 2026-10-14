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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DatabasePersistenceTest {
  private val context: Context = ApplicationProvider.getApplicationContext<Context>()

  @Before
  fun deleteStaleDatabase() {
    context.deleteDatabase(DATABASE_NAME)
  }

  @After
  fun deleteDatabaseFile() {
    context.deleteDatabase(DATABASE_NAME)
  }

  private fun openDatabase(): ExpirySnapDatabase =
    Room.databaseBuilder(context, ExpirySnapDatabase::class.java, DATABASE_NAME)
      .allowMainThreadQueries()
      .build()

  @Test
  fun dataSurvivesReopen() = runTest {
    val expected =
      FoodItem(
        name = "Yogurt",
        date = LocalDate.of(2026, 10, 25),
        dateType = DateType.USE_BY,
        status = ItemStatus.ACTIVE,
        createdAt = Instant.ofEpochMilli(1_790_000_000_000),
        updatedAt = Instant.ofEpochMilli(1_790_000_000_000),
      )

    val first = openDatabase()
    try {
      OfflineFoodItemRepository(first.foodItemDao()).addItem(expected)
    } finally {
      first.close()
    }

    val reopened = openDatabase()
    try {
      val items = OfflineFoodItemRepository(reopened.foodItemDao()).observeItems().first()

      assertEquals(1, items.size)
      assertEquals(expected.name, items[0].name)
      assertEquals(expected.date, items[0].date)
      assertEquals(expected.dateType, items[0].dateType)
      assertEquals(expected.status, items[0].status)
    } finally {
      reopened.close()
    }
  }

  private companion object {
    const val DATABASE_NAME = "persistence-test.db"
  }
}
