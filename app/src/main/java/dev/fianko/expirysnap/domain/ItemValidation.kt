package dev.fianko.expirysnap.domain

import java.time.LocalDate

const val MAX_NAME_LENGTH = 60

/** Dates further than this from today are treated as entry mistakes. */
const val MAX_YEARS_FROM_TODAY = 20L

enum class NameError {
  BLANK,
  TOO_LONG,
}

enum class DateError {
  MISSING,
  OUT_OF_RANGE,
}

data class ItemValidation(val nameError: NameError?, val dateError: DateError?) {
  val isValid: Boolean
    get() = nameError == null && dateError == null
}

/** Trims surrounding whitespace and collapses internal runs of whitespace. */
fun normalizeItemName(raw: String): String = raw.trim().replace(Regex("\\s+"), " ")

fun validateItem(rawName: String, date: LocalDate?, today: LocalDate): ItemValidation {
  val name = normalizeItemName(rawName)
  val nameError =
    when {
      name.isEmpty() -> NameError.BLANK
      name.length > MAX_NAME_LENGTH -> NameError.TOO_LONG
      else -> null
    }
  val dateError =
    when {
      date == null -> DateError.MISSING
      date.isBefore(today.minusYears(MAX_YEARS_FROM_TODAY)) ||
        date.isAfter(today.plusYears(MAX_YEARS_FROM_TODAY)) -> DateError.OUT_OF_RANGE
      else -> null
    }
  return ItemValidation(nameError, dateError)
}
