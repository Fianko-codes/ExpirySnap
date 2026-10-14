package dev.fianko.expirysnap.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemValidationTest {
  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  @Test
  fun normalizeItemNameTrimsAndCollapsesSpaces() {
    assertEquals("Greek yogurt", normalizeItemName("  Greek   yogurt \n"))
  }

  @Test
  fun normalizeItemNameCollapsesTabs() {
    assertEquals("Oat milk", normalizeItemName("\tOat\t\tmilk"))
  }

  @Test
  fun normalizeItemNameReturnsEmptyForEmptyInput() {
    assertEquals("", normalizeItemName(""))
  }

  @Test
  fun blankNameIsRejected() {
    val result = validateItem("   ", today, today)
    assertEquals(NameError.BLANK, result.nameError)
    assertFalse(result.isValid)
  }

  @Test
  fun nameAtMaxLengthIsAccepted() {
    assertNull(validateItem("a".repeat(MAX_NAME_LENGTH), today, today).nameError)
  }

  @Test
  fun nameOverMaxLengthIsTooLong() {
    val result = validateItem("a".repeat(MAX_NAME_LENGTH + 1), today, today)
    assertEquals(NameError.TOO_LONG, result.nameError)
  }

  @Test
  fun surroundingSpacesDoNotCountTowardNameLength() {
    val result = validateItem("  " + "a".repeat(MAX_NAME_LENGTH) + "  ", today, today)
    assertTrue(result.isValid)
  }

  @Test
  fun missingDateIsRejected() {
    assertEquals(DateError.MISSING, validateItem("Milk", null, today).dateError)
  }

  @Test
  fun todayIsValid() {
    val result = validateItem("Milk", today, today)
    assertNull(result.dateError)
    assertTrue(result.isValid)
  }

  @Test
  fun pastDateIsValid() {
    val result = validateItem("Milk", today.minusDays(1), today)
    assertNull(result.dateError)
    assertTrue(result.isValid)
  }

  @Test
  fun tomorrowIsValid() {
    val result = validateItem("Milk", today.plusDays(1), today)
    assertNull(result.dateError)
    assertTrue(result.isValid)
  }

  @Test
  fun dateExactlyMaxYearsAheadIsValid() {
    val date = today.plusYears(MAX_YEARS_FROM_TODAY)
    assertNull(validateItem("Milk", date, today).dateError)
  }

  @Test
  fun dateOneDayBeyondMaxYearsAheadIsOutOfRange() {
    val date = today.plusYears(MAX_YEARS_FROM_TODAY).plusDays(1)
    assertEquals(DateError.OUT_OF_RANGE, validateItem("Milk", date, today).dateError)
  }

  @Test
  fun dateExactlyMaxYearsBehindIsValid() {
    val date = today.minusYears(MAX_YEARS_FROM_TODAY)
    assertNull(validateItem("Milk", date, today).dateError)
  }

  @Test
  fun dateOneDayBeyondMaxYearsBehindIsOutOfRange() {
    val date = today.minusYears(MAX_YEARS_FROM_TODAY).minusDays(1)
    assertEquals(DateError.OUT_OF_RANGE, validateItem("Milk", date, today).dateError)
  }

  @Test
  fun missingNameAndDateReportBothErrors() {
    val result = validateItem("", null, today)
    assertEquals(NameError.BLANK, result.nameError)
    assertEquals(DateError.MISSING, result.dateError)
    assertFalse(result.isValid)
  }
}
