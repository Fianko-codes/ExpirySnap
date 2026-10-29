package dev.fianko.expirysnap.testing

import dev.fianko.expirysnap.data.reminder.PermissionRequestHistory
import dev.fianko.expirysnap.data.reminder.ReminderSettingsRepository
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import dev.fianko.expirysnap.notifications.AndroidReminderNotifier
import dev.fianko.expirysnap.notifications.NotificationAccess
import dev.fianko.expirysnap.notifications.PostResult
import dev.fianko.expirysnap.notifications.ReminderNotifier
import dev.fianko.expirysnap.notifications.ReminderScheduler
import dev.fianko.expirysnap.notifications.ShowingReminders
import dev.fianko.expirysnap.notifications.ShownReminder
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
import kotlinx.coroutines.flow.update

class FakeReminderSettingsRepository(initial: ReminderSettings = ReminderSettings()) : ReminderSettingsRepository {
  private val state = MutableStateFlow(initial)

  var failReads = false
  var failWrites = false

  val current: ReminderSettings
    get() = state.value

  override val settings: Flow<ReminderSettings> =
    flow {
      if (failReads) throw IOException("settings unreadable")
      state.collect { emit(it) }
    }

  override suspend fun setEnabled(enabled: Boolean) {
    checkWritable()
    state.update { it.copy(enabled = enabled) }
  }

  override suspend fun setThresholdEnabled(threshold: ReminderThreshold, enabled: Boolean) {
    checkWritable()
    state.update { it.copy(thresholds = if (enabled) it.thresholds + threshold else it.thresholds - threshold) }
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
    record(message)
    return PostResult.POSTED
  }

  override fun postTest(): PostResult {
    if (access != NotificationAccess.ALLOWED) return PostResult.BLOCKED
    testPosts++
    return PostResult.POSTED
  }

  /** What is showing, by the tag AndroidReminderNotifier would use. Updated by post, update and cancel. */
  private val shown = linkedMapOf<String, ReminderMessage>()
  /** Notifications from an older app version: tag to the item a single one was about. */
  private val legacy = linkedMapOf<String, Long?>()
  /** Rewrites made by [update], in order: each is the tag and the reminders it kept. */
  val updates: MutableList<Pair<String, List<DueReminder>>> = Collections.synchronizedList(mutableListOf())

  /** The message showing under [tag], or null. */
  @Synchronized fun showingMessage(tag: String): ReminderMessage? = shown[tag]

  @Synchronized fun showingTags(): Set<String> = shown.keys + legacy.keys

  /** Simulates a notification left by an older version, without readable contents. */
  @Synchronized fun showLegacy(tag: String, itemId: Long?) {
    legacy[tag] = itemId
  }

  @Synchronized
  private fun record(message: ReminderMessage) {
    when (message) {
      is ReminderMessage.Single -> shown[AndroidReminderNotifier.itemTag(message.reminder.item.id)] = message
      is ReminderMessage.Grouped -> {
        message.reminders.forEach { shown.remove(AndroidReminderNotifier.itemTag(it.item.id)) }
        shown[AndroidReminderNotifier.GROUP_TAG] = message
      }
    }
  }

  @Synchronized
  override fun showingReminders(): List<ShowingReminders> =
    shown.map { (tag, message) ->
      val reminders = if (message is ReminderMessage.Grouped) message.reminders else listOf((message as ReminderMessage.Single).reminder)
      ShowingReminders(tag, reminders.map { ShownReminder(it.item.id, it.item.date.toEpochDay(), it.threshold, it.daysRemaining) })
    } + legacy.map { (tag, itemId) -> ShowingReminders(tag, reminders = null, legacyItemId = itemId) }

  @Synchronized
  override fun update(showing: ShowingReminders, reminders: List<DueReminder>) {
    check(reminders.isNotEmpty()) { "update with nothing left should be a cancel" }
    updates += showing.tag to reminders
    shown[showing.tag] =
      if (showing.tag == AndroidReminderNotifier.GROUP_TAG) ReminderMessage.Grouped(reminders) else ReminderMessage.Single(reminders.single())
  }

  @Synchronized
  override fun cancel(showing: ShowingReminders) {
    shown.remove(showing.tag)
    legacy.remove(showing.tag)
  }
}

/** In-memory [PermissionRequestHistory]. */
class FakePermissionRequestHistory(initial: Int? = null) : PermissionRequestHistory {
  private val state = MutableStateFlow(initial)
  val value: Int?
    get() = state.value

  override val blockedOnSdk: Flow<Int?> = state

  override suspend fun recordBlocked(sdkInt: Int) {
    state.value = sdkInt
  }

  override suspend fun clear() {
    state.value = null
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
