package dev.fianko.expirysnap.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local-only app database. Schema changes must ship with a Migration; destructive fallback is
 * deliberately not enabled so an upgrade can never silently wipe a user's items.
 */
@Database(entities = [FoodItemEntity::class], version = 1, exportSchema = true)
abstract class ExpirySnapDatabase : RoomDatabase() {
  abstract fun foodItemDao(): FoodItemDao

  companion object {
    private const val DATABASE_NAME = "expirysnap.db"

    fun create(context: Context): ExpirySnapDatabase =
      Room.databaseBuilder(context.applicationContext, ExpirySnapDatabase::class.java, DATABASE_NAME).build()
  }
}
