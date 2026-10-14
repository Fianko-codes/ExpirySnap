package dev.fianko.expirysnap.ui.editor

import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.testing.FakeFoodItemRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ItemEditorViewModelTest {

  private val now = Instant.parse("2026-10-14T10:00:00Z")
  private val clock = Clock.fixed(now, ZoneOffset.UTC)
  private val today = LocalDate.of(2026, 10, 14)
  private val created = Instant.parse("2026-10-01T08:00:00Z")

  private val existing =
    FoodItem(
      id = 5,
      name = "Milk",
      date = today.plusDays(3),
      dateType = DateType.USE_BY,
      status = ItemStatus.CONSUMED,
      createdAt = created,
    )

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun editor(itemId: Long?, repo: FakeFoodItemRepository) =
    ItemEditorViewModel(itemId, repo, { clock })

  @Test
  fun addModeInitialState() = runTest {
    val vm = editor(null, FakeFoodItemRepository())
    val state = vm.uiState.value

    assertFalse(state.isEditing)
    assertFalse(state.isLoading)
    assertEquals("", state.name)
    assertNull(state.date)
    assertEquals(DateType.EXPIRY, state.dateType)
    assertFalse(state.hasUnsavedChanges)
    assertFalse(state.showValidationErrors)
    assertEquals(today, state.today)
  }

  @Test
  fun saveInvalidShowsErrorsAndDoesNotSave() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(null, repo)

    vm.save()

    val state = vm.uiState.value
    assertTrue(state.showValidationErrors)
    assertFalse(state.isFinished)
    assertTrue(repo.snapshot.isEmpty())
  }

  @Test
  fun saveValidAddsTrimmedItem() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(null, repo)

    vm.onNameChange("  Greek   yogurt ")
    vm.onDateTypeChange(DateType.BEST_BEFORE)
    vm.onDateSelected(today.plusDays(7))
    vm.save()

    val state = vm.uiState.value
    assertTrue(state.isFinished)
    assertFalse(state.isSaving)

    val saved = repo.snapshot.single()
    assertEquals("Greek yogurt", saved.name)
    assertEquals(today.plusDays(7), saved.date)
    assertEquals(DateType.BEST_BEFORE, saved.dateType)
    assertEquals(ItemStatus.ACTIVE, saved.status)
    assertEquals(now, saved.createdAt)
    assertEquals(now, saved.updatedAt)
    assertTrue(saved.id != 0L)
  }

  @Test
  fun unsavedChangesTracking() = runTest {
    val vm = editor(null, FakeFoodItemRepository())

    vm.onNameChange("a")
    assertTrue(vm.uiState.value.hasUnsavedChanges)

    // Whitespace-only normalizes back to the initial empty name.
    vm.onNameChange("  ")
    assertFalse(vm.uiState.value.hasUnsavedChanges)

    vm.onDateSelected(today)
    assertTrue(vm.uiState.value.hasUnsavedChanges)
  }

  @Test
  fun editModeLoadsItem() = runTest {
    val vm = editor(5, FakeFoodItemRepository(listOf(existing)))
    val state = vm.uiState.value

    assertTrue(state.isEditing)
    assertFalse(state.isLoading)
    assertEquals("Milk", state.name)
    assertEquals(today.plusDays(3), state.date)
    assertEquals(DateType.USE_BY, state.dateType)
    assertEquals(ItemStatus.CONSUMED, state.status)
    assertFalse(state.hasUnsavedChanges)
  }

  @Test
  fun editSavePreservesCreatedAtAndStatus() = runTest {
    val repo = FakeFoodItemRepository(listOf(existing))
    val vm = editor(5, repo)

    vm.onNameChange("Oat milk")
    vm.save()

    assertEquals(existing.copy(name = "Oat milk", updatedAt = now), repo.snapshot.single())
    assertTrue(vm.uiState.value.isFinished)
  }

  @Test
  fun editMissingItemIsFatal() = runTest {
    val vm = editor(99, FakeFoodItemRepository())
    val state = vm.uiState.value

    assertEquals(EditorError.NOT_FOUND, state.error)
    assertTrue(state.isFatalError)
    assertFalse(state.isLoading)
  }

  @Test
  fun saveAfterItemDeletedElsewhere() = runTest {
    val repo = FakeFoodItemRepository(listOf(existing))
    val vm = editor(5, repo)

    repo.deleteItem(5)
    vm.onNameChange("X")
    vm.save()

    val state = vm.uiState.value
    assertEquals(EditorError.NOT_FOUND, state.error)
    assertFalse(state.isFinished)
    assertFalse(state.isSaving)
  }

  @Test
  fun deleteRemovesItem() = runTest {
    val repo = FakeFoodItemRepository(listOf(existing))
    val vm = editor(5, repo)

    vm.delete()

    assertTrue(repo.snapshot.isEmpty())
    assertTrue(vm.uiState.value.isFinished)
  }

  @Test
  fun saveFailureIsTransient() = runTest {
    val repo = FakeFoodItemRepository()
    repo.failWrites = true
    val vm = editor(null, repo)

    vm.onNameChange("Eggs")
    vm.onDateSelected(today.plusDays(14))
    vm.save()

    val state = vm.uiState.value
    assertEquals(EditorError.SAVE_FAILED, state.error)
    assertFalse(state.isSaving)
    assertFalse(state.isFatalError)
    assertFalse(state.isFinished)

    vm.onErrorShown()
    assertNull(vm.uiState.value.error)
  }

  @Test
  fun pastDateHint() = runTest {
    val vm = editor(null, FakeFoodItemRepository())

    vm.onDateSelected(today.minusDays(1))

    val state = vm.uiState.value
    assertTrue(state.isDateInPast)
    // Name is still blank, so the form is invalid, but the date itself is not the reason.
    assertFalse(state.validation.isValid)
    assertNotNull(state.validation.nameError)
    assertNull(state.validation.dateError)
  }

  @Test
  fun editsIgnoredAfterFinish() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(null, repo)

    vm.onNameChange("Greek yogurt")
    vm.onDateSelected(today.plusDays(7))
    vm.save()
    assertTrue(vm.uiState.value.isFinished)

    vm.onNameChange("changed")
    assertEquals("Greek yogurt", vm.uiState.value.name)

    vm.save()
    assertEquals(1, repo.snapshot.size)
    assertEquals("Greek yogurt", repo.snapshot.single().name)
  }
}
