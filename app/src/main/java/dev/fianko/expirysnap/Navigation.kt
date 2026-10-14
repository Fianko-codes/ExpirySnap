package dev.fianko.expirysnap

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.fianko.expirysnap.ui.editor.ItemEditorRoute
import dev.fianko.expirysnap.ui.editor.ItemEditorViewModel
import dev.fianko.expirysnap.ui.list.ItemListRoute
import dev.fianko.expirysnap.ui.list.ItemListViewModel

@Composable
fun MainNavigation(container: AppContainer) {
  val backStack = rememberNavBackStack(Home)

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
            onEditItem = { id -> backStack.openEditor(ItemEditor(id)) },
          )
        }
        entry<ItemEditor> { key ->
          ItemEditorRoute(
            viewModel = viewModel { ItemEditorViewModel(key.itemId, container.foodItemRepository, container.clock) },
            onClose = { if (backStack.lastOrNull() == key) backStack.popIfNotRoot() },
          )
        }
      },
  )
}

/** Ignores repeated taps that would stack several editors. */
private fun NavBackStack<NavKey>.openEditor(key: ItemEditor) {
  if (lastOrNull() !is ItemEditor) add(key)
}

private fun NavBackStack<NavKey>.popIfNotRoot() {
  if (size > 1) removeAt(lastIndex)
}
