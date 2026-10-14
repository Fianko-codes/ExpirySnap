package dev.fianko.expirysnap.testing

import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

/** In-memory repository for ViewModel tests. Set the `fail*` flags to simulate storage errors. */
class FakeFoodItemRepository(initial: List<FoodItem> = emptyList()) : FoodItemRepository {
  private val items = MutableStateFlow(initial)
  private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1

  var failObserve = false
  var failWrites = false

  /** Current stored items, in insertion order. */
  val snapshot: List<FoodItem>
    get() = items.value

  override fun observeItems(): Flow<List<FoodItem>> = flow {
    if (failObserve) throw IOException("observe failed")
    emitAll(items)
  }

  override suspend fun getItem(id: Long): FoodItem? = items.value.firstOrNull { it.id == id }

  override suspend fun addItem(item: FoodItem): Long {
    checkWrite()
    val id = if (item.id != 0L) item.id else nextId++
    check(items.value.none { it.id == id }) { "Duplicate id $id" }
    items.update { it + item.copy(id = id) }
    return id
  }

  override suspend fun updateItem(item: FoodItem): Boolean {
    checkWrite()
    if (items.value.none { it.id == item.id }) return false
    items.update { list -> list.map { if (it.id == item.id) item else it } }
    return true
  }

  override suspend fun setStatus(id: Long, status: ItemStatus, at: Instant): Boolean {
    checkWrite()
    val existing = items.value.firstOrNull { it.id == id } ?: return false
    return updateItem(existing.copy(status = status, updatedAt = at))
  }

  override suspend fun deleteItem(id: Long): Boolean {
    checkWrite()
    val before = items.value.size
    items.update { list -> list.filterNot { it.id == id } }
    return items.value.size < before
  }

  private fun checkWrite() {
    if (failWrites) throw IOException("write failed")
  }
}
