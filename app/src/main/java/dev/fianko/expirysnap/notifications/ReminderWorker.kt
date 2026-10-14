package dev.fianko.expirysnap.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.fianko.expirysnap.ExpirySnapApplication
import kotlinx.coroutines.CancellationException

/** The periodic background reminder check. Runs offline; see [ReminderCheck]. */
class ReminderWorker(appContext: Context, params: WorkerParameters, private val check: ReminderCheck) :
  CoroutineWorker(appContext, params) {

  /** Used by WorkManager's default factory. */
  constructor(
    appContext: Context,
    params: WorkerParameters,
  ) : this(appContext, params, (appContext.applicationContext as ExpirySnapApplication).container.reminderCheck)

  override suspend fun doWork(): Result =
    try {
      // Logs counts and states only, never item names.
      Log.i(TAG, "Reminder check finished: ${check.run()}")
      Result.success()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      // Storage errors are usually transient. A periodic request that fails still runs next period.
      Log.w(TAG, "Reminder check failed (attempt ${runAttemptCount + 1})", e)
      if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
    }

  private companion object {
    const val TAG = "ReminderWorker"
    const val MAX_RETRIES = 2
  }
}
