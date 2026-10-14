package dev.fianko.expirysnap.domain

import java.time.LocalDate
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class DateConversionsTest {

  private lateinit var savedZone: TimeZone

  @Before
  fun saveDefaultZone() {
    savedZone = TimeZone.getDefault()
  }

  @After
  fun restoreDefaultZone() {
    TimeZone.setDefault(savedZone)
  }

  @Test
  fun toDatePickerMillis_returnsUtcMidnightForModernDate() {
    assertEquals(1792281600000L, LocalDate.of(2026, 10, 18).toDatePickerMillis())
  }

  @Test
  fun toDatePickerMillis_isZeroAtEpoch() {
    assertEquals(0L, LocalDate.of(1970, 1, 1).toDatePickerMillis())
  }

  @Test
  fun toDatePickerMillis_handlesLeapDay() {
    assertEquals(1835395200000L, LocalDate.of(2028, 2, 29).toDatePickerMillis())
  }

  @Test
  fun datePickerMillisToLocalDate_mapsUtcMidnightToSameDate() {
    assertEquals(LocalDate.of(2026, 10, 18), datePickerMillisToLocalDate(1792281600000L))
  }

  @Test
  fun datePickerMillisToLocalDate_mapsNewYearMidnight() {
    assertEquals(LocalDate.of(2027, 1, 1), datePickerMillisToLocalDate(1798761600000L))
  }

  @Test
  fun roundTrip_isLosslessAcrossThreeYears() {
    val end = LocalDate.of(2028, 12, 31)
    var day = LocalDate.of(2026, 1, 1)
    while (!day.isAfter(end)) {
      assertEquals("round trip failed for $day", day, datePickerMillisToLocalDate(day.toDatePickerMillis()))
      day = day.plusDays(1)
    }
  }

  @Test
  fun conversions_areIndependentOfDefaultTimeZone() {
    val zoneIds =
      listOf("America/Los_Angeles", "Pacific/Kiritimati", "Pacific/Pago_Pago", "Asia/Kathmandu", "UTC")

    for (zoneId in zoneIds) {
      TimeZone.setDefault(TimeZone.getTimeZone(zoneId))

      assertEquals(
        "datePickerMillisToLocalDate in $zoneId",
        LocalDate.of(2026, 10, 18),
        datePickerMillisToLocalDate(1792281600000L),
      )
      assertEquals(
        "toDatePickerMillis in $zoneId",
        1792281600000L,
        LocalDate.of(2026, 10, 18).toDatePickerMillis(),
      )
    }
  }
}
