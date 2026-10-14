package dev.fianko.expirysnap.notifications

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import java.time.Duration
import kotlinx.coroutines.flow.first

/** Starts and stops the periodic reminder check. */
interface ReminderScheduler {
  /** Schedules the check if it isn't already. Repeated calls keep the existing schedule. */
  fun schedule()

  /**
   * Runs one extra check soon, without changing the periodic schedule. Used when notifications
   * become allowed, since the scheduled check may have just run while they were still blocked.
   */
  fun checkNow()

  /** Stops the periodic check and any pending extra check. */
  fun cancel()
}

/**
 * Makes the background schedule match the saved preference. Scheduling keeps an existing schedule,
 * so calling this on every launch never adds duplicates; it also restores a lost schedule (for
 * example after app data was restored from a backup onto a new device).
 */
suspend fun ReminderScheduler.syncWith(settings: ReminderSettingsRepository) {
  if (settings.settings.first().enabled) schedule() else cancel()
}

/**
 * Schedules one unique periodic [ReminderWorker]. WorkManager keeps it across app restarts and
 * device reboots; the interval is approximate, since Android batches and defers background work to
 * save battery, and a force-stopped app runs nothing until it is opened again.
 */
class WorkManagerReminderScheduler(context: Context) : ReminderScheduler {
  private val context = context.applicationContext

  override fun schedule() {
    val request = PeriodicWorkRequestBuilder<ReminderWorker>(CHECK_INTERVAL).addTag(WORK_NAME).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
  }

  override fun checkNow() {
    // Replacing a pending extra check is safe: reminder history stops any reminder being sent twice.
    val request = OneTimeWorkRequestBuilder<ReminderWorker>().addTag(WORK_NAME).build()
    WorkManager.getInstance(context).enqueueUniqueWork(CHECK_NOW_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
  }

  override fun cancel() {
    WorkManager.getInstance(context).apply {
      cancelUniqueWork(WORK_NAME)
      cancelUniqueWork(CHECK_NOW_WORK_NAME)
    }
  }

  companion object {
    const val WORK_NAME = "expiry-reminder-check"
    const val CHECK_NOW_WORK_NAME = "expiry-reminder-check-now"
    val CHECK_INTERVAL: Duration = Duration.ofHours(12)
  }
}
