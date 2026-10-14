package dev.fianko.expirysnap.data.reminder

import dev.fianko.expirysnap.data.local.ReminderEventDao
import dev.fianko.expirysnap.data.local.ReminderKey
import dev.fianko.expirysnap.domain.reminder.DueReminder
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Reminders one check has reserved for posting. Only that check can mark them posted or release them. */
class ReminderClaim(val token: String, val reminders: List<DueReminder>)

/**
 * Persistent record of reminders already sent, so each threshold fires at most once per item date
 * however often (or concurrently) checks run.
 *
 * A check [claim]s what it's about to post, posts, then [markPosted]s, or [release]s if posting was
 * blocked. A claim abandoned by a crash expires after [CLAIM_LEASE] and is retried by a later check.
 */
interface ReminderHistory {
  suspend fun claim(due: List<DueReminder>, now: Instant): ReminderClaim

  suspend fun markPosted(claim: ReminderClaim, now: Instant)

  suspend fun release(claim: ReminderClaim)

  /** Forgets reminders for deleted items, for dates well in the past, and expired claims. */
  suspend fun prune(today: LocalDate, now: Instant)

  companion object {
    /** Longer than WorkManager's 10-minute limit for one worker run. */
    val CLAIM_LEASE: Duration = Duration.ofMinutes(15)

    /**
     * Days a passed date's history is kept. Crossing time zones westward can move "today" back a
     * day; keeping a little history stops a reminder from being re-sent after such a trip.
     */
    const val PASSED_DATE_GRACE_DAYS = 2L
  }
}

class RoomReminderHistory(
  private val dao: ReminderEventDao,
  private val newToken: () -> String = { UUID.randomUUID().toString() },
) : ReminderHistory {
  override suspend fun claim(due: List<DueReminder>, now: Instant): ReminderClaim {
    val token = newToken()
    val byKey = due.associateBy { ReminderKey(it.item.id, it.item.date.toEpochDay(), it.threshold.daysBefore) }
    val claimed = dao.claim(byKey.keys.toList(), token, now.toEpochMilli(), leaseStart(now))
    return ReminderClaim(token, claimed.map { byKey.getValue(it) })
  }

  override suspend fun markPosted(claim: ReminderClaim, now: Instant) {
    dao.markPosted(claim.token, now.toEpochMilli())
  }

  override suspend fun release(claim: ReminderClaim) {
    dao.release(claim.token)
  }

  override suspend fun prune(today: LocalDate, now: Instant) {
    dao.prune(today.minusDays(ReminderHistory.PASSED_DATE_GRACE_DAYS).toEpochDay(), leaseStart(now))
  }

  private fun leaseStart(now: Instant): Long = now.minus(ReminderHistory.CLAIM_LEASE).toEpochMilli()
}
