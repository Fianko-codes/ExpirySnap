package dev.fianko.expirysnap.testing

import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.PostResult
import dev.fianko.expirysnap.notifications.ReminderNotifier
import dev.fianko.expirysnap.notifications.ReminderScheduler
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeReminderSettingsRepository(initial: ReminderSettings = ReminderSettings()) : ReminderSettingsRepository {
  private val state = MutableStateFlow(initial)
  private val promptShown = MutableStateFlow(false)

  var failReads = false
  var failWrites = false

  val current: ReminderSettings
    get() = state.value

  val promptShownValue: Boolean
    get() = promptShown.value

  override val settings: Flow<ReminderSettings> =
    flow {
      if (failReads) throw IOException("settings unreadable")
      state.collect { emit(it) }
    }

  override val notificationPromptShown: Flow<Boolean> = promptShown.map { it }

  override suspend fun setEnabled(enabled: Boolean) {
    checkWritable()
    state.update { it.copy(enabled = enabled) }
  }

  override suspend fun setThresholdEnabled(threshold: ReminderThreshold, enabled: Boolean) {
    checkWritable()
    state.update { it.copy(thresholds = if (enabled) it.thresholds + threshold else it.thresholds - threshold) }
  }

  override suspend fun markNotificationPromptShown() {
    checkWritable()
    promptShown.value = true
  }

  fun set(settings: ReminderSettings) {
    state.value = settings
  }

  private fun checkWritable() {
    if (failWrites) throw IOException("settings unwritable")
  }
}

/** Records what would have been shown. [access] decides whether posting succeeds. */
class FakeReminderNotifier(@Volatile var access: NotificationAccess = NotificationAccess.ALLOWED) : ReminderNotifier {
  // Workers call the notifier on background threads while tests read from the test thread.
  val posted: MutableList<ReminderMessage> = Collections.synchronizedList(mutableListOf())
  var testPosts = 0
  private val channelEnsuredCount = AtomicInteger()
  val channelEnsured: Int
    get() = channelEnsuredCount.get()
  /** Simulates permission being revoked between the access check and posting. */
  var blockNextPost = false
  var failNextPost: RuntimeException? = null

  override fun ensureChannel() {
    channelEnsuredCount.incrementAndGet()
  }

  override fun access(): NotificationAccess = access

  @Synchronized
  override fun post(message: ReminderMessage): PostResult {
    failNextPost?.let {
      failNextPost = null
      throw it
    }
    if (blockNextPost || access != NotificationAccess.ALLOWED) {
      blockNextPost = false
      return PostResult.BLOCKED
    }
    posted += message
    return PostResult.POSTED
  }

  override fun postTest(): PostResult {
    if (access != NotificationAccess.ALLOWED) return PostResult.BLOCKED
    testPosts++
    return PostResult.POSTED
  }
}

class FakeReminderScheduler : ReminderScheduler {
  var scheduled = false
    private set

  val calls = mutableListOf<String>()

  override fun schedule() {
    scheduled = true
    calls += "schedule"
  }

  override fun checkNow() {
    calls += "checkNow"
  }

  override fun cancel() {
    scheduled = false
    calls += "cancel"
  }
}

/** A clock tests can move forward or into another time zone. */
class MutableClock(var instant: Instant, var zoneId: ZoneId = ZoneOffset.UTC) {
  fun provider(): () -> Clock = { Clock.fixed(instant, zoneId) }
}
