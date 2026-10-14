package dev.fianko.expirysnap

import androidx.navigation3.runtime.NavKey
import dev.fianko.expirysnap.notifications.ReminderTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderNavigationTest {

  private fun stack(vararg keys: NavKey): MutableList<NavKey> = mutableListOf(*keys)

  @Test
  fun itemReminder_fromHome_opensTheItem() {
    val backStack = stack(Home)
    backStack.showReminderTarget(ReminderTarget.Item(5))
    assertEquals(listOf(Home, ItemEditor(5)), backStack)
  }

  @Test
  fun itemReminder_closesSettings() {
    val backStack = stack(Home, Settings)
    backStack.showReminderTarget(ReminderTarget.Item(5))
    assertEquals(listOf(Home, ItemEditor(5)), backStack)
  }

  @Test
  fun itemReminder_alreadyShowing_changesNothing() {
    val backStack = stack(Home, ItemEditor(5))
    backStack.showReminderTarget(ReminderTarget.Item(5))
    assertEquals(listOf(Home, ItemEditor(5)), backStack)
  }

  @Test
  fun itemReminder_keepsAnOpenEditorUnderneath() {
    val backStack = stack(Home, ItemEditor(null, initialName = "Half-typed"))
    backStack.showReminderTarget(ReminderTarget.Item(5))
    assertEquals(listOf(Home, ItemEditor(null, initialName = "Half-typed"), ItemEditor(5)), backStack)
  }

  @Test
  fun itemReminder_movesAnOlderCopyToTheTop() {
    val backStack = stack(Home, ItemEditor(5), ItemEditor(9))
    backStack.showReminderTarget(ReminderTarget.Item(5))
    assertEquals(listOf(Home, ItemEditor(9), ItemEditor(5)), backStack)
  }

  @Test
  fun listReminder_returnsHomeFromSettings_butNeverDiscardsAnEditorOrScanner() {
    val fromSettings = stack(Home, Settings)
    fromSettings.showReminderTarget(ReminderTarget.ItemList)
    assertEquals(listOf<NavKey>(Home), fromSettings)

    val editing = stack(Home, ItemEditor(3))
    editing.showReminderTarget(ReminderTarget.ItemList)
    assertEquals(listOf(Home, ItemEditor(3)), editing)

    val scanning = stack(Home, Scanner())
    scanning.showReminderTarget(ReminderTarget.ItemList)
    assertEquals(listOf(Home, Scanner()), scanning)
  }
}
