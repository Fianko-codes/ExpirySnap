package dev.fianko.expirysnap.ui.settings

import dev.fianko.expirysnap.domain.reminder.DEFAULT_REMINDER_THRESHOLDS
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.testing.FakeReminderNotifier
import dev.fianko.expirysnap.testing.FakeReminderScheduler
import dev.fianko.expirysnap.testing.FakeReminderSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettingsViewModelTest {

  private val settings = FakeReminderSettingsRepository()
  private val scheduler = FakeReminderScheduler()
  private val notifier = FakeReminderNotifier(access = NotificationAccess.PERMISSION_DENIED)

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun newViewModel() = SettingsViewModel(settings, scheduler, notifier)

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
    viewModel.refreshAccess()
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
    viewModel.refreshAccess()
    assertEquals(listOf("schedule", "checkNow"), scheduler.calls)

    // Nothing changed on the next resume: no extra check.
    viewModel.refreshAccess()
    assertEquals(listOf("schedule", "checkNow"), scheduler.calls)
  }

  @Test
  fun notificationsBecomingAllowed_withRemindersOff_doesNotCheck() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    notifier.access = NotificationAccess.ALLOWED
    viewModel.refreshAccess()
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
  fun promptShown_isRemembered() = runTest {
    val viewModel = newViewModel()
    collect(viewModel)
    viewModel.onPermissionPromptShown()
    assertTrue(settings.notificationPromptShown.first())
    assertTrue(viewModel.uiState.value.promptShownBefore)
  }

  @Test
  fun preferences_areReadBackByANewViewModel() = runTest {
    settings.set(ReminderSettings(enabled = true, thresholds = setOf(ReminderThreshold.ON_DATE)))
    val viewModel = newViewModel()
    collect(viewModel)
    assertTrue(viewModel.uiState.value.remindersEnabled)
    assertEquals(setOf(ReminderThreshold.ON_DATE), viewModel.uiState.value.thresholds)
  }

  @Test
  fun permissionPrompt_onlyWhenItCanAppear() {
    val denied = NotificationAccess.PERMISSION_DENIED
    // Never asked: ask.
    assertTrue(shouldRequestNotificationPermission(denied, promptShownBefore = false, showRationale = false))
    // Declined once: Android allows asking once more.
    assertTrue(shouldRequestNotificationPermission(denied, promptShownBefore = true, showRationale = true))
    // Declined permanently: send to settings instead of prompting again.
    assertFalse(shouldRequestNotificationPermission(denied, promptShownBefore = true, showRationale = false))
    // Already allowed, or blocked in a way a prompt can't fix.
    for (access in listOf(NotificationAccess.ALLOWED, NotificationAccess.APP_BLOCKED, NotificationAccess.CHANNEL_BLOCKED)) {
      assertFalse(shouldRequestNotificationPermission(access, promptShownBefore = false, showRationale = true))
    }
  }

  @Test
  fun homeStatus_summarizesSwitchAndAccess() {
    assertEquals(ReminderStatus.OFF, reminderStatus(enabled = false, NotificationAccess.ALLOWED))
    assertEquals(ReminderStatus.OFF, reminderStatus(enabled = false, NotificationAccess.PERMISSION_DENIED))
    assertEquals(ReminderStatus.ON, reminderStatus(enabled = true, NotificationAccess.ALLOWED))
    assertEquals(ReminderStatus.BLOCKED, reminderStatus(enabled = true, NotificationAccess.CHANNEL_BLOCKED))
  }
}
