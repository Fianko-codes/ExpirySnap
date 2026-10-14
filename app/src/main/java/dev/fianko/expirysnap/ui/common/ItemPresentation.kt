package dev.fianko.expirysnap.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.ExpiryStatus
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.daysRemaining
import dev.fianko.expirysnap.domain.expiryStatus
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs

/** Visual urgency of an item, independent of color so it can also be conveyed with text and icons. */
enum class StatusTone {
  /** Past a use-by or expiry date. */
  CRITICAL,
  /** Due soon, or past a best-before (quality) date. */
  WARNING,
  OK,
  /** Consumed or discarded; no longer time-sensitive. */
  NEUTRAL,
}

fun statusTone(item: FoodItem, today: LocalDate): StatusTone {
  if (item.status != ItemStatus.ACTIVE) return StatusTone.NEUTRAL
  return when (item.expiryStatus(today)) {
    ExpiryStatus.EXPIRED -> if (item.dateType == DateType.BEST_BEFORE) StatusTone.WARNING else StatusTone.CRITICAL
    ExpiryStatus.EXPIRES_TODAY,
    ExpiryStatus.EXPIRING_SOON -> StatusTone.WARNING
    ExpiryStatus.FRESH -> StatusTone.OK
  }
}

/** Foreground color for status text and indicators on a surface. */
@Composable
@ReadOnlyComposable
fun StatusTone.color(): Color =
  when (this) {
    StatusTone.CRITICAL -> MaterialTheme.colorScheme.error
    StatusTone.WARNING -> ExpirySnapTheme.extendedColors.warning
    StatusTone.OK -> MaterialTheme.colorScheme.primary
    StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
  }

@Composable
@ReadOnlyComposable
fun DateType.label(): String =
  stringResource(
    when (this) {
      DateType.EXPIRY -> R.string.date_type_expiry
      DateType.USE_BY -> R.string.date_type_use_by
      DateType.BEST_BEFORE -> R.string.date_type_best_before
    }
  )

/**
 * Short relative description, e.g. "Expires today", "3 days left", "Expired 2 days ago",
 * "2 days past" (best-before). Best-before dates never say "expired".
 */
@Composable
@ReadOnlyComposable
fun relativeDateText(item: FoodItem, today: LocalDate): String {
  val days = item.daysRemaining(today)
  val bestBefore = item.dateType == DateType.BEST_BEFORE
  return when {
    item.status == ItemStatus.CONSUMED -> stringResource(R.string.status_consumed)
    item.status == ItemStatus.DISCARDED -> stringResource(R.string.status_discarded)
    days < 0 -> {
      val ago = abs(days).toIntSafe()
      if (bestBefore) pluralStringResource(R.plurals.past_best_before_days_ago, ago, ago)
      else pluralStringResource(R.plurals.expired_days_ago, ago, ago)
    }
    days == 0L -> stringResource(if (bestBefore) R.string.best_before_today else R.string.expires_today)
    else -> days.toIntSafe().let { pluralStringResource(R.plurals.days_left, it, it) }
  }
}

/** Locale-aware medium date, e.g. "18 Oct 2026" or "Oct 18, 2026". */
@Composable
@ReadOnlyComposable
fun formatDate(date: LocalDate): String {
  val locale = LocalConfiguration.current.locales[0]
  return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)
}

private fun Long.toIntSafe(): Int = coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
