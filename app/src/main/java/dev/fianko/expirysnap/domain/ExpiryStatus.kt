package dev.fianko.expirysnap.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Items expiring within this many days (inclusive) are "expiring soon". */
const val EXPIRING_SOON_DAYS = 3

/** How close an item's date is, relative to today. */
enum class ExpiryStatus {
  EXPIRED,
  EXPIRES_TODAY,
  EXPIRING_SOON,
  FRESH,
}

/**
 * Whole calendar days from [today] until [date]. Negative once the date has passed.
 *
 * Computed on [LocalDate]s, so daylight-saving transitions and time-of-day never shift the result.
 */
fun daysRemaining(date: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, date)

fun expiryStatus(date: LocalDate, today: LocalDate): ExpiryStatus {
  val days = daysRemaining(date, today)
  return when {
    days < 0 -> ExpiryStatus.EXPIRED
    days == 0L -> ExpiryStatus.EXPIRES_TODAY
    days <= EXPIRING_SOON_DAYS -> ExpiryStatus.EXPIRING_SOON
    else -> ExpiryStatus.FRESH
  }
}

fun FoodItem.expiryStatus(today: LocalDate): ExpiryStatus = expiryStatus(date, today)

fun FoodItem.daysRemaining(today: LocalDate): Long = daysRemaining(date, today)
