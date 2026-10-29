package dev.fianko.expirysnap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.fianko.expirysnap.camera.ScannerCamera
import dev.fianko.expirysnap.notifications.ReminderTarget
import dev.fianko.expirysnap.ocr.MlKitTextRecognizer
import dev.fianko.expirysnap.ui.editor.ItemEditorRoute
import dev.fianko.expirysnap.ui.editor.ItemEditorViewModel
import dev.fianko.expirysnap.ui.list.ItemListRoute
import dev.fianko.expirysnap.ui.list.ItemListViewModel
import dev.fianko.expirysnap.ui.scanner.ScannerRoute
import dev.fianko.expirysnap.ui.scanner.ScannerViewModel
import dev.fianko.expirysnap.ui.settings.SettingsRoute
import dev.fianko.expirysnap.ui.settings.SettingsViewModel
import dev.fianko.expirysnap.ui.settings.rememberReminderStatus

/**
 * App navigation. [reminderTarget] is a tapped reminder notification still to be shown; once it
 * has been, [onReminderTargetShown] is called.
 */
@Composable
fun MainNavigation(container: AppContainer, reminderTarget: ReminderTarget? = null, onReminderTargetShown: () -> Unit = {}) {
  val backStack = rememberNavBackStack(Home)

  LaunchedEffect(reminderTarget) {
    if (reminderTarget != null) {
      backStack.showReminderTarget(reminderTarget)
      onReminderTargetShown()
    }
  }

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.popIfNotRoot() },
    // Scopes each screen's ViewModel to its back-stack entry, so an editor's state is cleared when it closes.
    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
    entryProvider =
      entryProvider {
        entry<Home> {
          ItemListRoute(
            viewModel = viewModel { ItemListViewModel(container.foodItemRepository, container.clock) },
            onAddItem = { backStack.openEditor(ItemEditor()) },
            onScanItem = { backStack.openScanner(Scanner()) },
            onEditItem = { id -> backStack.openEditor(ItemEditor(id)) },
            reminderStatus = rememberReminderStatus(container.reminderSettings, container.reminderNotifier),
            onOpenSettings = { backStack.openSettings() },
          )
        }
        entry<ItemEditor> { key ->
          ItemEditorRoute(
            viewModel =
              viewModel {
                ItemEditorViewModel(key.itemId, container.foodItemRepository, container.clock, key.scan, key.initialName)
              },
            onClose = { if (backStack.lastOrNull() == key) backStack.popIfNotRoot() },
            // Rescanning replaces the editor, so back from the next result returns home.
            onRescan = { name -> backStack.replaceTop(key, Scanner(itemName = name)) },
          )
        }
        entry<Scanner> { key ->
          ScannerRoute(
            viewModel = viewModel { ScannerViewModel(ScannerCamera(), MlKitTextRecognizer(), container.clock) },
            // The scanner is replaced rather than stacked: after saving or backing out of the
            // confirmation, the user returns home, not to a camera they've finished with.
            onDatesFound = { result -> backStack.replaceTop(key, ItemEditor(scan = result, initialName = key.itemName)) },
            onEnterManually = { backStack.replaceTop(key, ItemEditor(initialName = key.itemName)) },
            onClose = { if (backStack.lastOrNull() == key) backStack.popIfNotRoot() },
          )
        }
        entry<Settings> {
          SettingsRoute(
            viewModel =
              viewModel {
                SettingsViewModel(
                  container.reminderSettings,
                  container.reminderScheduler,
                  container.reminderNotifier,
                  container.permissionRequestHistory,
                  container.reminderNotificationSync,
                )
              },
            onBack = { if (backStack.lastOrNull() == Settings) backStack.popIfNotRoot() },
          )
        }
      },
  )
}

/**
 * Shows what a tapped reminder points to. Settings is closed, since it holds no unsaved input. An
 * open editor or scanner is kept (underneath the item, or still showing for the item list) so the
 * user's unsaved work is never discarded.
 */
internal fun MutableList<NavKey>.showReminderTarget(target: ReminderTarget) {
  while (size > 1 && lastOrNull() == Settings) removeAt(lastIndex)
  if (target is ReminderTarget.Item) {
    val editor = ItemEditor(target.itemId)
    if (lastOrNull() != editor) {
      // Keys must be unique in the back stack, so an older copy of this editor is dropped first.
      remove(editor)
      add(editor)
    }
  }
}

/** Ignores repeated taps that would stack several settings screens. */
private fun NavBackStack<NavKey>.openSettings() {
  if (lastOrNull() == Home) add(Settings)
}

/** Ignores repeated taps that would stack several editors. */
private fun NavBackStack<NavKey>.openEditor(key: ItemEditor) {
  if (lastOrNull() !is ItemEditor) add(key)
}

/** Ignores repeated taps that would stack several scanners or open one over an editor. */
private fun NavBackStack<NavKey>.openScanner(key: Scanner) {
  if (lastOrNull() !is Scanner && lastOrNull() !is ItemEditor) add(key)
}

/** Replaces [current] with [next] if [current] is still on top; ignores stale callbacks. */
private fun NavBackStack<NavKey>.replaceTop(current: NavKey, next: NavKey) {
  if (lastOrNull() == current) set(lastIndex, next)
}

private fun NavBackStack<NavKey>.popIfNotRoot() {
  if (size > 1) removeAt(lastIndex)
}
