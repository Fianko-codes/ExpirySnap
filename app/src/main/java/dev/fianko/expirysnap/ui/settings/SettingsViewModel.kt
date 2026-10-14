package dev.fianko.expirysnap.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.domain.reminder.DEFAULT_REMINDER_THRESHOLDS
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.PostResult
import dev.fianko.expirysnap.notifications.ReminderNotifier
import dev.fianko.expirysnap.notifications.ReminderScheduler
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One-off feedback, shown once in a snackbar. */
enum class SettingsMessage {
  TEST_SENT,
  TEST_BLOCKED,
  SAVE_FAILED,
}

data class SettingsUiState(
  val isLoading: Boolean = true,
  val remindersEnabled: Boolean = false,
  val thresholds: Set<ReminderThreshold> = DEFAULT_REMINDER_THRESHOLDS,
  val access: NotificationAccess = NotificationAccess.ALLOWED,
  /** Whether the Android 13+ notification permission prompt has ever been shown. */
  val promptShownBefore: Boolean = false,
  val message: SettingsMessage? = null,
) {
  /** Reminders are on, but Android won't show them until the user changes a system setting. */
  val remindersBlocked: Boolean
    get() = remindersEnabled && access != NotificationAccess.ALLOWED

  val canSendTest: Boolean
    get() = access == NotificationAccess.ALLOWED
}

class SettingsViewModel(
  private val settings: ReminderSettingsRepository,
  private val scheduler: ReminderScheduler,
  private val notifier: ReminderNotifier,
) : ViewModel() {
  init {
    // The channel must exist for its state to be read, and for it to appear in system settings.
    notifier.ensureChannel()
  }

  private val access = MutableStateFlow(notifier.access())
  private val message = MutableStateFlow<SettingsMessage?>(null)

  val uiState: StateFlow<SettingsUiState> =
    combine(settings.settings, settings.notificationPromptShown, access, message) { current, promptShown, access, message ->
        SettingsUiState(
          isLoading = false,
          remindersEnabled = current.enabled,
          thresholds = current.thresholds,
          access = access,
          promptShownBefore = promptShown,
          message = message,
        )
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(access = access.value))

  /**
   * Re-reads permission and channel state; call when returning from system settings or a prompt.
   * When notifications have just become allowed, reminders that are already due are checked for
   * straight away rather than at the next periodic check, up to 12 hours later.
   */
  fun refreshAccess() {
    val previous = access.value
    val current = notifier.access()
    access.value = current
    if (previous != NotificationAccess.ALLOWED && current == NotificationAccess.ALLOWED) {
      viewModelScope.launch { if (settings.settings.first().enabled) scheduler.checkNow() }
    }
  }

  /**
   * Saves the master switch and starts or stops the background check to match. Turning reminders
   * on doesn't depend on permission: if notifications are blocked, the screen explains how to allow
   * them, and reminders start arriving once they are.
   */
  fun setRemindersEnabled(enabled: Boolean) = save {
    settings.setEnabled(enabled)
    if (enabled) scheduler.schedule() else scheduler.cancel()
  }

  fun setThresholdEnabled(threshold: ReminderThreshold, enabled: Boolean) = save {
    settings.setThresholdEnabled(threshold, enabled)
  }

  /** Call just before launching the system permission prompt. */
  fun onPermissionPromptShown() = save { settings.markNotificationPromptShown() }

  fun sendTestNotification() {
    val result = notifier.postTest()
    refreshAccess()
    message.value = if (result == PostResult.POSTED) SettingsMessage.TEST_SENT else SettingsMessage.TEST_BLOCKED
  }

  fun onMessageShown(shown: SettingsMessage) {
    message.compareAndSet(shown, null)
  }

  private fun save(block: suspend () -> Unit) {
    viewModelScope.launch {
      try {
        block()
      } catch (_: IOException) {
        message.value = SettingsMessage.SAVE_FAILED
      }
    }
  }
}

/**
 * Whether turning reminders on (or tapping "Allow notifications") should show the system
 * permission prompt. It's shown only when it can appear: before it was ever shown, or when Android
 * reports the user may be asked again ([showRationale]). Otherwise the user is sent to system
 * settings, so the app never prompts repeatedly.
 */
fun shouldRequestNotificationPermission(access: NotificationAccess, promptShownBefore: Boolean, showRationale: Boolean): Boolean =
  access == NotificationAccess.PERMISSION_DENIED && (!promptShownBefore || showRationale)
