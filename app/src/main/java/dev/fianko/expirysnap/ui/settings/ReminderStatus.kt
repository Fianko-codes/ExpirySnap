package dev.fianko.expirysnap.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.ReminderNotifier
import kotlinx.coroutines.flow.map

/** Reminder state summarized for the home screen's settings button. */
enum class ReminderStatus {
  OFF,
  ON,
  /** Turned on, but notifications are blocked in system settings. */
  BLOCKED,
}

fun reminderStatus(enabled: Boolean, access: NotificationAccess): ReminderStatus =
  when {
    !enabled -> ReminderStatus.OFF
    access != NotificationAccess.ALLOWED -> ReminderStatus.BLOCKED
    else -> ReminderStatus.ON
  }

/** Current [ReminderStatus], re-checking notification access whenever the screen resumes. */
@Composable
fun rememberReminderStatus(settings: ReminderSettingsRepository, notifier: ReminderNotifier): ReminderStatus {
  val enabled by remember(settings) { settings.settings.map { it.enabled } }.collectAsStateWithLifecycle(initialValue = false)
  var access by remember(notifier) { mutableStateOf(notifier.access()) }
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = notifier.access() }
  return reminderStatus(enabled, access)
}
