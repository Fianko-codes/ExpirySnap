package dev.fianko.expirysnap.ui.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fianko.expirysnap.data.reminder.PermissionRequestHistory
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.domain.reminder.DEFAULT_REMINDER_THRESHOLDS
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.PostResult
import dev.fianko.expirysnap.notifications.ReminderNotificationSync
import dev.fianko.expirysnap.notifications.ReminderNotifier
import dev.fianko.expirysnap.notifications.ReminderScheduler
import java.io.IOException
import kotlinx.coroutines.CancellationException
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
  /** What "Allow notifications" does: show Android's prompt, or open system settings. */
  val permissionAction: PermissionAction = PermissionAction.NONE,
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
  private val permissionHistory: PermissionRequestHistory,
  private val notificationSync: ReminderNotificationSync,
  private val sdkInt: Int = Build.VERSION.SDK_INT,
) : ViewModel() {
  init {
    // The channel must exist for its state to be read, and for it to appear in system settings.
    notifier.ensureChannel()
  }

  private val access = MutableStateFlow(notifier.access())
  /** Android's shouldShowRequestPermissionRationale, which only the screen's activity can read. */
  private val showRationale = MutableStateFlow(false)
  private val message = MutableStateFlow<SettingsMessage?>(null)

  val uiState: StateFlow<SettingsUiState> =
    combine(settings.settings, access, showRationale, permissionHistory.blockedOnSdk, message) { current, access, rationale, blockedOnSdk, message ->
        SettingsUiState(
          isLoading = false,
          remindersEnabled = current.enabled,
          thresholds = current.thresholds,
          access = access,
          permissionAction = notificationPermissionAction(sdkInt, access, rationale, blockedHere = blockedOnSdk == sdkInt),
          message = message,
        )
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(access = access.value))

  /**
   * Re-reads permission and channel state; call when the screen resumes (e.g. back from system
   * settings). [showRationale] is Android's current answer for the notification permission.
   *
   * When notifications have just become allowed, reminders that are already due are checked for
   * straight away rather than at the next periodic check, up to 12 hours later.
   */
  fun refreshAccess(showRationale: Boolean) {
    val previous = access.value
    val current = notifier.access()
    access.value = current
    this.showRationale.value = showRationale
    // Allowed now, or Android offers to ask again: an earlier "blocked" record no longer holds.
    if (current == NotificationAccess.ALLOWED || showRationale) save { permissionHistory.clear() }
    if (previous != NotificationAccess.ALLOWED && current == NotificationAccess.ALLOWED) {
      viewModelScope.launch { if (settings.settings.first().enabled) scheduler.checkNow() }
    }
  }

  /**
   * Call with the permission prompt's result. Denied with no offer to ask again means the user
   * denied it for good, or Android didn't show the prompt at all; the next tap then opens system
   * settings instead of a prompt that can't appear. (Dismissing a first prompt looks the same to
   * the app, and also leads to settings, where notifications can still be allowed.)
   */
  fun onPermissionResult(granted: Boolean, showRationale: Boolean) {
    refreshAccess(showRationale)
    if (!granted && !showRationale) save { permissionHistory.recordBlocked(sdkInt) }
  }

  /**
   * Saves the master switch and starts or stops the background check to match. Turning reminders
   * on doesn't depend on permission: if notifications are blocked, the screen explains how to allow
   * them, and reminders start arriving once they are. Turning them off also removes reminder
   * notifications still showing; other notifications are left alone.
   */
  fun setRemindersEnabled(enabled: Boolean) = save {
    // Saved first: a check already running re-reads the switch before posting.
    settings.setEnabled(enabled)
    if (enabled) {
      scheduler.schedule()
    } else {
      scheduler.cancel()
      clearReminderNotifications()
    }
  }

  fun setThresholdEnabled(threshold: ReminderThreshold, enabled: Boolean) = save {
    settings.setThresholdEnabled(threshold, enabled)
  }

  fun sendTestNotification() {
    val result = notifier.postTest()
    refreshAccess(showRationale.value)
    message.value = if (result == PostResult.POSTED) SettingsMessage.TEST_SENT else SettingsMessage.TEST_BLOCKED
  }

  fun onMessageShown(shown: SettingsMessage) {
    message.compareAndSet(shown, null)
  }

  private suspend fun clearReminderNotifications() {
    try {
      notificationSync.clearAll()
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      // Reminders are already off and nothing new will be posted; a notification left showing
      // can still be dismissed by the user.
    }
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

/** What "Allow notifications", or turning reminders on, should do about the permission. */
enum class PermissionAction {
  /** Notifications are allowed. */
  NONE,
  /** Show Android's permission prompt. */
  REQUEST,
  /** Only system settings can allow notifications now. */
  OPEN_SETTINGS,
}

/**
 * Decides from Android's current state, never from a remembered "already asked" flag alone.
 *
 * When the permission is denied and Android offers to ask again ([showRationale]), the prompt is
 * shown. Otherwise Android reports a permission that was never requested here (first launch, a
 * reset of app permissions, restored app data, a new device or OS version) exactly like one denied
 * for good. [blockedHere], the device-local record of the last prompt on this Android version,
 * tells them apart; without it the prompt is tried, and if Android refuses silently that result is
 * recorded so the next attempt opens settings. Nothing here runs on an ordinary launch: the prompt
 * is only shown when the user turns reminders on or asks to allow notifications.
 *
 * Before Android 13 there is no runtime permission; blocked notifications are fixed in settings.
 */
fun notificationPermissionAction(sdkInt: Int, access: NotificationAccess, showRationale: Boolean, blockedHere: Boolean): PermissionAction =
  when {
    access == NotificationAccess.ALLOWED -> PermissionAction.NONE
    access != NotificationAccess.PERMISSION_DENIED || sdkInt < Build.VERSION_CODES.TIRAMISU -> PermissionAction.OPEN_SETTINGS
    showRationale || !blockedHere -> PermissionAction.REQUEST
    else -> PermissionAction.OPEN_SETTINGS
  }
