package dev.fianko.expirysnap.domain

import java.time.Instant
import java.time.LocalDate

/** The kind of date printed on a package. Best-before is a quality date, not a safety date. */
enum class DateType {
  EXPIRY,
  USE_BY,
  BEST_BEFORE,
}

/** Lifecycle of a tracked item. "Expired" is derived from the date, not stored. */
enum class ItemStatus {
  ACTIVE,
  CONSUMED,
  DISCARDED,
}

/**
 * A tracked food item.
 *
 * [date] is a local calendar date with no time or zone, so it reads the same wherever the device
 * is. [createdAt] and [updatedAt] are instants used only for ordering.
 */
data class FoodItem(
  val id: Long = 0,
  val name: String,
  val date: LocalDate,
  val dateType: DateType,
  val status: ItemStatus = ItemStatus.ACTIVE,
  val createdAt: Instant,
  val updatedAt: Instant = createdAt,
)
