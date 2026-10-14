package dev.fianko.expirysnap.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * One reminder for an item's date at one threshold.
 *
 * A row is [STATE_CLAIMED] while a reminder check is posting it, and [STATE_POSTED] once the
 * notification was handed to Android. Keying by the date the reminder was about means editing an
 * item's date starts afresh, while each threshold still fires at most once for a given date.
 *
 * There is deliberately no foreign key to `food_items`: deleting an item leaves its rows to be
 * pruned later, so undoing a delete doesn't re-send reminders the user already received.
 */
@Entity(tableName = "reminder_events", primaryKeys = ["item_id", "date_epoch_day", "threshold_days"])
data class ReminderEventEntity(
  @ColumnInfo(name = "item_id") val itemId: Long,
  @ColumnInfo(name = "date_epoch_day") val dateEpochDay: Long,
  @ColumnInfo(name = "threshold_days") val thresholdDays: Int,
  val state: String,
  /** Identifies the check that wrote the row, so it only ever finalizes or releases its own claims. */
  @ColumnInfo(name = "claim_token") val claimToken: String,
  @ColumnInfo(name = "updated_at") val updatedAtMillis: Long,
) {
  companion object {
    // Literal values are repeated in ReminderEventDao's SQL.
    const val STATE_CLAIMED = "CLAIMED"
    const val STATE_POSTED = "POSTED"
  }
}

/** A reminder a check wants to post: [itemId]'s date [dateEpochDay] at [thresholdDays]. */
data class ReminderKey(val itemId: Long, val dateEpochDay: Long, val thresholdDays: Int)
