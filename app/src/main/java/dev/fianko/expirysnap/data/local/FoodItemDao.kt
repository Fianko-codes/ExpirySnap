package dev.fianko.expirysnap.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodItemDao {
  @Query("SELECT * FROM food_items ORDER BY date_epoch_day ASC, name COLLATE NOCASE ASC, id ASC")
  fun observeAll(): Flow<List<FoodItemEntity>>

  @Query("SELECT * FROM food_items WHERE id = :id")
  suspend fun getById(id: Long): FoodItemEntity?

  @Query("SELECT * FROM food_items WHERE status = :status AND date_epoch_day BETWEEN :fromEpochDay AND :toEpochDay")
  suspend fun getByStatusInDateRange(status: String, fromEpochDay: Long, toEpochDay: Long): List<FoodItemEntity>

  /** Returns the new row id. Aborts if [item] reuses an existing id. */
  @Insert suspend fun insert(item: FoodItemEntity): Long

  /** Returns the number of rows updated (0 if the item no longer exists). */
  @Update suspend fun update(item: FoodItemEntity): Int

  @Query("UPDATE food_items SET status = :status, updated_at = :updatedAtMillis WHERE id = :id")
  suspend fun updateStatus(id: Long, status: String, updatedAtMillis: Long): Int

  @Query("DELETE FROM food_items WHERE id = :id")
  suspend fun deleteById(id: Long): Int
}
