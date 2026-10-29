package dev.fianko.expirysnap.ui.editor

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.DateError
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.MAX_NAME_LENGTH
import dev.fianko.expirysnap.domain.MAX_YEARS_FROM_TODAY
import dev.fianko.expirysnap.domain.NameError
import dev.fianko.expirysnap.domain.datePickerMillisToLocalDate
import dev.fianko.expirysnap.domain.scan.DateCandidate
import dev.fianko.expirysnap.domain.scan.DateLabel
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.scan.OrderSource
import dev.fianko.expirysnap.domain.scan.ScannedDate
import dev.fianko.expirysnap.domain.toDatePickerMillis
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import dev.fianko.expirysnap.ui.common.formatDate
import dev.fianko.expirysnap.ui.common.isTextCrowded
import dev.fianko.expirysnap.ui.common.label
import java.time.LocalDate

@Composable
fun ItemEditorRoute(viewModel: ItemEditorViewModel, onClose: () -> Unit, onRescan: (itemName: String) -> Unit = {}) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.isFinished) { if (state.isFinished) onClose() }

  val transientError = state.error?.takeUnless { state.isFatalError }
  val transientErrorText =
    when (transientError) {
      EditorError.SAVE_FAILED -> stringResource(R.string.editor_error_save)
      EditorError.DELETE_FAILED -> stringResource(R.string.editor_error_delete)
      else -> null
    }
  LaunchedEffect(transientError) {
    if (transientErrorText == null) return@LaunchedEffect
    snackbarHostState.showSnackbar(transientErrorText)
    viewModel.onErrorShown()
  }

  ItemEditorScreen(
    state = state,
    snackbarHostState = snackbarHostState,
    onNameChange = viewModel::onNameChange,
    onDateTypeChange = viewModel::onDateTypeChange,
    onDateSelected = viewModel::onDateSelected,
    onSave = viewModel::save,
    onDelete = viewModel::delete,
    onClose = onClose,
    onScanCandidateSelected = viewModel::onScanCandidateSelected,
    // Rescanning is an explicit choice, so it skips the unsaved-changes prompt; the typed name is
    // carried over to the next scan.
    onRescan = { onRescan(state.name) },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItemEditorScreen(
  state: ItemEditorUiState,
  snackbarHostState: SnackbarHostState,
  onNameChange: (String) -> Unit,
  onDateTypeChange: (DateType) -> Unit,
  onDateSelected: (LocalDate) -> Unit,
  onSave: () -> Unit,
  onDelete: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
  onScanCandidateSelected: (Int) -> Unit = {},
  onRescan: () -> Unit = {},
) {
  var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
  var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
  var showDatePicker by rememberSaveable { mutableStateOf(false) }

  val requestClose = { if (state.hasUnsavedChanges) showDiscardDialog = true else onClose() }
  BackHandler(enabled = state.hasUnsavedChanges && !state.isFinished) { showDiscardDialog = true }

  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = {
          Text(
            stringResource(
              when {
                state.isEditing -> R.string.editor_title_edit
                state.scanReview != null -> R.string.scan_review_editor_title
                else -> R.string.editor_title_add
              }
            )
          )
        },
        navigationIcon = {
          IconButton(onClick = requestClose) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.editor_close))
          }
        },
        actions = {
          if (state.isEditing && !state.isLoading && !state.isFatalError) {
            IconButton(onClick = { showDeleteDialog = true }, enabled = !state.isSaving) {
              Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete))
            }
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    when {
      state.isLoading ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      state.isFatalError ->
        FatalErrorState(
          error = checkNotNull(state.error),
          onClose = onClose,
          modifier = Modifier.padding(innerPadding),
        )
      else ->
        EditorForm(
          state = state,
          onNameChange = onNameChange,
          onDateTypeChange = onDateTypeChange,
          onDateFieldClick = { showDatePicker = true },
          onDateSelected = onDateSelected,
          onScanCandidateSelected = onScanCandidateSelected,
          onRescan = onRescan,
          onSave = onSave,
          modifier =
            Modifier.fillMaxSize()
              .padding(innerPadding)
              .consumeWindowInsets(innerPadding)
              .imePadding(),
        )
    }
  }

  if (showDatePicker) {
    ItemDatePickerDialog(
      date = state.date,
      today = state.today,
      onDateSelected = {
        showDatePicker = false
        onDateSelected(it)
      },
      onDismiss = { showDatePicker = false },
    )
  }

  if (showDiscardDialog) {
    AlertDialog(
      onDismissRequest = { showDiscardDialog = false },
      title = { Text(stringResource(R.string.editor_discard_title)) },
      text = { Text(stringResource(R.string.editor_discard_text)) },
      confirmButton = {
        TextButton(
          onClick = {
            showDiscardDialog = false
            onClose()
          }
        ) {
          Text(stringResource(R.string.editor_discard_confirm))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDiscardDialog = false }) { Text(stringResource(R.string.editor_discard_keep)) }
      },
    )
  }

  if (showDeleteDialog) {
    val name = state.name.trim()
    AlertDialog(
      onDismissRequest = { showDeleteDialog = false },
      title = {
        Text(
          if (name.isEmpty()) stringResource(R.string.editor_delete_title_unnamed)
          else stringResource(R.string.editor_delete_title, name)
        )
      },
      text = { Text(stringResource(R.string.editor_delete_text)) },
      confirmButton = {
        TextButton(
          onClick = {
            showDeleteDialog = false
            onDelete()
          },
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
          Text(stringResource(R.string.action_delete))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(R.string.action_cancel)) }
      },
    )
  }
}

@Composable
private fun EditorForm(
  state: ItemEditorUiState,
  onNameChange: (String) -> Unit,
  onDateTypeChange: (DateType) -> Unit,
  onDateFieldClick: () -> Unit,
  onSave: () -> Unit,
  modifier: Modifier = Modifier,
  onDateSelected: (LocalDate) -> Unit = {},
  onScanCandidateSelected: (Int) -> Unit = {},
  onRescan: () -> Unit = {},
) {
  val enabled = !state.isSaving
  val validation = state.validation
  val nameError = validation.nameError.takeIf { state.showValidationErrors }
  val dateError = validation.dateError.takeIf { state.showValidationErrors }

  Column(modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
    state.scanReview?.let { review ->
      ScanReviewCard(
        review = review,
        currentDate = state.date,
        today = state.today,
        enabled = enabled,
        onCandidateSelected = onScanCandidateSelected,
        onDateChosen = onDateSelected,
        onRescan = onRescan,
      )
      Spacer(Modifier.height(24.dp))
    }
    NameField(
      initialName = state.name,
      requestInitialFocus = !state.isEditing,
      error = nameError,
      enabled = enabled,
      onNameChange = onNameChange,
    )
    Spacer(Modifier.height(24.dp))
    DateTypeSelector(selected = state.dateType, enabled = enabled, onSelect = onDateTypeChange)
    Spacer(Modifier.height(24.dp))
    DateField(
      date = state.date,
      error = dateError,
      isInPast = state.isDateInPast,
      enabled = enabled,
      onClick = onDateFieldClick,
    )
    Spacer(Modifier.height(32.dp))
    Button(onClick = onSave, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
      if (state.isSaving) {
        CircularProgressIndicator(
          modifier = Modifier.size(18.dp),
          color = LocalContentColor.current,
          strokeWidth = 2.dp,
        )
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
      }
      Text(stringResource(if (state.isEditing) R.string.editor_save_edit else R.string.editor_save_add))
    }
  }
}

@Composable
private fun NameField(
  initialName: String,
  requestInitialFocus: Boolean,
  error: NameError?,
  enabled: Boolean,
  onNameChange: (String) -> Unit,
) {
  // The ViewModel's StateFlow reaches the UI asynchronously, so the field keeps its own text (and
  // cursor) and forwards every change. It is seeded once from the loaded state.
  var value by remember { mutableStateOf(TextFieldValue(initialName, TextRange(initialName.length))) }
  val focusRequester = remember { FocusRequester() }
  val focusManager = LocalFocusManager.current
  var initialFocusRequested by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    if (requestInitialFocus && !initialFocusRequested) {
      initialFocusRequested = true
      focusRequester.requestFocus()
    }
  }

  val errorText =
    when (error) {
      NameError.BLANK -> stringResource(R.string.editor_name_error_blank)
      NameError.TOO_LONG ->
        pluralStringResource(R.plurals.editor_name_error_too_long, MAX_NAME_LENGTH, MAX_NAME_LENGTH)
      null -> null
    }
  OutlinedTextField(
    value = value,
    onValueChange = {
      value = it
      onNameChange(it.text)
    },
    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
    enabled = enabled,
    label = { Text(stringResource(R.string.editor_name_label)) },
    placeholder = { Text(stringResource(R.string.editor_name_placeholder)) },
    isError = errorText != null,
    supportingText = errorText?.let { { Text(it) } },
    singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
  )
}

@Composable
private fun DateTypeSelector(selected: DateType, enabled: Boolean, onSelect: (DateType) -> Unit) {
  Column {
    Text(
      text = stringResource(R.string.editor_date_type_label),
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(Modifier.height(8.dp))
    val types = DateType.entries
    if (isTextCrowded()) {
      // Three segments can't hold large text without wrapping unevenly; a radio list can.
      Column(Modifier.selectableGroup()) {
        types.forEach { type ->
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .selectable(selected = type == selected, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(type) }),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            RadioButton(selected = type == selected, onClick = null, enabled = enabled)
            Spacer(Modifier.width(12.dp))
            Text(type.label(), style = MaterialTheme.typography.bodyLarge)
          }
        }
      }
    } else {
      // Equal heights keep the row aligned when one label wraps to two lines.
      SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        types.forEachIndexed { index, type ->
          SegmentedButton(
            selected = type == selected,
            onClick = { onSelect(type) },
            shape = SegmentedButtonDefaults.itemShape(index = index, count = types.size),
            enabled = enabled,
            modifier = Modifier.fillMaxHeight(),
            // No check icon: three labels must fit in a phone-width row. Selection is shown by the
            // filled segment and a bold label (not colour alone), and announced as "selected".
            icon = {},
            label = {
              Text(
                type.label(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                fontWeight = if (type == selected) FontWeight.Bold else FontWeight.Normal,
              )
            },
          )
        }
      }
    }
    Spacer(Modifier.height(8.dp))
    Text(
      text =
        stringResource(
          when (selected) {
            DateType.EXPIRY -> R.string.editor_date_type_help_expiry
            DateType.USE_BY -> R.string.editor_date_type_help_use_by
            DateType.BEST_BEFORE -> R.string.editor_date_type_help_best_before
          }
        ),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun DateField(date: LocalDate?, error: DateError?, isInPast: Boolean, enabled: Boolean, onClick: () -> Unit) {
  val formatted = date?.let { formatDate(it) }
  val errorText =
    when (error) {
      DateError.MISSING -> stringResource(R.string.editor_date_error_missing)
      DateError.OUT_OF_RANGE -> {
        val years = MAX_YEARS_FROM_TODAY.toInt()
        pluralStringResource(R.plurals.editor_date_error_out_of_range, years, years)
      }
      null -> null
    }
  val hintText = if (errorText == null && isInPast) stringResource(R.string.editor_date_in_past) else null
  val note = errorText ?: hintText

  val label = stringResource(R.string.editor_date_label)
  val valueText = formatted ?: stringResource(R.string.editor_date_none)
  val spokenState = if (note != null) stringResource(R.string.editor_date_state_with_note, valueText, note) else valueText
  val chooseLabel = stringResource(R.string.editor_date_choose)

  Box {
    OutlinedTextField(
      value = formatted.orEmpty(),
      onValueChange = {},
      readOnly = true,
      enabled = enabled,
      // Interaction and semantics are handled by the overlay below.
      modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics {},
      label = { Text(label) },
      placeholder = { Text(stringResource(R.string.editor_date_placeholder)) },
      trailingIcon = { Icon(Icons.Outlined.DateRange, contentDescription = null) },
      isError = errorText != null,
      supportingText =
        when {
          errorText != null -> {
            { Text(errorText) }
          }
          hintText != null -> {
            { Text(hintText, color = ExpirySnapTheme.extendedColors.warning) }
          }
          else -> null
        },
      singleLine = true,
    )
    Box(
      Modifier.matchParentSize()
        .clickable(enabled = enabled, onClickLabel = chooseLabel, role = Role.Button, onClick = onClick)
        .semantics {
          contentDescription = label
          stateDescription = spokenState
        }
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemDatePickerDialog(
  date: LocalDate?,
  today: LocalDate,
  onDateSelected: (LocalDate) -> Unit,
  onDismiss: () -> Unit,
) {
  val earliest = today.minusYears(MAX_YEARS_FROM_TODAY)
  val latest = today.plusYears(MAX_YEARS_FROM_TODAY)
  val selectableDates =
    remember(today) {
      object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long): Boolean {
          val day = datePickerMillisToLocalDate(utcTimeMillis)
          return !day.isBefore(earliest) && !day.isAfter(latest)
        }

        override fun isSelectableYear(year: Int): Boolean = year in earliest.year..latest.year
      }
    }
  val pickerState =
    rememberDatePickerState(
      initialSelectedDateMillis = (date ?: today).toDatePickerMillis(),
      yearRange = earliest.year..latest.year,
      selectableDates = selectableDates,
    )
  val selectedMillis = pickerState.selectedDateMillis

  DatePickerDialog(
    onDismissRequest = onDismiss,
    confirmButton = {
      TextButton(
        onClick = { selectedMillis?.let { onDateSelected(datePickerMillisToLocalDate(it)) } },
        enabled = selectedMillis != null,
      ) {
        Text(stringResource(R.string.editor_date_picker_ok))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  ) {
    DatePicker(state = pickerState)
  }
}

@Composable
private fun FatalErrorState(error: EditorError, onClose: () -> Unit, modifier: Modifier = Modifier) {
  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      imageVector = Icons.Outlined.Info,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(32.dp),
    )
    Spacer(Modifier.height(16.dp))
    Text(
      text =
        stringResource(
          if (error == EditorError.NOT_FOUND) R.string.editor_error_not_found else R.string.editor_error_load_failed
        ),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
      modifier = Modifier.semantics { heading() },
    )
    if (error == EditorError.NOT_FOUND) {
      Spacer(Modifier.height(8.dp))
      Text(
        text = stringResource(R.string.editor_error_not_found_detail),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
    }
    Spacer(Modifier.height(24.dp))
    Button(onClick = onClose) { Text(stringResource(R.string.editor_go_back)) }
  }
}

// region Previews

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
private annotation class EditorPreviews

private val PreviewToday: LocalDate = LocalDate.of(2026, 10, 14)

@Composable
private fun PreviewEditor(state: ItemEditorUiState) {
  ExpirySnapTheme {
    ItemEditorScreen(
      state = state,
      snackbarHostState = remember { SnackbarHostState() },
      onNameChange = {},
      onDateTypeChange = {},
      onDateSelected = {},
      onSave = {},
      onDelete = {},
      onClose = {},
    )
  }
}

@EditorPreviews
@Composable
private fun AddItemPreview() = PreviewEditor(ItemEditorUiState(isEditing = false, today = PreviewToday))

@EditorPreviews
@Composable
private fun AddItemErrorsPreview() =
  PreviewEditor(ItemEditorUiState(isEditing = false, today = PreviewToday, showValidationErrors = true))

@EditorPreviews
@Composable
private fun EditItemPreview() =
  PreviewEditor(
    ItemEditorUiState(
      isEditing = true,
      today = PreviewToday,
      name = "Greek yogurt",
      date = PreviewToday.minusDays(2),
      dateType = DateType.BEST_BEFORE,
    )
  )

@EditorPreviews
@Composable
private fun EditItemSavingPreview() =
  PreviewEditor(
    ItemEditorUiState(
      isEditing = true,
      today = PreviewToday,
      name = "Whole milk",
      date = PreviewToday.plusDays(3),
      dateType = DateType.USE_BY,
      isSaving = true,
    )
  )

@EditorPreviews
@Composable
private fun ConfirmScannedItemPreview() =
  PreviewEditor(
    ItemEditorUiState(
      isEditing = false,
      today = PreviewToday,
      date = LocalDate.of(2026, 12, 25),
      dateType = DateType.BEST_BEFORE,
      scanReview =
        ScanReview(
          DateScanResult(
            candidates =
              listOf(
                DateCandidate(
                  value = ScannedDate.Exact(LocalDate.of(2026, 12, 25)),
                  label = DateLabel.BEST_BEFORE,
                  printedText = "25/12/2026",
                  labelText = "BEST BEFORE",
                  orderSource = OrderSource.VALUES,
                )
              ),
            recognizedText = "BEST BEFORE 25/12/2026",
          )
        ),
    )
  )

@EditorPreviews
@Composable
private fun EditItemNotFoundPreview() =
  PreviewEditor(ItemEditorUiState(isEditing = true, today = PreviewToday, error = EditorError.NOT_FOUND))

// endregion
