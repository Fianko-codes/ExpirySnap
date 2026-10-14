package dev.fianko.expirysnap.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.ItemStatus
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Upgrading from version 1 must keep every saved item exactly as it was.
 *
 * This builds a genuine version-1 database from the exported 1.json and opens it with the current
 * Room database, which runs the migration and then validates every table against the current
 * schema. (MigrationTestHelper can't be used: Robolectric doesn't see test assets, and room-testing
 * 2.8 needs a newer kotlinx-serialization than the app ships.) The instrumented
 * DatabaseMigrationDeviceTest runs the same upgrade on a device.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DatabaseMigrationTest {

  private val context: Context = ApplicationProvider.getApplicationContext()

  @Before
  @After
  fun deleteDatabase() {
    context.deleteDatabase(TEST_DB)
  }

  @Test
  fun migrate1To2_preservesItemsAndAddsReminderHistory() = runTest {
    createVersion1Database().use { db ->
      db.insertV1Item(id = 1, name = "Greek yogurt", date = LocalDate.of(2026, 10, 17), type = "USE_BY", status = "ACTIVE")
      db.insertV1Item(id = 7, name = "Bread", date = LocalDate.of(2026, 10, 15), type = "BEST_BEFORE", status = "CONSUMED")
    }

    val database = Room.databaseBuilder(context, ExpirySnapDatabase::class.java, TEST_DB).build()
    try {
      val repository = OfflineFoodItemRepository(database.foodItemDao())
      val items = repository.observeItems().first()
      assertEquals(listOf(7L, 1L), items.map { it.id })
      val yogurt = items.single { it.id == 1L }
      assertEquals("Greek yogurt", yogurt.name)
      assertEquals(LocalDate.of(2026, 10, 17), yogurt.date)
      assertEquals(DateType.USE_BY, yogurt.dateType)
      assertEquals(ItemStatus.ACTIVE, yogurt.status)
      assertEquals(ItemStatus.CONSUMED, items.single { it.id == 7L }.status)
      assertEquals(emptyList<ReminderEventEntity>(), database.reminderEventDao().getAll())
      // New ids continue after the existing ones.
      assertEquals(8L, repository.addItem(yogurt.copy(id = 0)))
      assertEquals(2, database.openHelper.readableDatabase.version)
    } finally {
      database.close()
    }
  }

  /** Recreates exactly what Room 2.x wrote for schema version 1, from the exported schema file. */
  private fun createVersion1Database(): SQLiteDatabase {
    val schema = JSONObject(schemaFile(1).readText()).getJSONObject("database")
    val path = context.getDatabasePath(TEST_DB).apply { parentFile?.mkdirs() }
    val db = SQLiteDatabase.openOrCreateDatabase(path, null)
    val entities = schema.getJSONArray("entities")
    for (i in 0 until entities.length()) {
      val entity = entities.getJSONObject(i)
      val table = entity.getString("tableName")
      db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
      val indices = entity.optJSONArray("indices")
      for (j in 0 until (indices?.length() ?: 0)) {
        db.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
      }
    }
    val setupQueries = schema.getJSONArray("setupQueries")
    for (i in 0 until setupQueries.length()) db.execSQL(setupQueries.getString(i))
    db.version = schema.getInt("version")
    assertEquals(1, db.version)
    return db
  }

  private fun schemaFile(version: Int): File {
    val relative = "schemas/dev.fianko.expirysnap.data.local.ExpirySnapDatabase/$version.json"
    return listOf(File(relative), File("app/$relative")).first { it.exists() }
  }

  private fun SQLiteDatabase.insertV1Item(id: Long, name: String, date: LocalDate, type: String, status: String) {
    val values =
      ContentValues().apply {
        put("id", id)
        put("name", name)
        put("date_epoch_day", date.toEpochDay())
        put("date_type", type)
        put("status", status)
        put("created_at", 1_790_000_000_000)
        put("updated_at", 1_790_000_000_000)
      }
    insertOrThrow("food_items", null, values)
  }

  private companion object {
    const val TEST_DB = "migration-test.db"
  }
}
