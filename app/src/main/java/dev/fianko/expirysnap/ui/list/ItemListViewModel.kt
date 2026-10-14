package dev.fianko.expirysnap.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.domain.FilterCounts
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemFilter
import dev.fianko.expirysnap.domain.ItemListContent
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.buildItemList
import dev.fianko.expirysnap.domain.todayFlow
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Transient feedback shown in a snackbar. [id] makes repeated messages of the same kind distinct. */
sealed interface ListMessage {
  val id: Long

  /** [item] is the deleted item, kept so it can be restored. */
  data class Deleted(override val id: Long, val item: FoodItem) : ListMessage

  /** [previous] is the item before its status changed, kept so it can be restored. */
  data class StatusChanged(override val id: Long, val previous: FoodItem, val newStatus: ItemStatus) : ListMessage

  data class ActionFailed(override val id: Long) : ListMessage
}

data class ItemListUiState(
  val today: LocalDate,
  val isLoading: Boolean = true,
  val loadFailed: Boolean = false,
  val filter: ItemFilter = ItemFilter.ACTIVE,
  val query: String = "",
  val isSearchActive: Boolean = false,
  val content: ItemListContent = ItemListContent(emptyList(), FilterCounts(0, 0, 0, 0), totalItems = 0),
  val message: ListMessage? = null,
) {
  /** No items have ever been added (or all were deleted): show the first-run empty state. */
  val isFirstRun: Boolean
    get() = !isLoading && !loadFailed && content.totalItems == 0
}

@OptIn(ExperimentalCoroutinesApi::class)
class ItemListViewModel(
  private val repository: FoodItemRepository,
  private val clock: () -> Clock,
  today: Flow<LocalDate> = todayFlow(clock),
) : ViewModel() {
  private val filter = MutableStateFlow(ItemFilter.ACTIVE)
  private val query = MutableStateFlow("")
  private val isSearchActive = MutableStateFlow(false)
  private val message = MutableStateFlow<ListMessage?>(null)
  private val reloadRequests = MutableStateFlow(0)
  private var nextMessageId = 0L

  private val items =
    reloadRequests.flatMapLatest {
      repository
        .observeItems()
        .map<List<FoodItem>, Result<List<FoodItem>>> { Result.success(it) }
        .catch { emit(Result.failure(it)) }
    }

  private val controls = combine(filter, query, isSearchActive, message) { f, q, s, m -> Controls(f, q, s, m) }

  val uiState: StateFlow<ItemListUiState> =
    combine(items, today, controls) { result, today, c ->
        val list = result.getOrNull()
        ItemListUiState(
          today = today,
          isLoading = false,
          loadFailed = list == null,
          filter = c.filter,
          query = c.query,
          isSearchActive = c.isSearchActive,
          content = buildItemList(list.orEmpty(), today, c.filter, c.query),
          message = c.message,
        )
      }
      .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ItemListUiState(today = LocalDate.now(clock())),
      )

  fun onFilterChange(newFilter: ItemFilter) {
    filter.value = newFilter
  }

  fun onQueryChange(newQuery: String) {
    query.value = newQuery
  }

  fun onSearchActiveChange(active: Boolean) {
    isSearchActive.value = active
    if (!active) query.value = ""
  }

  fun retryLoad() {
    reloadRequests.update { it + 1 }
  }

  fun markConsumed(item: FoodItem) = changeStatus(item, ItemStatus.CONSUMED)

  fun markDiscarded(item: FoodItem) = changeStatus(item, ItemStatus.DISCARDED)

  /** Moves a consumed or discarded item back to the active list. */
  fun restoreToActive(item: FoodItem) = changeStatus(item, ItemStatus.ACTIVE)

  fun delete(item: FoodItem) = perform {
    if (repository.deleteItem(item.id)) post { ListMessage.Deleted(it, item) }
  }

  /** Reverses the action described by [shown]. */
  fun undo(shown: ListMessage) {
    message.compareAndSet(shown, null)
    perform {
      when (shown) {
        is ListMessage.Deleted -> repository.addItem(shown.item)
        is ListMessage.StatusChanged -> repository.updateItem(shown.previous)
        is ListMessage.ActionFailed -> Unit
      }
    }
  }

  fun onMessageShown(shown: ListMessage) {
    message.compareAndSet(shown, null)
  }

  private fun changeStatus(item: FoodItem, status: ItemStatus) {
    if (item.status == status) return
    perform {
      if (repository.setStatus(item.id, status, Instant.now(clock()))) {
        post { ListMessage.StatusChanged(it, item, status) }
      }
    }
  }

  private fun post(create: (Long) -> ListMessage) {
    message.value = create(++nextMessageId)
  }

  private fun perform(block: suspend () -> Unit) {
    viewModelScope.launch {
      try {
        block()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        post { ListMessage.ActionFailed(it) }
      }
    }
  }

  private data class Controls(
    val filter: ItemFilter,
    val query: String,
    val isSearchActive: Boolean,
    val message: ListMessage?,
  )
}
