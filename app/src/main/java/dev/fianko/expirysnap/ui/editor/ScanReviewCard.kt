package dev.fianko.expirysnap.ui.editor

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.scan.Confidence
import dev.fianko.expirysnap.domain.scan.DateCandidate
import dev.fianko.expirysnap.domain.scan.DateLabel
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.scan.LabelPlacement
import dev.fianko.expirysnap.domain.scan.OrderSource
import dev.fianko.expirysnap.domain.scan.RejectReason
import dev.fianko.expirysnap.domain.scan.RejectedDate
import dev.fianko.expirysnap.domain.scan.ScannedDate
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import dev.fianko.expirysnap.ui.common.formatDate
import dev.fianko.expirysnap.ui.common.label
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Date

/**
 * Explains what a camera scan found so the user can confirm or correct it before saving.
 *
 * The notes describe how reliably the date was *read*; they never say whether the food is safe.
 * Manufacture/packing and impossible dates are listed as ignored and are deliberately not
 * selectable.
 */
@Composable
internal fun ScanReviewCard(
  review: ScanReview,
  currentDate: LocalDate?,
  @Suppress("UNUSED_PARAMETER") today: LocalDate,
  enabled: Boolean,
  onCandidateSelected: (Int) -> Unit,
  onDateChosen: (LocalDate) -> Unit,
  onRescan: () -> Unit,
  modifier: Modifier = Modifier,
) {
  // `today` is accepted for relative hints; a past date is already flagged by the date field below,
  // so it is not repeated here.
  val result = review.result
  val selected = review.selected

  OutlinedCard(modifier = modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
      Header(enabled = enabled, onRescan = onRescan)

      if (selected != null) {
        Spacer(Modifier.height(8.dp))
        SelectedSummary(selected)
        Spacer(Modifier.height(12.dp))
        ConfidenceNotes(selected)
        when (val value = selected.value) {
          is ScannedDate.Ambiguous -> {
            Spacer(Modifier.height(4.dp))
            OptionGroup(
              options =
                listOf(
                  value.dayFirst to stringResource(R.string.scan_review_option_day_first, formatDate(value.dayFirst)),
                  value.monthFirst to
                    stringResource(R.string.scan_review_option_month_first, formatDate(value.monthFirst)),
                ),
              currentDate = currentDate,
              enabled = enabled,
              onDateChosen = onDateChosen,
            )
          }
          is ScannedDate.MonthOnly -> {
            val start = value.month.atDay(1)
            val end = value.month.atEndOfMonth()
            Spacer(Modifier.height(4.dp))
            OptionGroup(
              options =
                listOf(
                  start to stringResource(R.string.scan_review_option_start_of_month, formatDate(start)),
                  end to stringResource(R.string.scan_review_option_end_of_month, formatDate(end)),
                ),
              currentDate = currentDate,
              enabled = enabled,
              onDateChosen = onDateChosen,
            )
            Text(
              text = stringResource(R.string.scan_review_month_only_hint),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          is ScannedDate.Exact -> Unit
        }
      }

      if (result.candidates.size > 1) {
        SectionDivider()
        SectionTitle(stringResource(R.string.scan_review_other_dates))
        Column(Modifier.selectableGroup()) {
          result.candidates.forEachIndexed { index, candidate ->
            RadioRow(
              selected = index == review.selectedIndex,
              enabled = enabled,
              onClick = { onCandidateSelected(index) },
            ) {
              Column {
                Text(
                  text = candidateSummary(candidate),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = labelName(candidate.label),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }

      if (result.productionDates.isNotEmpty() || result.rejected.isNotEmpty()) {
        SectionDivider()
        IgnoredDates(productionDates = result.productionDates, rejected = result.rejected)
      }

      if (result.recognizedText.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        RecognizedText(result.recognizedText)
      }
    }
  }
}

@Composable
private fun Header(enabled: Boolean, onRescan: () -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(
      painter = painterResource(R.drawable.ic_photo_camera),
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(20.dp),
    )
    Spacer(Modifier.width(8.dp))
    Text(
      text = stringResource(R.string.scan_review_header),
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f).semantics { heading() },
    )
    TextButton(onClick = onRescan, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
      Icon(
        painter = painterResource(R.drawable.ic_photo_camera),
        contentDescription = null,
        modifier = Modifier.size(ButtonDefaults.IconSize),
      )
      Spacer(Modifier.size(ButtonDefaults.IconSpacing))
      Text(stringResource(R.string.scan_review_rescan))
    }
  }
}

@Composable
private fun SelectedSummary(candidate: DateCandidate) {
  Text(
    text = labelName(candidate.label),
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  Text(
    text =
      when (val value = candidate.value) {
        is ScannedDate.Exact -> formatDate(value.date)
        is ScannedDate.Ambiguous -> stringResource(R.string.scan_review_check_date)
        is ScannedDate.MonthOnly -> formatMonth(value.month)
      },
    style = MaterialTheme.typography.titleLarge,
    color = MaterialTheme.colorScheme.onSurface,
  )
  Spacer(Modifier.height(2.dp))
  Text(
    text = stringResource(R.string.scan_review_printed_as, printedWithLabel(candidate.labelText, candidate.printedText)),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
private fun ConfidenceNotes(candidate: DateCandidate) {
  val warning = ExpirySnapTheme.extendedColors.warning
  if (candidate.confidence == Confidence.CONFIDENT) {
    Note(Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary, stringResource(R.string.scan_review_note_confident))
    return
  }
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (candidate.label == null) {
      Note(Icons.Outlined.Warning, warning, stringResource(R.string.scan_review_note_no_label))
    }
    if (candidate.orderSource == OrderSource.OTHER_DATES) {
      Note(Icons.Outlined.Warning, warning, stringResource(R.string.scan_review_note_order_inferred))
    }
    if (candidate.shortYear) {
      Note(Icons.Outlined.Warning, warning, stringResource(R.string.scan_review_note_short_year, candidate.value.earliest.year))
    }
    when (candidate.value) {
      is ScannedDate.Ambiguous ->
        Note(Icons.Outlined.Warning, warning, stringResource(R.string.scan_review_ambiguous_question))
      is ScannedDate.MonthOnly ->
        Note(Icons.Outlined.Warning, warning, stringResource(R.string.scan_review_month_only_question))
      is ScannedDate.Exact -> Unit
    }
  }
}

@Composable
private fun Note(icon: ImageVector, color: Color, text: String) {
  Row {
    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color)
  }
}

@Composable
private fun OptionGroup(
  options: List<Pair<LocalDate, String>>,
  currentDate: LocalDate?,
  enabled: Boolean,
  onDateChosen: (LocalDate) -> Unit,
) {
  Column(Modifier.selectableGroup()) {
    options.forEach { (date, text) ->
      RadioRow(selected = date == currentDate, enabled = enabled, onClick = { onDateChosen(date) }) {
        Text(text = text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
      }
    }
  }
}

@Composable
private fun RadioRow(selected: Boolean, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .heightIn(min = 48.dp)
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // The row handles clicks and semantics; the radio button is only the visual indicator.
    RadioButton(selected = selected, onClick = null, enabled = enabled)
    Spacer(Modifier.width(12.dp))
    content()
  }
}

@Composable
private fun IgnoredDates(productionDates: List<DateCandidate>, rejected: List<RejectedDate>) {
  SectionTitle(stringResource(R.string.scan_review_ignored))
  // Plain text only: ignored dates must never be selectable as the item's date.
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    productionDates.forEach { candidate ->
      val printed = printedWithLabel(candidate.labelText, candidate.printedText)
      IgnoredLine(
        if (candidate.label == DateLabel.PACKED) stringResource(R.string.scan_review_ignored_packed, printed)
        else stringResource(R.string.scan_review_ignored_manufactured, printed)
      )
    }
    rejected.forEach { date ->
      IgnoredLine(
        when (date.reason) {
          RejectReason.NOT_A_CALENDAR_DATE -> stringResource(R.string.scan_review_ignored_invalid, date.printedText)
        }
      )
    }
  }
}

@Composable
private fun IgnoredLine(text: String) {
  Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RecognizedText(text: String) {
  var expanded by rememberSaveable { mutableStateOf(false) }
  TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
    Text(stringResource(if (expanded) R.string.scan_review_hide_text else R.string.scan_review_show_text))
  }
  if (expanded) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
      color = MaterialTheme.colorScheme.onSurface,
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(max = 160.dp)
          .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
          .verticalScroll(rememberScrollState())
          .padding(12.dp),
    )
  }
}

@Composable
private fun SectionDivider() {
  HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SectionTitle(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.semantics { heading() }.padding(bottom = 4.dp),
  )
}

@Composable
private fun labelName(label: DateLabel?): String =
  label?.toDateType()?.label() ?: stringResource(R.string.scan_review_no_label)

@Composable
private fun candidateSummary(candidate: DateCandidate): String =
  when (val value = candidate.value) {
    is ScannedDate.Exact -> formatDate(value.date)
    is ScannedDate.Ambiguous -> stringResource(R.string.scan_review_unclear_date, candidate.printedText)
    is ScannedDate.MonthOnly -> formatMonth(value.month)
  }

@Composable
private fun printedWithLabel(labelText: String?, printedText: String): String =
  if (labelText != null) stringResource(R.string.scan_review_label_and_date, labelText, printedText) else printedText

/**
 * Month and year in the device locale, e.g. "September 2027". Uses ICU's year-month skeleton so
 * languages with distinct stand-alone month names (e.g. Polish, Russian) read correctly.
 */
@Composable
private fun formatMonth(month: YearMonth): String {
  val locale = LocalConfiguration.current.locales[0]
  val format = android.icu.text.DateFormat.getInstanceForSkeleton(android.icu.text.DateFormat.YEAR_MONTH, locale)
  format.timeZone = android.icu.util.TimeZone.GMT_ZONE
  return format.format(Date.from(month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant()))
}

// region Previews

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
private annotation class ScanReviewPreviews

private val PreviewToday: LocalDate = LocalDate.of(2026, 10, 14)

private const val PreviewText = "GREEK YOGURT 500g\nEXP: 25/12/2026\nMFG 01/08/2026\nLOT 4471A"

@Composable
private fun PreviewCard(review: ScanReview, currentDate: LocalDate?) {
  ExpirySnapTheme {
    ScanReviewCard(
      review = review,
      currentDate = currentDate,
      today = PreviewToday,
      enabled = true,
      onCandidateSelected = {},
      onDateChosen = {},
      onRescan = {},
      modifier = Modifier.padding(16.dp),
    )
  }
}

@ScanReviewPreviews
@Composable
private fun ConfidentPreview() =
  PreviewCard(
    ScanReview(
      DateScanResult(
        candidates =
          listOf(
            DateCandidate(
              value = ScannedDate.Exact(LocalDate.of(2026, 12, 25)),
              label = DateLabel.EXPIRY,
              printedText = "25/12/2026",
              labelText = "EXP:",
              labelPlacement = LabelPlacement.SAME_LINE,
              orderSource = OrderSource.VALUES,
            )
          ),
        productionDates =
          listOf(
            DateCandidate(
              value = ScannedDate.Exact(LocalDate.of(2026, 8, 1)),
              label = DateLabel.MANUFACTURED,
              printedText = "01/08/2026",
              labelText = "MFG",
              labelPlacement = LabelPlacement.SAME_LINE,
            )
          ),
        recognizedText = PreviewText,
      )
    ),
    currentDate = LocalDate.of(2026, 12, 25),
  )

@ScanReviewPreviews
@Composable
private fun AmbiguousPreview() =
  PreviewCard(
    ScanReview(
      DateScanResult(
        candidates =
          listOf(
            DateCandidate(
              value = ScannedDate.Ambiguous(dayFirst = LocalDate.of(2027, 4, 3), monthFirst = LocalDate.of(2027, 3, 4)),
              label = DateLabel.BEST_BEFORE,
              printedText = "03/04/2027",
              labelText = "BEST BEFORE",
              labelPlacement = LabelPlacement.NEARBY,
            )
          ),
        recognizedText = "BEST BEFORE\n03/04/2027",
      )
    ),
    currentDate = null,
  )

@ScanReviewPreviews
@Composable
private fun MonthOnlyPreview() =
  PreviewCard(
    ScanReview(
      DateScanResult(
        candidates =
          listOf(
            DateCandidate(value = ScannedDate.MonthOnly(YearMonth.of(2027, 9)), label = null, printedText = "SEP 2027")
          ),
        rejected = listOf(RejectedDate("31/02/2027", label = null, reason = RejectReason.NOT_A_CALENDAR_DATE)),
        recognizedText = "SEP 2027\n31/02/2027",
      )
    ),
    currentDate = LocalDate.of(2027, 9, 30),
  )

@ScanReviewPreviews
@Composable
private fun MultipleCandidatesPreview() =
  PreviewCard(
    ScanReview(
      DateScanResult(
        candidates =
          listOf(
            DateCandidate(
              value = ScannedDate.Exact(LocalDate.of(2026, 11, 2)),
              label = DateLabel.USE_BY,
              printedText = "02/11/2026",
              labelText = "USE BY",
              labelPlacement = LabelPlacement.SAME_LINE,
              orderSource = OrderSource.OTHER_DATES,
            ),
            DateCandidate(
              value = ScannedDate.Exact(LocalDate.of(2026, 11, 20)),
              label = null,
              printedText = "20/11/2026",
              orderSource = OrderSource.VALUES,
            ),
            DateCandidate(
              value = ScannedDate.Ambiguous(dayFirst = LocalDate.of(2026, 12, 5), monthFirst = LocalDate.of(2026, 5, 12)),
              label = DateLabel.BEST_BEFORE,
              printedText = "05/12/2026",
              labelText = "BB",
            ),
          ),
        productionDates =
          listOf(
            DateCandidate(
              value = ScannedDate.Exact(LocalDate.of(2026, 10, 1)),
              label = DateLabel.PACKED,
              printedText = "01/10/2026",
              labelText = "PACKED",
            )
          ),
        recognizedText = "USE BY 02/11/2026\nPACKED 01/10/2026\n20/11/2026\nBB 05/12/2026",
      )
    ),
    currentDate = LocalDate.of(2026, 11, 2),
  )

// endregion
