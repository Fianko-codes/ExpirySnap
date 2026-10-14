package dev.fianko.expirysnap.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The Material 3 DatePicker represents a selected day as milliseconds at UTC midnight. Converting
 * through the device zone instead would shift the date by one day for users west of UTC, so these
 * conversions always use UTC.
 */
fun LocalDate.toDatePickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun datePickerMillisToLocalDate(millis: Long): LocalDate =
  Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
