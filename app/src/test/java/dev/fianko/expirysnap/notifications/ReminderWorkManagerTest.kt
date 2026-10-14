package dev.fianko.expirysnap.notifications

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import dev.fianko.expirysnap.data.reminder.RoomReminderHistory
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.testing.FakeReminderNotifier
import dev.fianko.expirysnap.testing.FakeReminderSettingsRepository
import dev.fianko.expirysnap.testing.MutableClock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The worker and its WorkManager schedule, run with WorkManager's test utilities. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReminderWorkManagerTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val today: LocalDate = LocalDate.of(2026, 10, 14)
  private val clock = MutableClock(Instant.parse("2026-10-14T09:00:00Z"), ZoneOffset.UTC)
  private val settings = FakeReminderSettingsRepository(ReminderSettings(enabled = true))
  private val notifier = FakeReminderNotifier()

  private lateinit var database: ExpirySnapDatabase
  private lateinit var check: ReminderCheck
  private lateinit var workManager: WorkManager
  private val scheduler by lazy { WorkManagerReminderScheduler(context) }

  private val factory =
    object : WorkerFactory() {
      override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
        if (workerClassName == ReminderWorker::class.java.name) ReminderWorker(appContext, workerParameters, check) else null
    }

  @Before
  fun setUp() {
    database = Room.inMemoryDatabaseBuilder(context, ExpirySnapDatabase::class.java).build()
    check = ReminderCheck(settings, OfflineFoodItemRepository(database.foodItemDao()), RoomReminderHistory(database.reminderEventDao()), notifier, clock.provider())
    val config =
      Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).setExecutor(SynchronousExecutor()).setWorkerFactory(factory).build()
    WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    workManager = WorkManager.getInstance(context)
  }

  @After
  fun tearDown() {
    WorkManagerTestInitHelper.closeWorkDatabase()
    database.close()
  }

  private fun saveItem(id: Long, daysAway: Long, status: ItemStatus = ItemStatus.ACTIVE) = runBlocking {
    database.foodItemDao().insert(
      dev.fianko.expirysnap.data.local.FoodItemEntity(
        id = id,
        name = "Item $id",
        dateEpochDay = today.plusDays(daysAway).toEpochDay(),
        dateType = DateType.USE_BY.name,
        status = status.name,
        createdAtMillis = 0,
        updatedAtMillis = 0,
      )
    )
  }

  private fun uniqueWork(): List<WorkInfo> = workManager.getWorkInfosForUniqueWork(WorkManagerReminderScheduler.WORK_NAME).get()

  private fun checkNowWork(): List<WorkInfo> =
    workManager.getWorkInfosForUniqueWork(WorkManagerReminderScheduler.CHECK_NOW_WORK_NAME).get()

  private fun awaitUntil(message: () -> String, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 5_000
    while (!condition()) {
      check(System.currentTimeMillis() < deadline, message)
      Thread.sleep(10)
    }
  }

  /**
   * Waits until [count] background checks have run in total and none is still running. Work starts
   * asynchronously after it's enqueued (a periodic request's first period starts straight away), so
   * tests wait for evidence of a run: an enabled check ensures the notification channel from inside
   * the worker, after WorkManager has marked it running.
   */
  private fun awaitChecks(count: Int) {
    awaitUntil({ "expected $count reminder checks, saw ${notifier.channelEnsured}" }) { notifier.channelEnsured >= count }
    awaitUntil({ "reminder work still running" }) { (uniqueWork() + checkNowWork()).none { it.state == WorkInfo.State.RUNNING } }
  }

  private fun worker(attempt: Int = 0): ReminderWorker =
    TestListenableWorkerBuilder<ReminderWorker>(context).setWorkerFactory(factory).setRunAttemptCount(attempt).build()

  @Test
  fun worker_postsDueReminderAndSucceeds() = runBlocking {
    saveItem(1, 1)
    assertEquals(ListenableWorker.Result.success(), worker().doWork())
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun worker_runRepeatedly_doesNotDuplicate() = runBlocking {
    saveItem(1, 1)
    repeat(3) { assertEquals(ListenableWorker.Result.success(), worker().doWork()) }
    assertEquals(1, notifier.posted.size)
  }

  @Test
  fun worker_withRemindersDisabled_succeedsWithoutPosting() = runBlocking {
    settings.set(ReminderSettings(enabled = false))
    saveItem(1, 1)
    assertEquals(ListenableWorker.Result.success(), worker().doWork())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun worker_consumedItem_producesNoReminder() = runBlocking {
    saveItem(1, 1, status = ItemStatus.CONSUMED)
    assertEquals(ListenableWorker.Result.success(), worker().doWork())
    assertTrue(notifier.posted.isEmpty())
  }

  @Test
  fun worker_blockedNotifications_succeedsAndRecordsNothing() = runBlocking {
    saveItem(1, 1)
    notifier.access = NotificationAccess.PERMISSION_DENIED
    assertEquals(ListenableWorker.Result.success(), worker().doWork())
    assertTrue(database.reminderEventDao().getAll().isEmpty())
  }

  @Test
  fun worker_storageFailure_retriesThenGivesUpUntilNextPeriod() = runBlocking {
    settings.failReads = true
    assertEquals(ListenableWorker.Result.retry(), worker(attempt = 0).doWork())
    assertEquals(ListenableWorker.Result.retry(), worker(attempt = 1).doWork())
    assertEquals(ListenableWorker.Result.failure(), worker(attempt = 2).doWork())
  }

  @Test
  fun schedule_enqueuesOneUniquePeriodicCheckEveryTwelveHours() {
    scheduler.schedule()
    awaitChecks(1)
    val work = uniqueWork().single()
    assertEquals(WorkInfo.State.ENQUEUED, work.state)
    assertEquals(WorkManagerReminderScheduler.CHECK_INTERVAL.toMillis(), work.periodicityInfo?.repeatIntervalMillis)
  }

  @Test
  fun repeatedScheduling_keepsTheExistingWork() {
    scheduler.schedule()
    awaitChecks(1)
    val first = uniqueWork().single().id
    // WorkManager applies operations in order, so this read sees the repeated requests.
    repeat(3) { scheduler.schedule() }
    assertEquals(listOf(first), uniqueWork().map { it.id })
  }

  @Test
  fun disabling_cancelsAndReEnabling_restoresTheSchedule() {
    scheduler.schedule()
    awaitChecks(1)
    scheduler.cancel()
    assertTrue(uniqueWork().all { it.state == WorkInfo.State.CANCELLED })

    scheduler.schedule()
    awaitChecks(2)
    assertEquals(1, uniqueWork().count { it.state == WorkInfo.State.ENQUEUED })
  }

  @Test
  fun checkNow_runsOneExtraCheck_andCancelStopsItToo() {
    saveItem(1, 1)
    scheduler.checkNow()
    awaitChecks(1)
    awaitUntil({ "extra check not finished: ${checkNowWork()}" }) { checkNowWork().isNotEmpty() && checkNowWork().all { it.state.isFinished } }
    assertEquals(WorkInfo.State.SUCCEEDED, checkNowWork().single().state)
    assertEquals(1, notifier.posted.size)
    // The periodic schedule is untouched.
    assertTrue(uniqueWork().isEmpty())

    // A periodic check after the extra one never duplicates the reminder.
    scheduler.schedule()
    awaitChecks(2)
    assertEquals(1, notifier.posted.size)

    scheduler.cancel()
    assertTrue(uniqueWork().all { it.state == WorkInfo.State.CANCELLED })
  }

  @Test
  fun syncOnLaunch_matchesSavedPreference() = runBlocking {
    settings.set(ReminderSettings(enabled = true))
    scheduler.syncWith(settings)
    awaitChecks(1)
    assertEquals(WorkInfo.State.ENQUEUED, uniqueWork().single().state)

    settings.set(ReminderSettings(enabled = false))
    scheduler.syncWith(settings)
    assertTrue(uniqueWork().all { it.state == WorkInfo.State.CANCELLED })
  }

  @Test
  fun scheduledWork_checksOnEnablingAndThenEachPeriod() {
    saveItem(1, 1)
    // The first period runs straight away, so enabling reminders checks without waiting 12 hours.
    scheduler.schedule()
    awaitChecks(1)
    assertEquals(1, notifier.posted.size)

    // Later periods find nothing new to send.
    val id = uniqueWork().single().id
    val driver = WorkManagerTestInitHelper.getTestDriver(context)!!
    driver.setPeriodDelayMet(id)
    awaitChecks(2)
    driver.setPeriodDelayMet(id)
    awaitChecks(3)
    assertEquals(1, notifier.posted.size)
    assertEquals(WorkInfo.State.ENQUEUED, uniqueWork().single().state)

    // A new item due later is picked up by a later period.
    saveItem(2, 3)
    driver.setPeriodDelayMet(id)
    awaitChecks(4)
    assertEquals(2, notifier.posted.size)
  }
}
