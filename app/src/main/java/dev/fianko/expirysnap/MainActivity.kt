package dev.fianko.expirysnap

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import dev.fianko.expirysnap.notifications.ReminderTarget
import dev.fianko.expirysnap.notifications.reminderTargetFrom
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  /** A tapped reminder notification waiting to be shown. */
  private var reminderTarget by mutableStateOf<ReminderTarget?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val container = (application as ExpirySnapApplication).container
    // A recreated activity already handled the intent that first opened it.
    if (savedInstanceState == null) {
      reminderTarget = reminderTargetFrom(intent)
      lifecycleScope.launch {
        try {
          container.syncReminderSchedule()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          // The app works without reminders; the schedule is synced again on the next launch.
          Log.w("MainActivity", "Couldn't sync the reminder schedule", e)
        }
      }
    }
    enableEdgeToEdge()
    setContent {
      ExpirySnapTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainNavigation(container, reminderTarget, onReminderTargetShown = { reminderTarget = null })
        }
      }
    }
  }

  /** A reminder tapped while the app is already open arrives here instead of starting a new copy. */
  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    reminderTargetFrom(intent)?.let { reminderTarget = it }
  }
}
