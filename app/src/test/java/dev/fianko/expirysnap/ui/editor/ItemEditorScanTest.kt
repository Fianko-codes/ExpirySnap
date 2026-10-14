package dev.fianko.expirysnap.ui.editor

import dev.fianko.expirysnap.domain.DateError
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.scan.RecognizedText
import dev.fianko.expirysnap.domain.scan.parseScannedDates
import dev.fianko.expirysnap.testing.FakeFoodItemRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

/** The editor as the confirmation step after a camera scan. */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemEditorScanTest {
  private val clock = Clock.fixed(Instant.parse("2026-10-14T10:00:00Z"), ZoneOffset.UTC)
  private val today = LocalDate.of(2026, 10, 14)

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun scan(text: String): DateScanResult = parseScannedDates(RecognizedText.of(text), today)

  private fun editor(scan: DateScanResult?, repo: FakeFoodItemRepository = FakeFoodItemRepository(), name: String = "") =
    ItemEditorViewModel(null, repo, { clock }, scan, name)

  @Test
  fun clearDate_isPrefilledWithItsType_butNotSaved() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(scan("USE BY 18 OCT 2026"), repo)
    val state = vm.uiState.value

    assertEquals(LocalDate.of(2026, 10, 18), state.date)
    assertEquals(DateType.USE_BY, state.dateType)
    assertEquals(0, state.scanReview?.selectedIndex)
    assertTrue(state.hasUnsavedChanges)
    assertTrue("Nothing is saved until the user presses Save", repo.observeItems().first().isEmpty())
  }

  @Test
  fun confirmingSavesThroughTheExistingRepository() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(scan("BEST BEFORE 2027-03-15"), repo)

    vm.onNameChange("Granola")
    vm.save()

    val saved = repo.observeItems().first().single()
    assertEquals("Granola", saved.name)
    assertEquals(LocalDate.of(2027, 3, 15), saved.date)
    assertEquals(DateType.BEST_BEFORE, saved.dateType)
    assertTrue(vm.uiState.value.isFinished)
  }

  @Test
  fun nameMustBeEnteredByTheUser() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(scan("EXP 25/12/2026"), repo)

    vm.save()

    assertTrue(vm.uiState.value.showValidationErrors)
    assertTrue(repo.observeItems().first().isEmpty())
  }

  @Test
  fun ambiguousDate_isNotPrefilled_andCantBeSavedUntilChosen() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(scan("EXP 03/04/2027"), repo)
    vm.onNameChange("Juice")

    assertNull(vm.uiState.value.date)
    vm.save()
    assertEquals(DateError.MISSING, vm.uiState.value.validation.dateError)
    assertTrue(repo.observeItems().first().isEmpty())

    vm.onDateSelected(LocalDate.of(2027, 4, 3))
    vm.save()
    assertEquals(LocalDate.of(2027, 4, 3), repo.observeItems().first().single().date)
  }

  @Test
  fun monthOnlyDate_isNotPrefilled() {
    val vm = editor(scan("BB SEP 2027"))
    assertNull(vm.uiState.value.date)
    assertEquals(DateType.BEST_BEFORE, vm.uiState.value.dateType)
  }

  @Test
  fun manufactureDate_isNeverPrefilled() {
    val vm = editor(scan("MFG: 14/08/2026\nEXP: 14/02/2027"))
    assertEquals(LocalDate.of(2027, 2, 14), vm.uiState.value.date)
    assertEquals(DateType.EXPIRY, vm.uiState.value.dateType)
    assertTrue(vm.uiState.value.scanReview!!.result.candidates.none { it.exactDate == LocalDate.of(2026, 8, 14) })
  }

  @Test
  fun selectingAnotherCandidate_replacesDateAndType() {
    val vm = editor(scan("USE BY 20 OCT 2026\nBEST BEFORE 25 OCT 2026"))
    assertEquals(DateType.USE_BY, vm.uiState.value.dateType)

    vm.onScanCandidateSelected(1)

    assertEquals(1, vm.uiState.value.scanReview?.selectedIndex)
    assertEquals(LocalDate.of(2026, 10, 25), vm.uiState.value.date)
    assertEquals(DateType.BEST_BEFORE, vm.uiState.value.dateType)
  }

  @Test
  fun selectingAnUnclearCandidate_clearsTheDate() {
    val vm = editor(scan("BEST BEFORE 15 MAR 2027\nEXP 03/04/2027"))
    assertEquals(LocalDate.of(2027, 3, 15), vm.uiState.value.date)

    vm.onScanCandidateSelected(1)

    assertNull(vm.uiState.value.date)
    assertEquals(DateType.EXPIRY, vm.uiState.value.dateType)
  }

  @Test
  fun invalidCandidateIndex_isIgnored() {
    val vm = editor(scan("EXP 25/12/2026"))
    vm.onScanCandidateSelected(5)
    assertEquals(0, vm.uiState.value.scanReview?.selectedIndex)
    assertEquals(LocalDate.of(2026, 12, 25), vm.uiState.value.date)
  }

  @Test
  fun unlabelledDate_keepsDefaultType() {
    val vm = editor(scan("25/12/2026"))
    assertEquals(LocalDate.of(2026, 12, 25), vm.uiState.value.date)
    assertEquals(DateType.EXPIRY, vm.uiState.value.dateType)
  }

  @Test
  fun manualCorrection_overridesTheScannedDate() = runTest {
    val repo = FakeFoodItemRepository()
    val vm = editor(scan("EXP 25/12/2026"), repo)
    vm.onNameChange("Cheese")
    vm.onDateSelected(LocalDate.of(2026, 12, 20))
    vm.save()
    assertEquals(LocalDate.of(2026, 12, 20), repo.observeItems().first().single().date)
  }

  @Test
  fun initialName_isKeptAcrossARescan() {
    val vm = editor(scan("EXP 25/12/2026"), name = "Yogurt")
    assertEquals("Yogurt", vm.uiState.value.name)
  }

  @Test
  fun manualEntryWithoutScan_isUnchanged() {
    val state = editor(null).uiState.value
    assertNull(state.scanReview)
    assertNull(state.date)
    assertFalse(state.hasUnsavedChanges)
  }
}
