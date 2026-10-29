package dev.fianko.expirysnap.ui.list

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FilterCounts
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemFilter
import dev.fianko.expirysnap.domain.ItemListContent
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.SectionKind
import dev.fianko.expirysnap.domain.buildItemList
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import dev.fianko.expirysnap.ui.settings.ReminderStatus
import java.time.Instant
import java.time.LocalDate

/**
 * Space below the last row so it can scroll clear of the FAB stack (56dp extended FAB + 16dp gap +
 * 40dp small FAB + 16dp margin + 16dp gap).
 */
private val FabClearance = 144.dp

@Composable
fun ItemListRoute(
  viewModel: ItemListViewModel,
  onAddItem: () -> Unit,
  onScanItem: () -> Unit,
  onEditItem: (Long) -> Unit,
  reminderStatus: ReminderStatus = ReminderStatus.OFF,
  onOpenSettings: () -> Unit = {},
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  val message = state.message
  val messageText = message?.let { messageText(it) }
  val undoLabel = stringResource(R.string.action_undo)
  LaunchedEffect(message) {
    if (message == null || messageText == null) return@LaunchedEffect
    val result =
      snackbarHostState.showSnackbar(
        message = messageText,
        actionLabel = if (message is ListMessage.ActionFailed) null else undoLabel,
        // Undo guards destructive actions, so give it the longer window.
        duration = if (message is ListMessage.ActionFailed) SnackbarDuration.Short else SnackbarDuration.Long,
      )
    if (result == SnackbarResult.ActionPerformed) viewModel.undo(message)
    viewModel.onMessageShown(message)
  }

  ItemListScreen(
    state = state,
    snackbarHostState = snackbarHostState,
    onAddItem = onAddItem,
    onScanItem = onScanItem,
    onEditItem = onEditItem,
    onFilterChange = viewModel::onFilterChange,
    onQueryChange = viewModel::onQueryChange,
    onSearchActiveChange = viewModel::onSearchActiveChange,
    onRetry = viewModel::retryLoad,
    rowActions =
      remember(viewModel) {
        ItemRowActions(
          onMarkConsumed = viewModel::markConsumed,
          onMarkDiscarded = viewModel::markDiscarded,
          onRestoreToActive = viewModel::restoreToActive,
          onDelete = viewModel::delete,
        )
      },
    reminderStatus = reminderStatus,
    onOpenSettings = onOpenSettings,
  )
}

@Composable
private fun messageText(message: ListMessage): String =
  when (message) {
    is ListMessage.Deleted -> stringResource(R.string.list_message_deleted, message.item.name)
    is ListMessage.StatusChanged ->
      stringResource(
        when (message.newStatus) {
          ItemStatus.CONSUMED -> R.string.list_message_consumed
          ItemStatus.DISCARDED -> R.string.list_message_discarded
          ItemStatus.ACTIVE -> R.string.list_message_restored
        },
        message.previous.name,
      )
    is ListMessage.ActionFailed -> stringResource(R.string.list_message_action_failed)
  }

@Composable
internal fun ItemListScreen(
  state: ItemListUiState,
  snackbarHostState: SnackbarHostState,
  onAddItem: () -> Unit,
  onScanItem: () -> Unit,
  onEditItem: (Long) -> Unit,
  onFilterChange: (ItemFilter) -> Unit,
  onQueryChange: (String) -> Unit,
  onSearchActiveChange: (Boolean) -> Unit,
  onRetry: () -> Unit,
  rowActions: ItemRowActions,
  modifier: Modifier = Modifier,
  reminderStatus: ReminderStatus = ReminderStatus.OFF,
  onOpenSettings: () -> Unit = {},
) {
  BackHandler(enabled = state.isSearchActive) { onSearchActiveChange(false) }

  val showControls = !state.isLoading && !state.isFirstRun
  val listState = rememberLazyListState()

  Scaffold(
    modifier = modifier,
    topBar = {
      if (state.isSearchActive) {
        SearchTopBar(query = state.query, onQueryChange = onQueryChange, onClose = { onSearchActiveChange(false) })
      } else {
        ListTopBar(
          showSearch = showControls,
          onSearchClick = { onSearchActiveChange(true) },
          reminderStatus = reminderStatus,
          onOpenSettings = onOpenSettings,
        )
      }
    },
    floatingActionButton = {
      if (showControls) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(16.dp)) {
          SmallFloatingActionButton(
            onClick = onAddItem,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          ) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.list_add_item_manually_description))
          }
          // The content-slot overload: the animated text/icon overload left the label out of the
          // accessibility tree on device, making the primary action unlabeled for TalkBack.
          ExtendedFloatingActionButton(onClick = onScanItem) {
            Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.list_scan_item))
          }
        }
      }
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    when {
      state.isLoading ->
        Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      state.isFirstRun -> FirstRunState(onScanItem = onScanItem, onAddItem = onAddItem, modifier = Modifier.padding(innerPadding))
      else -> {
        val layoutDirection = LocalLayoutDirection.current
        val bottomInset = innerPadding.calculateBottomPadding()
        Column(
          Modifier.fillMaxSize()
            .padding(
              top = innerPadding.calculateTopPadding(),
              start = innerPadding.calculateStartPadding(layoutDirection),
              end = innerPadding.calculateEndPadding(layoutDirection),
            )
        ) {
          FilterChipRow(
            selected = state.filter,
            // Counts are meaningless when the items couldn't be read.
            counts = state.content.counts.takeUnless { state.loadFailed },
            onSelect = onFilterChange,
          )
          Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
              state.loadFailed -> LoadErrorState(onRetry = onRetry, modifier = Modifier.padding(bottom = bottomInset))
              state.content.isEmpty ->
                EmptyResults(
                  text = emptyResultsText(state.filter, state.query),
                  modifier = Modifier.padding(bottom = bottomInset),
                )
              else ->
                ItemList(
                  content = state.content,
                  today = state.today,
                  hint = if (state.filter == ItemFilter.EXPIRED) stringResource(R.string.list_date_passed_hint) else null,
                  listState = listState,
                  contentPadding = PaddingValues(bottom = bottomInset + FabClearance),
                  onEditItem = onEditItem,
                  rowActions = rowActions,
                )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListTopBar(
  showSearch: Boolean,
  onSearchClick: () -> Unit,
  reminderStatus: ReminderStatus,
  onOpenSettings: () -> Unit,
) {
  TopAppBar(
    title = { Text(stringResource(R.string.app_name)) },
    actions = {
      if (showSearch) {
        IconButton(onClick = onSearchClick) {
          Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.list_search))
        }
      }
      IconButton(onClick = onOpenSettings) {
        when (reminderStatus) {
          ReminderStatus.ON ->
            Icon(Icons.Filled.Notifications, contentDescription = stringResource(R.string.home_settings_reminders_on))
          ReminderStatus.OFF ->
            Icon(
              painterResource(R.drawable.ic_notifications_off),
              contentDescription = stringResource(R.string.home_settings_reminders_off),
            )
          ReminderStatus.BLOCKED ->
            Icon(
              painterResource(R.drawable.ic_notifications_off),
              contentDescription = stringResource(R.string.home_settings_reminders_blocked),
              tint = ExpirySnapTheme.extendedColors.warning,
            )
        }
      }
    },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
  val focusRequester = remember { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current
  // Local text state keeps typing responsive; the ViewModel's StateFlow round-trip is asynchronous.
  var value by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
  LaunchedEffect(Unit) { focusRequester.requestFocus() }

  TopAppBar(
    navigationIcon = {
      IconButton(onClick = onClose) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
      }
    },
    title = {
      TextField(
        value = value,
        onValueChange = {
          value = it
          onQueryChange(it.text)
        },
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(stringResource(R.string.list_search_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
        colors =
          TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
          ),
      )
    },
    actions = {
      if (value.text.isNotEmpty()) {
        IconButton(
          onClick = {
            value = TextFieldValue()
            onQueryChange("")
            focusRequester.requestFocus()
          }
        ) {
          Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.list_search_clear))
        }
      }
    },
  )
}

@Composable
private fun FilterChipRow(
  selected: ItemFilter,
  counts: FilterCounts?,
  onSelect: (ItemFilter) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    ItemFilter.entries.forEach { filter ->
      val isSelected = filter == selected
      val name = filter.label()
      val count = counts?.get(filter)
      val label = if (count != null) stringResource(R.string.list_filter_chip_label, name, count) else name
      val description = count?.let { pluralStringResource(R.plurals.list_filter_chip_description, it, name, it) }
      FilterChip(
        selected = isSelected,
        onClick = { onSelect(filter) },
        label = { Text(label) },
        leadingIcon =
          if (isSelected) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
          } else {
            null
          },
        modifier = if (description != null) Modifier.semantics { contentDescription = description } else Modifier,
      )
    }
  }
}

@Composable
private fun ItemFilter.label(): String =
  stringResource(
    when (this) {
      ItemFilter.ACTIVE -> R.string.list_filter_active
      ItemFilter.EXPIRED -> R.string.list_filter_expired
      ItemFilter.CONSUMED -> R.string.list_filter_consumed
      ItemFilter.DISCARDED -> R.string.list_filter_discarded
    }
  )

@Composable
private fun ItemList(
  content: ItemListContent,
  today: LocalDate,
  /** Shown above the items, e.g. to explain what a filter contains. */
  hint: String?,
  listState: LazyListState,
  contentPadding: PaddingValues,
  onEditItem: (Long) -> Unit,
  rowActions: ItemRowActions,
) {
  Box(Modifier.fillMaxSize()) {
    LazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
      if (hint != null) {
        item(key = "hint", contentType = "hint") {
          Text(
            text = hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
          )
        }
      }
      content.sections.forEach { section ->
        if (section.kind != SectionKind.ALL) {
          item(key = "header-${section.kind}", contentType = "header") {
            SectionHeader(kind = section.kind, count = section.items.size, modifier = Modifier.animateItem())
          }
        }
        items(section.items, key = { it.id }, contentType = { "item" }) { item ->
          ItemRow(
            item = item,
            today = today,
            onClick = { onEditItem(item.id) },
            actions = rowActions,
            modifier = Modifier.animateItem(),
          )
        }
      }
    }
    // A hairline under the chips once content has scrolled beneath them.
    if (listState.canScrollBackward) {
      HorizontalDivider(Modifier.align(Alignment.TopCenter))
    }
  }
}

/** Vertically centered, scrollable column for empty and error states. */
@Composable
private fun CenteredContent(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  BoxWithConstraints(modifier.fillMaxSize()) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .heightIn(min = maxHeight)
          .padding(horizontal = 32.dp, vertical = 24.dp),
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      content()
    }
  }
}

@Composable
private fun FirstRunState(onScanItem: () -> Unit, onAddItem: () -> Unit, modifier: Modifier = Modifier) {
  CenteredContent(modifier) {
    Box(
      modifier = Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Outlined.DateRange,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.size(32.dp),
      )
    }
    Spacer(Modifier.height(24.dp))
    Text(
      text = stringResource(R.string.list_first_run_title),
      style = MaterialTheme.typography.titleLarge,
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
      modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
      text = stringResource(R.string.list_first_run_body),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(24.dp))
    Button(onClick = onScanItem, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
      Icon(
        painter = painterResource(R.drawable.ic_photo_camera),
        contentDescription = null,
        modifier = Modifier.size(ButtonDefaults.IconSize),
      )
      Spacer(Modifier.size(ButtonDefaults.IconSpacing))
      Text(stringResource(R.string.list_scan_item))
    }
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = onAddItem, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
      Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
      Spacer(Modifier.size(ButtonDefaults.IconSpacing))
      Text(stringResource(R.string.list_add_manually))
    }
  }
}

@Composable
private fun LoadErrorState(onRetry: () -> Unit, modifier: Modifier = Modifier) {
  CenteredContent(modifier) {
    Icon(
      imageVector = Icons.Outlined.Warning,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.error,
      modifier = Modifier.size(32.dp),
    )
    Spacer(Modifier.height(16.dp))
    Text(
      text = stringResource(R.string.list_load_error_title),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
      modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
      text = stringResource(R.string.list_load_error_body),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(24.dp))
    OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
  }
}

@Composable
private fun EmptyResults(text: String, modifier: Modifier = Modifier) {
  CenteredContent(modifier) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
  }
}

@Composable
private fun emptyResultsText(filter: ItemFilter, query: String): String =
  if (query.isNotBlank()) {
    stringResource(R.string.list_empty_query, query.trim())
  } else {
    stringResource(
      when (filter) {
        ItemFilter.ACTIVE -> R.string.list_empty_active
        ItemFilter.EXPIRED -> R.string.list_empty_expired
        ItemFilter.CONSUMED -> R.string.list_empty_consumed
        ItemFilter.DISCARDED -> R.string.list_empty_discarded
      }
    )
  }

// region Previews

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
private annotation class ListPreviews

private val PreviewToday: LocalDate = LocalDate.of(2026, 10, 14)

private val PreviewItems: List<FoodItem> =
  listOf(
    previewItem(1, "Greek yogurt", -2, DateType.USE_BY),
    previewItem(2, "Sourdough bread", -1, DateType.BEST_BEFORE),
    previewItem(3, "Baby spinach", 0, DateType.USE_BY),
    previewItem(4, "Whole milk", 2, DateType.EXPIRY),
    previewItem(5, "Chicken thighs", 9, DateType.USE_BY),
    previewItem(6, "Mature cheddar cheese, extra sharp", 21, DateType.BEST_BEFORE),
    previewItem(7, "Hummus", -5, DateType.USE_BY, ItemStatus.CONSUMED),
  )

private fun previewItem(id: Long, name: String, daysFromToday: Long, type: DateType, status: ItemStatus = ItemStatus.ACTIVE) =
  FoodItem(
    id = id,
    name = name,
    date = PreviewToday.plusDays(daysFromToday),
    dateType = type,
    status = status,
    createdAt = Instant.EPOCH,
  )

private fun previewState(
  items: List<FoodItem> = PreviewItems,
  filter: ItemFilter = ItemFilter.ACTIVE,
  query: String = "",
  isSearchActive: Boolean = false,
  loadFailed: Boolean = false,
) =
  ItemListUiState(
    today = PreviewToday,
    isLoading = false,
    loadFailed = loadFailed,
    filter = filter,
    query = query,
    isSearchActive = isSearchActive,
    content = buildItemList(if (loadFailed) emptyList() else items, PreviewToday, filter, query),
  )

@Composable
private fun PreviewScreen(state: ItemListUiState) {
  ExpirySnapTheme {
    ItemListScreen(
      state = state,
      snackbarHostState = remember { SnackbarHostState() },
      onAddItem = {},
      onScanItem = {},
      onEditItem = {},
      onFilterChange = {},
      onQueryChange = {},
      onSearchActiveChange = {},
      onRetry = {},
      rowActions = ItemRowActions({}, {}, {}, {}),
    )
  }
}

@ListPreviews
@Composable
private fun ItemListPreview() = PreviewScreen(previewState())

@ListPreviews
@Composable
private fun ItemListConsumedPreview() = PreviewScreen(previewState(filter = ItemFilter.CONSUMED))

@ListPreviews
@Composable
private fun ItemListSearchPreview() = PreviewScreen(previewState(query = "milk", isSearchActive = true))

@ListPreviews
@Composable
private fun ItemListNoMatchesPreview() = PreviewScreen(previewState(query = "olives", isSearchActive = true))

@ListPreviews
@Composable
private fun ItemListFirstRunPreview() = PreviewScreen(previewState(items = emptyList()))

@ListPreviews
@Composable
private fun ItemListLoadFailedPreview() = PreviewScreen(previewState(loadFailed = true))

@ListPreviews
@Composable
private fun ItemListLoadingPreview() = PreviewScreen(ItemListUiState(today = PreviewToday))

// endregion
