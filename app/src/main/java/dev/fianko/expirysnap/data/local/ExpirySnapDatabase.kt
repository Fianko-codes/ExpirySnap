package dev.fianko.expirysnap.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local-only app database. Schema changes must ship with a Migration; destructive fallback is
 * deliberately not enabled so an upgrade can never silently wipe a user's items.
 *
 * Version 2 adds the `reminder_events` table only; `food_items` is unchanged.
 */
@Database(
  entities = [FoodItemEntity::class, ReminderEventEntity::class],
  version = 2,
  exportSchema = true,
  autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class ExpirySnapDatabase : RoomDatabase() {
  abstract fun foodItemDao(): FoodItemDao

  abstract fun reminderEventDao(): ReminderEventDao

  companion object {
    private const val DATABASE_NAME = "expirysnap.db"

    fun create(context: Context): ExpirySnapDatabase =
      Room.databaseBuilder(context.applicationContext, ExpirySnapDatabase::class.java, DATABASE_NAME).build()
  }
}
