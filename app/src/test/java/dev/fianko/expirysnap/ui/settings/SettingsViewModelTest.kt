package dev.fianko.expirysnap.ui.settings

import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.reminder.DEFAULT_REMINDER_THRESHOLDS
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.AndroidReminderNotifier
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.ReminderNotificationSync
import dev.fianko.expirysnap.testing.FakeFoodItemRepository
import dev.fianko.expirysnap.testing.FakePermissionRequestHistory
import dev.fianko.expirysnap.testing.FakeReminderNotifier
import dev.fianko.expirysnap.testing.FakeReminderScheduler
import dev.fianko.expirysnap.testing.FakeReminderSettingsRepository
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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

class SettingsViewModelTest {

  private val settings = FakeReminderSettingsRepository()
  private val scheduler = FakeReminderScheduler()
  private val notifier = FakeReminderNotifier(access = NotificationAccess.PERMISSION_DENIED)
  private val history = FakePermissionRequestHistory()
  private val items = FakeFoodItemRepository()

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun newViewModel(sdkInt: Int = SDK) =
    SettingsViewModel(settings, scheduler, notifier, history, ReminderNotificationSync(items, notifier, Mutex()), sdkInt)

  private fun kotlinx.coroutines.test.TestScope.collect(viewModel: SettingsViewModel) {
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
  }

  @Test
  fun defaults_areOffWithThreeAndOneDay() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    val state = viewModel.uiState.value
    assertFalse(state.isLoading)
    assertFalse(state.remindersEnabled)
    assertEquals(DEFAULT_REMINDER_THRESHOLDS, state.thresholds)
    assertEquals(NotificationAccess.PERMISSION_DENIED, state.access)
    assertFalse(state.remindersBlocked)
    assertEquals(1, notifier.channelEnsured)
    assertTrue(scheduler.calls.isEmpty())
  }

  @Test
  fun enabling_savesAndSchedules_disabling_cancels() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)

    viewModel.setRemindersEnabled(true)
    assertTrue(settings.current.enabled)
    assertTrue(scheduler.scheduled)
    assertTrue(viewModel.uiState.value.remindersEnabled)

    viewModel.setRemindersEnabled(false)
    assertFalse(settings.current.enabled)
    assertFalse(scheduler.scheduled)

    viewModel.setRemindersEnabled(true)
    assertEquals(listOf("schedule", "cancel", "schedule"), scheduler.calls)
  }

  @Test
  fun enabledWithoutPermission_isShownAsBlocked() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.setRemindersEnabled(true)
    assertTrue(viewModel.uiState.value.remindersBlocked)
    assertFalse(viewModel.uiState.value.canSendTest)

    // The user allows notifications in system settings and returns.
    notifier.access = NotificationAccess.ALLOWED
    viewModel.refreshAccess(showRationale = false)
    assertFalse(viewModel.uiState.value.remindersBlocked)
    assertTrue(viewModel.uiState.value.canSendTest)
  }

  @Test
  fun notificationsBecomingAllowed_checksRightAwayWhenRemindersAreOn() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.setRemindersEnabled(true)

    // The prompt is answered "Allow" (or the user allows notifications in system settings).
    notifier.access = NotificationAccess.ALLOWED
    viewModel.refreshAccess(showRationale = false)
    assertEquals(listOf("schedule", "checkNow"), scheduler.calls)

    // Nothing changed on the next resume: no extra check.
    viewModel.refreshAccess(showRationale = false)
    assertEquals(listOf("schedule", "checkNow"), scheduler.calls)
  }

  @Test
  fun notificationsBecomingAllowed_withRemindersOff_doesNotCheck() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    notifier.access = NotificationAccess.ALLOWED
    viewModel.refreshAccess(showRationale = false)
    assertTrue(scheduler.calls.isEmpty())
  }

  @Test
  fun changingIntervals_updatesSavedThresholds() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.setThresholdEnabled(ReminderThreshold.SEVEN_DAYS, true)
    viewModel.setThresholdEnabled(ReminderThreshold.ONE_DAY, false)
    assertEquals(setOf(ReminderThreshold.SEVEN_DAYS, ReminderThreshold.THREE_DAYS), settings.current.thresholds)
    assertEquals(settings.current.thresholds, viewModel.uiState.value.thresholds)
  }

  @Test
  fun testNotification_reportsSuccessOrBlocked() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)

    viewModel.sendTestNotification()
    assertEquals(SettingsMessage.TEST_BLOCKED, viewModel.uiState.value.message)
    assertEquals(0, notifier.testPosts)
    viewModel.onMessageShown(SettingsMessage.TEST_BLOCKED)

    notifier.access = NotificationAccess.ALLOWED
    viewModel.sendTestNotification()
    assertEquals(SettingsMessage.TEST_SENT, viewModel.uiState.value.message)
    assertEquals(1, notifier.testPosts)
    // A test never counts as a real reminder.
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun saveFailure_isReported() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    settings.failWrites = true
    viewModel.setRemindersEnabled(true)
    assertEquals(SettingsMessage.SAVE_FAILED, viewModel.uiState.value.message)
    assertFalse(scheduler.scheduled)
  }

  @Test
  fun preferences_areReadBackByANewViewModel() = runTest {
    settings.set(ReminderSettings(enabled = true, thresholds = setOf(ReminderThreshold.ON_DATE)))
    val viewModel = newViewModel()
    collect(viewModel)
    assertTrue(viewModel.uiState.value.remindersEnabled)
    assertEquals(setOf(ReminderThreshold.ON_DATE), viewModel.uiState.value.thresholds)
  }

  // ---- Notification permission: Android's live state decides; history only breaks the tie ----

  @Test
  fun freshInstall_offersThePrompt() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.refreshAccess(showRationale = false)
    assertEquals(PermissionAction.REQUEST, viewModel.uiState.value.permissionAction)
  }

  @Test
  fun deniedOnce_promptIsOfferedAgain() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.onPermissionResult(granted = false, showRationale = true)
    assertEquals(PermissionAction.REQUEST, viewModel.uiState.value.permissionAction)
    assertNull(history.value)
  }

  @Test
  fun deniedForGood_opensSettings_evenAfterRelaunch() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.onPermissionResult(granted = false, showRationale = false)
    assertEquals(PermissionAction.OPEN_SETTINGS, viewModel.uiState.value.permissionAction)
    assertEquals(SDK, history.value)

    // A later launch reads the same device-local record and doesn't prompt into a dead end.
    val relaunched = newViewModel()
    collect(relaunched)
    relaunched.refreshAccess(showRationale = false)
    assertEquals(PermissionAction.OPEN_SETTINGS, relaunched.uiState.value.permissionAction)
  }

  @Test
  fun grantedInSystemSettings_thenRevoked_promptIsOfferedAgain() = runTest {
    history.recordBlocked(SDK)
    val viewModel = newViewModel()
    collect(viewModel)
    settings.setEnabled(true)

    // App settings changed externally: the user allows notifications there and returns.
    notifier.access = NotificationAccess.ALLOWED
    viewModel.refreshAccess(showRationale = false)
    assertEquals(PermissionAction.NONE, viewModel.uiState.value.permissionAction)
    assertNull(history.value)
    assertEquals(listOf("checkNow"), scheduler.calls)

    // Later revoked: the old "blocked" record is gone, so the prompt is tried again.
    notifier.access = NotificationAccess.PERMISSION_DENIED
    viewModel.refreshAccess(showRationale = false)
    assertEquals(PermissionAction.REQUEST, viewModel.uiState.value.permissionAction)
  }

  @Test
  fun rationaleFromAndroid_overridesAStaleBlockedRecord() = runTest {
    history.recordBlocked(SDK)
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.refreshAccess(showRationale = true)
    assertEquals(PermissionAction.REQUEST, viewModel.uiState.value.permissionAction)
    assertNull(history.value)
  }

  @Test
  fun blockedRecordFromAnOlderAndroidVersion_isIgnoredAfterUpgrade() = runTest {
    history.recordBlocked(SDK - 1)
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.refreshAccess(showRationale = false)
    assertEquals(PermissionAction.REQUEST, viewModel.uiState.value.permissionAction)
  }

  @Test
  fun restoredAppData_withoutDeviceHistory_offersThePrompt() = runTest {
    // Restored settings (reminders on) arrive without the no-backup permission record.
    settings.set(ReminderSettings(enabled = true))
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.refreshAccess(showRationale = false)
    assertTrue(viewModel.uiState.value.remindersBlocked)
    assertEquals(PermissionAction.REQUEST, viewModel.uiState.value.permissionAction)
  }

  @Test
  fun permissionAction_coversEveryAccessStateAndVersion() {
    val denied = NotificationAccess.PERMISSION_DENIED
    assertEquals(PermissionAction.REQUEST, notificationPermissionAction(SDK, denied, showRationale = false, blockedHere = false))
    assertEquals(PermissionAction.REQUEST, notificationPermissionAction(SDK, denied, showRationale = true, blockedHere = true))
    assertEquals(PermissionAction.OPEN_SETTINGS, notificationPermissionAction(SDK, denied, showRationale = false, blockedHere = true))
    assertEquals(PermissionAction.NONE, notificationPermissionAction(SDK, NotificationAccess.ALLOWED, showRationale = true, blockedHere = true))
    // Blocked app-wide or per channel: a prompt can't fix it.
    for (access in listOf(NotificationAccess.APP_BLOCKED, NotificationAccess.CHANNEL_BLOCKED)) {
      assertEquals(PermissionAction.OPEN_SETTINGS, notificationPermissionAction(SDK, access, showRationale = true, blockedHere = false))
    }
    // Android 12 and lower have no notification permission to request.
    assertEquals(PermissionAction.OPEN_SETTINGS, notificationPermissionAction(32, denied, showRationale = false, blockedHere = false))
    assertEquals(PermissionAction.OPEN_SETTINGS, notificationPermissionAction(26, NotificationAccess.APP_BLOCKED, showRationale = false, blockedHere = false))
    assertEquals(PermissionAction.NONE, notificationPermissionAction(26, NotificationAccess.ALLOWED, showRationale = false, blockedHere = false))
  }

  // ---- Turning reminders off ----

  @Test
  fun disabling_clearsShowingReminderNotifications() = runTest {
    notifier.access = NotificationAccess.ALLOWED
    val today = LocalDate.of(2026, 10, 14)
    fun due(id: Long) =
      DueReminder(FoodItem(id = id, name = "Item $id", date = today.plusDays(1), dateType = DateType.EXPIRY, createdAt = Instant.EPOCH), ReminderThreshold.ONE_DAY, 1)
    notifier.post(ReminderMessage.Single(due(1)))
    notifier.post(ReminderMessage.Grouped(listOf(due(2), due(3))))
    assertEquals(setOf(AndroidReminderNotifier.itemTag(1), AndroidReminderNotifier.GROUP_TAG), notifier.showingTags())

    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.setRemindersEnabled(true)
    viewModel.setRemindersEnabled(false)

    assertTrue(notifier.showingTags().isEmpty())
    assertEquals(listOf("schedule", "cancel"), scheduler.calls)
  }

  @Test
  fun enabling_leavesShowingNotificationsAlone() = runTest {
    notifier.access = NotificationAccess.ALLOWED
    notifier.showLegacy(AndroidReminderNotifier.itemTag(9), itemId = 9)
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.setRemindersEnabled(true)
    assertEquals(setOf(AndroidReminderNotifier.itemTag(9)), notifier.showingTags())
  }

  @Test
  fun homeStatus_summarizesSwitchAndAccess() {
    assertEquals(ReminderStatus.OFF, reminderStatus(enabled = false, NotificationAccess.ALLOWED))
    assertEquals(ReminderStatus.OFF, reminderStatus(enabled = false, NotificationAccess.PERMISSION_DENIED))
    assertEquals(ReminderStatus.ON, reminderStatus(enabled = true, NotificationAccess.ALLOWED))
    assertEquals(ReminderStatus.BLOCKED, reminderStatus(enabled = true, NotificationAccess.CHANNEL_BLOCKED))
  }

  private companion object {
    const val SDK = 35
  }
}
