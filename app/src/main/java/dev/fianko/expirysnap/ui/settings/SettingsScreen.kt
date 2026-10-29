package dev.fianko.expirysnap.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.openNotificationSettings
import dev.fianko.expirysnap.theme.ExpirySnapTheme

/**
 * Reminder and notification settings.
 *
 * The notification permission is requested only in response to the user turning reminders on or
 * tapping "Allow notifications", and only while Android may still show its prompt (see
 * [notificationPermissionAction]); otherwise the user is sent to system settings. Access is
 * re-checked on every resume to pick up changes made there.
 */
@Composable
fun SettingsRoute(viewModel: SettingsViewModel, onBack: () -> Unit) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val activity = LocalActivity.current
  val context = LocalContext.current

  fun showRationale(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS) } == true

  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshAccess(showRationale()) }

  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      viewModel.onPermissionResult(granted, showRationale())
    }

  fun canPrompt(): Boolean = state.permissionAction == PermissionAction.REQUEST

  fun requestPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
  }

  val message = state.message
  val messageText =
    when (message) {
      SettingsMessage.TEST_SENT -> stringResource(R.string.settings_test_sent)
      SettingsMessage.TEST_BLOCKED -> stringResource(R.string.settings_test_blocked)
      SettingsMessage.SAVE_FAILED -> stringResource(R.string.settings_save_failed)
      null -> null
    }
  LaunchedEffect(message) {
    if (message == null || messageText == null) return@LaunchedEffect
    snackbarHostState.showSnackbar(messageText)
    viewModel.onMessageShown(message)
  }

  SettingsScreen(
    state = state,
    snackbarHostState = snackbarHostState,
    onBack = onBack,
    onRemindersToggle = { checked ->
      viewModel.setRemindersEnabled(checked)
      if (checked && canPrompt()) requestPermission()
    },
    onThresholdToggle = viewModel::setThresholdEnabled,
    onAllowNotifications = { if (canPrompt()) requestPermission() else context.openNotificationSettings(state.access) },
    onOpenNotificationSettings = { context.openNotificationSettings(state.access) },
    onSendTest = viewModel::sendTestNotification,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
  state: SettingsUiState,
  snackbarHostState: SnackbarHostState,
  onBack: () -> Unit,
  onRemindersToggle: (Boolean) -> Unit,
  onThresholdToggle: (ReminderThreshold, Boolean) -> Unit,
  onAllowNotifications: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
  onSendTest: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.settings_title)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    if (state.isLoading) {
      Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
      return@Scaffold
    }

    Column(
      Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding).verticalScroll(rememberScrollState())
    ) {
      SectionHeader(stringResource(R.string.settings_section_reminders))
      ListItem(
        headlineContent = { Text(stringResource(R.string.settings_reminders_switch)) },
        supportingContent = { Text(stringResource(R.string.settings_reminders_switch_summary)) },
        trailingContent = { Switch(checked = state.remindersEnabled, onCheckedChange = null) },
        modifier =
          Modifier.toggleable(value = state.remindersEnabled, role = Role.Switch, onValueChange = onRemindersToggle),
      )

      if (state.remindersBlocked) {
        BlockedWarningCard(
          state = state,
          onAllowNotifications = onAllowNotifications,
          onOpenNotificationSettings = onOpenNotificationSettings,
        )
      }

      Text(
        text = stringResource(R.string.settings_intervals_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
      )
      ReminderThreshold.entries.forEach { threshold ->
        ThresholdRow(
          threshold = threshold,
          checked = threshold in state.thresholds,
          enabled = state.remindersEnabled,
          onToggle = { onThresholdToggle(threshold, it) },
        )
      }
      when {
        !state.remindersEnabled ->
          ThresholdHint(
            text = stringResource(R.string.settings_intervals_disabled_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        state.thresholds.isEmpty() ->
          ThresholdHint(
            text = stringResource(R.string.settings_intervals_none),
            color = ExpirySnapTheme.extendedColors.warning,
          )
      }

      HorizontalDivider(Modifier.padding(top = 16.dp))

      SectionHeader(stringResource(R.string.settings_section_notifications))
      PermissionStatus(access = state.access)
      // When reminders are blocked, the warning card above already offers the fix.
      if (state.access != NotificationAccess.ALLOWED && !state.remindersBlocked) {
        Row(Modifier.padding(horizontal = 16.dp)) {
          FixAccessButton(
            state = state,
            onAllowNotifications = onAllowNotifications,
            onOpenNotificationSettings = onOpenNotificationSettings,
          )
        }
      }
      OutlinedButton(
        onClick = onSendTest,
        enabled = state.canSendTest,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().heightIn(min = 48.dp),
      ) {
        Text(stringResource(R.string.settings_test_button))
      }
      if (!state.canSendTest) {
        Text(
          text = stringResource(R.string.settings_test_unavailable),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 16.dp),
        )
      }

      Row(Modifier.padding(16.dp)) {
        Icon(
          Icons.Outlined.Info,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
          text = stringResource(R.string.settings_reminders_note),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun SectionHeader(text: String, modifier: Modifier = Modifier) {
  Text(
    text = text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
  )
}

/** Shown while reminders are on but Android won't display them. */
@Composable
private fun BlockedWarningCard(
  state: SettingsUiState,
  onAllowNotifications: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
) {
  val colors = ExpirySnapTheme.extendedColors
  Surface(
    color = colors.warningContainer,
    contentColor = colors.onWarningContainer,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
  ) {
    Column(Modifier.padding(16.dp)) {
      Row {
        Icon(Icons.Outlined.Warning, contentDescription = null)
        Spacer(Modifier.width(12.dp))
        Text(
          text = stringResource(blockedMessageRes(state.access)),
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.weight(1f),
        )
      }
      FixAccessButton(
        state = state,
        onAllowNotifications = onAllowNotifications,
        onOpenNotificationSettings = onOpenNotificationSettings,
        colors = ButtonDefaults.textButtonColors(contentColor = colors.onWarningContainer),
        modifier = Modifier.align(Alignment.End),
      )
    }
  }
}

/**
 * "Allow notifications" while Android's prompt can still appear, otherwise "Open notification
 * settings".
 */
@Composable
private fun FixAccessButton(
  state: SettingsUiState,
  onAllowNotifications: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
  modifier: Modifier = Modifier,
  colors: ButtonColors = ButtonDefaults.textButtonColors(),
) {
  if (state.permissionAction == PermissionAction.REQUEST) {
    TextButton(onClick = onAllowNotifications, colors = colors, modifier = modifier) {
      Text(stringResource(R.string.settings_action_allow))
    }
  } else {
    TextButton(onClick = onOpenNotificationSettings, colors = colors, modifier = modifier) {
      Text(stringResource(R.string.settings_action_open_settings))
    }
  }
}

@Composable
private fun ThresholdRow(threshold: ReminderThreshold, checked: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .heightIn(min = 48.dp)
        .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onToggle)
        .padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    Spacer(Modifier.width(16.dp))
    Text(
      text = stringResource(threshold.labelRes()),
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurface.let { if (enabled) it else it.copy(alpha = 0.38f) },
    )
  }
}

@Composable
private fun ThresholdHint(text: String, color: Color) {
  Text(
    text = text,
    style = MaterialTheme.typography.bodySmall,
    color = color,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
  )
}

@Composable
private fun PermissionStatus(access: NotificationAccess) {
  ListItem(
    leadingContent = {
      if (access == NotificationAccess.ALLOWED) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
      } else {
        Icon(Icons.Outlined.Warning, contentDescription = null, tint = ExpirySnapTheme.extendedColors.warning)
      }
    },
    headlineContent = { Text(stringResource(R.string.settings_permission_title)) },
    supportingContent = { Text(stringResource(permissionStatusRes(access))) },
    modifier = Modifier.semantics(mergeDescendants = true) {},
  )
}

@StringRes
private fun ReminderThreshold.labelRes(): Int =
  when (this) {
    ReminderThreshold.SEVEN_DAYS -> R.string.settings_interval_seven_days
    ReminderThreshold.THREE_DAYS -> R.string.settings_interval_three_days
    ReminderThreshold.ONE_DAY -> R.string.settings_interval_one_day
    ReminderThreshold.ON_DATE -> R.string.settings_interval_on_date
  }

@StringRes
private fun blockedMessageRes(access: NotificationAccess): Int =
  when (access) {
    // The card is never shown for ALLOWED.
    NotificationAccess.ALLOWED,
    NotificationAccess.PERMISSION_DENIED -> R.string.settings_blocked_permission
    NotificationAccess.APP_BLOCKED -> R.string.settings_blocked_app
    NotificationAccess.CHANNEL_BLOCKED -> R.string.settings_blocked_channel
  }

@StringRes
private fun permissionStatusRes(access: NotificationAccess): Int =
  when (access) {
    NotificationAccess.ALLOWED -> R.string.settings_permission_allowed
    NotificationAccess.PERMISSION_DENIED -> R.string.settings_permission_not_allowed
    NotificationAccess.APP_BLOCKED -> R.string.settings_permission_app_blocked
    NotificationAccess.CHANNEL_BLOCKED -> R.string.settings_permission_channel_blocked
  }

// region Previews

private val RemindersOffPreviewState =
  SettingsUiState(
    isLoading = false,
    remindersEnabled = false,
    access = NotificationAccess.PERMISSION_DENIED,
    permissionAction = PermissionAction.REQUEST,
  )

private val RemindersOnPreviewState =
  SettingsUiState(isLoading = false, remindersEnabled = true, access = NotificationAccess.ALLOWED)

private val RemindersBlockedPreviewState =
  SettingsUiState(
    isLoading = false,
    remindersEnabled = true,
    access = NotificationAccess.PERMISSION_DENIED,
    permissionAction = PermissionAction.OPEN_SETTINGS,
  )

@Composable
private fun PreviewSettings(state: SettingsUiState, darkTheme: Boolean) {
  ExpirySnapTheme(darkTheme = darkTheme) {
    SettingsScreen(
      state = state,
      snackbarHostState = remember { SnackbarHostState() },
      onBack = {},
      onRemindersToggle = {},
      onThresholdToggle = { _, _ -> },
      onAllowNotifications = {},
      onOpenNotificationSettings = {},
      onSendTest = {},
    )
  }
}

@Preview(name = "Reminders off, light", showBackground = true)
@Composable
private fun RemindersOffLightPreview() = PreviewSettings(RemindersOffPreviewState, darkTheme = false)

@Preview(name = "Reminders off, dark", showBackground = true)
@Composable
private fun RemindersOffDarkPreview() = PreviewSettings(RemindersOffPreviewState, darkTheme = true)

@Preview(name = "Reminders on, light", showBackground = true)
@Composable
private fun RemindersOnLightPreview() = PreviewSettings(RemindersOnPreviewState, darkTheme = false)

@Preview(name = "Reminders on, dark", showBackground = true)
@Composable
private fun RemindersOnDarkPreview() = PreviewSettings(RemindersOnPreviewState, darkTheme = true)

@Preview(name = "Reminders blocked, light", showBackground = true)
@Composable
private fun RemindersBlockedLightPreview() = PreviewSettings(RemindersBlockedPreviewState, darkTheme = false)

@Preview(name = "Reminders blocked, dark", showBackground = true)
@Composable
private fun RemindersBlockedDarkPreview() = PreviewSettings(RemindersBlockedPreviewState, darkTheme = true)

// endregion
