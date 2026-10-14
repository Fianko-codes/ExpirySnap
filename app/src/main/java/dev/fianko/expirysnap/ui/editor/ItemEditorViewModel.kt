package dev.fianko.expirysnap.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.ItemValidation
import dev.fianko.expirysnap.domain.normalizeItemName
import dev.fianko.expirysnap.domain.scan.DateCandidate
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.validateItem
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class EditorError {
  /** The item was deleted elsewhere before it could be loaded or saved. */
  NOT_FOUND,
  LOAD_FAILED,
  SAVE_FAILED,
  DELETE_FAILED,
}

data class ItemEditorUiState(
  val isEditing: Boolean,
  val today: LocalDate,
  val isLoading: Boolean = false,
  val name: String = "",
  val date: LocalDate? = null,
  val dateType: DateType = DateType.EXPIRY,
  /** The stored status of the item being edited; null when adding. */
  val status: ItemStatus? = null,
  /** Validation errors are shown only after the first save attempt. */
  val showValidationErrors: Boolean = false,
  val isSaving: Boolean = false,
  val error: EditorError? = null,
  /** True once the item was saved or deleted; the screen should close. */
  val isFinished: Boolean = false,
  val hasUnsavedChanges: Boolean = false,
  /** Present when the item is being added from a camera scan; the user must confirm before saving. */
  val scanReview: ScanReview? = null,
) {
  val validation: ItemValidation
    get() = validateItem(name, date, today)

  /** A non-blocking hint: the chosen date has already passed. */
  val isDateInPast: Boolean
    get() = date != null && date.isBefore(today)

  /** Fatal errors replace the form (the item can't be edited); other errors are transient messages. */
  val isFatalError: Boolean
    get() = error == EditorError.LOAD_FAILED || error == EditorError.NOT_FOUND
}

/**
 * The dates found by a scan and which one the user is looking at. Selecting a candidate fills the
 * date and date type; ambiguous or month-only candidates leave the date empty until the user
 * chooses, so they can't be saved by accident.
 */
data class ScanReview(val result: DateScanResult, val selectedIndex: Int = 0) {
  val selected: DateCandidate?
    get() = result.candidates.getOrNull(selectedIndex)
}

/** The user-editable fields, used to detect unsaved changes. */
internal data class Draft(val name: String, val date: LocalDate?, val dateType: DateType)

class ItemEditorViewModel(
  private val itemId: Long?,
  private val repository: FoodItemRepository,
  private val clock: () -> Clock,
  /** A scan to confirm; only used when adding. */
  scan: DateScanResult? = null,
  /** Prefills the name when adding, e.g. a name typed before rescanning. */
  initialName: String = "",
) : ViewModel() {
  private var loadedItem: FoodItem? = null
  private var initialDraft = Draft(name = "", date = null, dateType = DateType.EXPIRY)

  private val _uiState =
    MutableStateFlow(
      ItemEditorUiState(isEditing = itemId != null, today = LocalDate.now(clock()), isLoading = itemId != null)
    )
  val uiState: StateFlow<ItemEditorUiState> = _uiState.asStateFlow()

  init {
    if (itemId != null) {
      load(itemId)
    } else if (scan != null || initialName.isNotEmpty()) {
      _uiState.update { state ->
        val named = state.copy(name = initialName)
        val next = if (scan != null) named.copy(scanReview = ScanReview(scan)).withCandidate(0) else named
        next.copy(hasUnsavedChanges = next.toDraft() != initialDraft)
      }
    }
  }

  fun onNameChange(name: String) = edit { it.copy(name = name) }

  fun onDateTypeChange(dateType: DateType) = edit { it.copy(dateType = dateType) }

  fun onDateSelected(date: LocalDate) = edit { it.copy(date = date) }

  /** Shows another date found by the scan, replacing the date and date type with its values. */
  fun onScanCandidateSelected(index: Int) = edit { it.withCandidate(index) }

  /** Clears a transient (non-fatal) error after it has been shown. */
  fun onErrorShown() {
    _uiState.update { if (it.isFatalError) it else it.copy(error = null) }
  }

  fun save() {
    val state = _uiState.value
    if (state.isSaving || state.isLoading || state.isFinished) return
    if (!state.validation.isValid) {
      _uiState.update { it.copy(showValidationErrors = true) }
      return
    }
    val date = checkNotNull(state.date)
    val name = normalizeItemName(state.name)
    _uiState.update { it.copy(isSaving = true, error = null) }
    viewModelScope.launch {
      try {
        val now = Instant.now(clock())
        val existing = loadedItem
        val saved =
          if (existing == null) {
            repository.addItem(FoodItem(name = name, date = date, dateType = state.dateType, createdAt = now))
            true
          } else {
            repository.updateItem(existing.copy(name = name, date = date, dateType = state.dateType, updatedAt = now))
          }
        _uiState.update {
          if (saved) it.copy(isSaving = false, isFinished = true, hasUnsavedChanges = false)
          else it.copy(isSaving = false, error = EditorError.NOT_FOUND)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _uiState.update { it.copy(isSaving = false, error = EditorError.SAVE_FAILED) }
      }
    }
  }

  /** Deletes the item being edited. The screen must confirm with the user before calling this. */
  fun delete() {
    val existing = loadedItem ?: return
    val state = _uiState.value
    if (state.isSaving || state.isFinished) return
    _uiState.update { it.copy(isSaving = true, error = null) }
    viewModelScope.launch {
      try {
        repository.deleteItem(existing.id)
        _uiState.update { it.copy(isSaving = false, isFinished = true, hasUnsavedChanges = false) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _uiState.update { it.copy(isSaving = false, error = EditorError.DELETE_FAILED) }
      }
    }
  }

  private fun load(id: Long) {
    viewModelScope.launch {
      try {
        val item = repository.getItem(id)
        if (item == null) {
          _uiState.update { it.copy(isLoading = false, error = EditorError.NOT_FOUND) }
          return@launch
        }
        loadedItem = item
        initialDraft = Draft(item.name, item.date, item.dateType)
        _uiState.update {
          it.copy(isLoading = false, name = item.name, date = item.date, dateType = item.dateType, status = item.status)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _uiState.update { it.copy(isLoading = false, error = EditorError.LOAD_FAILED) }
      }
    }
  }

  private fun edit(change: (ItemEditorUiState) -> ItemEditorUiState) {
    _uiState.update { current ->
      if (current.isLoading || current.isFinished) return@update current
      val next = change(current)
      next.copy(hasUnsavedChanges = next.toDraft() != initialDraft)
    }
  }
}

private fun ItemEditorUiState.toDraft() = Draft(normalizeItemName(name), date, dateType)

/**
 * Applies a scan candidate. Production dates are never candidates, so this can't select a
 * manufacture date. An unlabelled candidate keeps the current date type for the user to check.
 */
private fun ItemEditorUiState.withCandidate(index: Int): ItemEditorUiState {
  val review = scanReview ?: return this
  val candidate = review.result.candidates.getOrNull(index) ?: return this
  return copy(
    scanReview = review.copy(selectedIndex = index),
    date = candidate.exactDate,
    dateType = candidate.label?.toDateType() ?: dateType,
  )
}
