package dev.fianko.expirysnap.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
abstract class ReminderEventDao {
  /**
   * Reserves each of [keys] that still needs sending, in one transaction, and returns the reserved
   * ones. A key is skipped when:
   * - its item no longer exists, is no longer active, or has a different date than when it was read;
   * - a reminder for the same item and date at this threshold or a closer one was posted, or is
   *   being posted under a claim newer than [leaseStartMillis]. Reminders only ever move closer to
   *   the date, so a later check never sends an older threshold after a newer one.
   *
   * Room runs transactions one at a time, so two checks racing for the same key can't both win.
   * An abandoned claim (older than the lease) is taken over rather than blocking the reminder.
   */
  @Transaction
  open suspend fun claim(keys: List<ReminderKey>, token: String, nowMillis: Long, leaseStartMillis: Long): List<ReminderKey> =
    keys.filter { key ->
      val claimable =
        isItemActiveWithDate(key.itemId, key.dateEpochDay) &&
          !isCovered(key.itemId, key.dateEpochDay, key.thresholdDays, leaseStartMillis)
      if (claimable) {
        upsert(
          ReminderEventEntity(
            itemId = key.itemId,
            dateEpochDay = key.dateEpochDay,
            thresholdDays = key.thresholdDays,
            state = ReminderEventEntity.STATE_CLAIMED,
            claimToken = token,
            updatedAtMillis = nowMillis,
          )
        )
      }
      claimable
    }

  // 'ACTIVE' is ItemStatus.ACTIVE.name, the stored form of the status.
  @Query("SELECT EXISTS(SELECT 1 FROM food_items WHERE id = :itemId AND status = 'ACTIVE' AND date_epoch_day = :dateEpochDay)")
  abstract suspend fun isItemActiveWithDate(itemId: Long, dateEpochDay: Long): Boolean

  @Query(
    """SELECT EXISTS(SELECT 1 FROM reminder_events
       WHERE item_id = :itemId AND date_epoch_day = :dateEpochDay AND threshold_days <= :thresholdDays
       AND (state = 'POSTED' OR updated_at > :leaseStartMillis))"""
  )
  abstract suspend fun isCovered(itemId: Long, dateEpochDay: Long, thresholdDays: Int, leaseStartMillis: Long): Boolean

  /** Replaces only abandoned claims in practice: [claim] checks coverage first. */
  @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsert(event: ReminderEventEntity)

  /** Marks the claims made under [token] as posted. Returns the number of reminders marked. */
  @Query("UPDATE reminder_events SET state = 'POSTED', updated_at = :nowMillis WHERE claim_token = :token AND state = 'CLAIMED'")
  abstract suspend fun markPosted(token: String, nowMillis: Long): Int

  /** Gives back the claims made under [token] so a later check can send them. */
  @Query("DELETE FROM reminder_events WHERE claim_token = :token AND state = 'CLAIMED'")
  abstract suspend fun release(token: String): Int

  /** Removes rows for deleted items, for dates before [minEpochDay], and claims older than the lease. */
  @Query(
    """DELETE FROM reminder_events
       WHERE date_epoch_day < :minEpochDay
       OR item_id NOT IN (SELECT id FROM food_items)
       OR (state = 'CLAIMED' AND updated_at <= :leaseStartMillis)"""
  )
  abstract suspend fun prune(minEpochDay: Long, leaseStartMillis: Long): Int

  @Query("SELECT * FROM reminder_events ORDER BY item_id, date_epoch_day, threshold_days")
  abstract suspend fun getAll(): List<ReminderEventEntity>
}
