package dev.fianko.expirysnap.domain

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpiryStatusTest {

  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  @Test
  fun daysRemaining_isZeroForToday() {
    assertEquals(0L, daysRemaining(date = today, today))
  }

  @Test
  fun daysRemaining_isOneForTomorrow() {
    assertEquals(1L, daysRemaining(today.plusDays(1), today))
  }

  @Test
  fun daysRemaining_isNegativeOneForYesterday() {
    assertEquals(-1L, daysRemaining(today.minusDays(1), today))
  }

  @Test
  fun daysRemaining_crossesYearBoundary() {
    assertEquals(1L, daysRemaining(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31)))
  }

  @Test
  fun daysRemaining_countsLeapDayInLeapYear() {
    assertEquals(2L, daysRemaining(LocalDate.of(2028, 3, 1), LocalDate.of(2028, 2, 28)))
  }

  @Test
  fun daysRemaining_isUnaffectedByDaylightSavingTransitions() {
    assertEquals(2L, daysRemaining(LocalDate.of(2026, 3, 30), LocalDate.of(2026, 3, 28)))
    assertEquals(2L, daysRemaining(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 10, 31)))
  }

  @Test
  fun expiryStatus_isExpiredWellBeforeToday() {
    assertEquals(ExpiryStatus.EXPIRED, expiryStatus(today.plusDays(-400), today))
  }

  @Test
  fun expiryStatus_isExpiredForYesterday() {
    assertEquals(ExpiryStatus.EXPIRED, expiryStatus(today.plusDays(-1), today))
  }

  @Test
  fun expiryStatus_isExpiresTodayOnTheDay() {
    assertEquals(ExpiryStatus.EXPIRES_TODAY, expiryStatus(today.plusDays(0), today))
  }

  @Test
  fun expiryStatus_isExpiringSoonForTomorrow() {
    assertEquals(ExpiryStatus.EXPIRING_SOON, expiryStatus(today.plusDays(1), today))
  }

  @Test
  fun expiryStatus_isExpiringSoonAtThresholdInclusive() {
    assertEquals(
      ExpiryStatus.EXPIRING_SOON,
      expiryStatus(today.plusDays(EXPIRING_SOON_DAYS.toLong()), today),
    )
  }

  @Test
  fun expiryStatus_isFreshOneDayPastThreshold() {
    assertEquals(
      ExpiryStatus.FRESH,
      expiryStatus(today.plusDays(EXPIRING_SOON_DAYS + 1L), today),
    )
  }

  @Test
  fun expiryStatus_isFreshFarInTheFuture() {
    assertEquals(ExpiryStatus.FRESH, expiryStatus(today.plusDays(3650), today))
  }

  @Test
  fun foodItemExtensions_agreeWithTopLevelFunctions() {
    val item =
      FoodItem(
        name = "Milk",
        date = today.plusDays(2),
        dateType = DateType.USE_BY,
        createdAt = Instant.parse("2026-10-01T00:00:00Z"),
      )

    assertEquals(2L, item.daysRemaining(today))
    assertEquals(ExpiryStatus.EXPIRING_SOON, item.expiryStatus(today))
  }
}
