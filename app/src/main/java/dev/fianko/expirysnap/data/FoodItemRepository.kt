package dev.fianko.expirysnap.data

import dev.fianko.expirysnap.data.local.FoodItemDao
import dev.fianko.expirysnap.data.local.toDomain
import dev.fianko.expirysnap.data.local.toEntity
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface FoodItemRepository {
  fun observeItems(): Flow<List<FoodItem>>

  suspend fun getItem(id: Long): FoodItem?

  /** Inserts [item] and returns its id. An item with a non-zero id keeps that id (used for undo). */
  suspend fun addItem(item: FoodItem): Long

  /** Returns false if the item no longer exists. */
  suspend fun updateItem(item: FoodItem): Boolean

  suspend fun setStatus(id: Long, status: ItemStatus, at: Instant): Boolean

  suspend fun deleteItem(id: Long): Boolean
}

class OfflineFoodItemRepository(private val dao: FoodItemDao) : FoodItemRepository {
  override fun observeItems(): Flow<List<FoodItem>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

  override suspend fun getItem(id: Long): FoodItem? = dao.getById(id)?.toDomain()

  override suspend fun addItem(item: FoodItem): Long = dao.insert(item.toEntity())

  override suspend fun updateItem(item: FoodItem): Boolean = dao.update(item.toEntity()) > 0

  override suspend fun setStatus(id: Long, status: ItemStatus, at: Instant): Boolean =
    dao.updateStatus(id, status.name, at.toEpochMilli()) > 0

  override suspend fun deleteItem(id: Long): Boolean = dao.deleteById(id) > 0
}
