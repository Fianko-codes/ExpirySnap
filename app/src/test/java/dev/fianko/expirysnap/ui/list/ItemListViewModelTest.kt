package dev.fianko.expirysnap.ui.list

import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemFilter
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.SectionKind
import dev.fianko.expirysnap.testing.FakeFoodItemRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ItemListViewModelTest {
  private val now = Instant.parse("2026-10-14T10:00:00Z")
  private val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)
  private val today = LocalDate.of(2026, 10, 14)

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun initialStateIsLoading() {
    val vm = newViewModel(FakeFoodItemRepository())

    assertTrue(vm.uiState.value.isLoading)
  }

  @Test
  fun emptyRepositoryShowsFirstRun() = runTest {
    val vm = newViewModel(FakeFoodItemRepository())
    startCollecting(vm)

    val state = vm.uiState.value
    assertFalse(state.isLoading)
    assertFalse(state.loadFailed)
    assertTrue(state.isFirstRun)
    assertTrue(state.content.isEmpty)
  }

  @Test
  fun itemsAreGroupedIntoSections() = runTest {
    val repo =
      FakeFoodItemRepository(
        listOf(item(1, "Milk", -1), item(2, "Eggs", 2), item(3, "Rice", 30)),
      )
    val vm = newViewModel(repo)
    startCollecting(vm)

    val state = vm.uiState.value
    assertFalse(state.isFirstRun)
    assertEquals(
      listOf(SectionKind.EXPIRED, SectionKind.EXPIRING_SOON, SectionKind.LATER),
      state.content.sections.map { it.kind },
    )
  }

  @Test
  fun filterChangeUpdatesFilteredItems() = runTest {
    val repo =
      FakeFoodItemRepository(
        listOf(item(1, "Milk", 2), item(2, "Soup", 5, ItemStatus.CONSUMED)),
      )
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.onFilterChange(ItemFilter.CONSUMED)

    val state = vm.uiState.value
    assertEquals(ItemFilter.CONSUMED, state.filter)
    assertEquals(listOf(2L), visibleIds(state))
  }

  @Test
  fun searchFiltersAndClosingClearsQuery() = runTest {
    val repo =
      FakeFoodItemRepository(
        listOf(item(1, "Oat milk", 5), item(2, "Bread", 3)),
      )
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.onSearchActiveChange(true)
    vm.onQueryChange("milk")

    val searching = vm.uiState.value
    assertTrue(searching.isSearchActive)
    assertEquals("milk", searching.query)
    assertEquals(listOf(1L), visibleIds(searching))

    vm.onSearchActiveChange(false)

    val closed = vm.uiState.value
    assertFalse(closed.isSearchActive)
    assertEquals("", closed.query)
    assertTrue(visibleIds(closed).containsAll(listOf(1L, 2L)))
  }

  @Test
  fun markConsumedThenUndo() = runTest {
    val original = item(1, "Milk", 2)
    val repo = FakeFoodItemRepository(listOf(original))
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.markConsumed(original)

    val stored = repo.snapshot.single()
    assertEquals(ItemStatus.CONSUMED, stored.status)
    assertEquals(now, stored.updatedAt)

    val message = vm.uiState.value.message
    assertTrue(message is ListMessage.StatusChanged)
    val changed = message as ListMessage.StatusChanged
    assertEquals(original, changed.previous)
    assertEquals(ItemStatus.CONSUMED, changed.newStatus)

    vm.undo(changed)

    assertEquals(original, repo.snapshot.single())
    assertNull(vm.uiState.value.message)
  }

  @Test
  fun markConsumedOnConsumedItemIsNoOp() = runTest {
    val consumed = item(1, "Milk", 2, ItemStatus.CONSUMED)
    val repo = FakeFoodItemRepository(listOf(consumed))
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.markConsumed(consumed)

    assertNull(vm.uiState.value.message)
    assertEquals(consumed, repo.snapshot.single())
  }

  @Test
  fun restoreToActiveReactivatesConsumedItem() = runTest {
    val consumed = item(1, "Milk", 2, ItemStatus.CONSUMED)
    val repo = FakeFoodItemRepository(listOf(consumed))
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.restoreToActive(consumed)

    assertEquals(ItemStatus.ACTIVE, repo.snapshot.single().status)
    val message = vm.uiState.value.message
    assertTrue(message is ListMessage.StatusChanged)
    assertEquals(ItemStatus.ACTIVE, (message as ListMessage.StatusChanged).newStatus)
  }

  @Test
  fun deleteThenUndo() = runTest {
    val original = item(4, "Ham", 1)
    val repo = FakeFoodItemRepository(listOf(original))
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.delete(original)

    assertTrue(repo.snapshot.isEmpty())
    val message = vm.uiState.value.message
    assertTrue(message is ListMessage.Deleted)
    val deleted = message as ListMessage.Deleted
    assertEquals(original, deleted.item)

    vm.undo(deleted)

    assertEquals(listOf(original), repo.snapshot)
  }

  @Test
  fun writeFailurePostsActionFailed() = runTest {
    val milk = item(1, "Milk", 2)
    val repo = FakeFoodItemRepository(listOf(milk))
    repo.failWrites = true
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.delete(milk)

    assertTrue(vm.uiState.value.message is ListMessage.ActionFailed)
    assertEquals(listOf(milk), repo.snapshot)
  }

  @Test
  fun loadFailureAndRetry() = runTest {
    val repo = FakeFoodItemRepository(listOf(item(1, "Milk", 2)))
    repo.failObserve = true
    val vm = newViewModel(repo)
    startCollecting(vm)

    val failed = vm.uiState.value
    assertTrue(failed.loadFailed)
    assertFalse(failed.isFirstRun)

    repo.failObserve = false
    vm.retryLoad()

    assertFalse(vm.uiState.value.loadFailed)
  }

  @Test
  fun onMessageShownOnlyClearsMatchingMessage() = runTest {
    val a = item(1, "Milk", 2)
    val b = item(2, "Eggs", 3)
    val repo = FakeFoodItemRepository(listOf(a, b))
    val vm = newViewModel(repo)
    startCollecting(vm)

    vm.delete(a)
    val first = checkNotNull(vm.uiState.value.message)
    vm.delete(b)
    val second = checkNotNull(vm.uiState.value.message)
    assertFalse(first == second)

    vm.onMessageShown(first)
    assertEquals(second, vm.uiState.value.message)

    vm.onMessageShown(second)
    assertNull(vm.uiState.value.message)
  }

  private fun newViewModel(repo: FakeFoodItemRepository): ItemListViewModel =
    ItemListViewModel(repo, { clock }, today = flowOf(today))

  /** Starts a collector so that `stateIn(WhileSubscribed)` produces values. */
  private fun TestScope.startCollecting(vm: ItemListViewModel) {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      vm.uiState.collect {}
    }
  }

  private fun visibleIds(state: ItemListUiState): List<Long> =
    state.content.sections.flatMap { section -> section.items.map { it.id } }

  private fun item(
    id: Long,
    name: String,
    offsetDays: Long,
    status: ItemStatus = ItemStatus.ACTIVE,
  ): FoodItem =
    FoodItem(
      id = id,
      name = name,
      date = today.plusDays(offsetDays),
      dateType = DateType.EXPIRY,
      status = status,
      createdAt = Instant.parse("2026-10-01T00:00:00Z"),
    )
}
