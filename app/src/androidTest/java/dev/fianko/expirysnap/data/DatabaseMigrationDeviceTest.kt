package dev.fianko.expirysnap.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.ItemStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The 1 → 2 upgrade on a real device's SQLite, using its own database file.
 *
 * Builds a genuine version-1 database from the exported 1.json (which the Room Gradle plugin adds to
 * the test assets) and opens it with the current Room database: Room runs the migration, then
 * validates every table against the current schema. MigrationTestHelper isn't used because
 * room-testing 2.8 needs a newer kotlinx-serialization than the app ships.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationDeviceTest {

  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val context = instrumentation.targetContext

  @Before
  @After
  fun deleteDatabase() {
    context.deleteDatabase(TEST_DB)
  }

  @Test
  fun migrate1To2_keepsEveryItem() = runBlocking {
    createVersion1Database().use { db ->
      db.insertOrThrow(
        "food_items",
        null,
        ContentValues().apply {
          put("id", 3)
          put("name", "Greek yogurt")
          put("date_epoch_day", LocalDate.of(2026, 10, 17).toEpochDay())
          put("date_type", "USE_BY")
          put("status", "ACTIVE")
          put("created_at", 1_790_000_000_000)
          put("updated_at", 1_790_000_000_000)
        },
      )
    }

    val database = Room.databaseBuilder(context, ExpirySnapDatabase::class.java, TEST_DB).build()
    try {
      val item = OfflineFoodItemRepository(database.foodItemDao()).observeItems().first().single()
      assertEquals(3L, item.id)
      assertEquals("Greek yogurt", item.name)
      assertEquals(LocalDate.of(2026, 10, 17), item.date)
      assertEquals(DateType.USE_BY, item.dateType)
      assertEquals(ItemStatus.ACTIVE, item.status)
      assertEquals(0, database.reminderEventDao().getAll().size)
      assertEquals(2, database.openHelper.readableDatabase.version)
    } finally {
      database.close()
    }
  }

  /** Recreates exactly what Room wrote for schema version 1, from the exported schema file. */
  private fun createVersion1Database(): SQLiteDatabase {
    val json = instrumentation.context.assets.open("dev.fianko.expirysnap.data.local.ExpirySnapDatabase/1.json").bufferedReader().use { it.readText() }
    val schema = JSONObject(json).getJSONObject("database")
    val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(TEST_DB).apply { parentFile?.mkdirs() }, null)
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
    return db
  }

  private companion object {
    const val TEST_DB = "migration-device-test.db"
  }
}
