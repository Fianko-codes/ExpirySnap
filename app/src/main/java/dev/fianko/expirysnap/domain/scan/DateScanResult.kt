package dev.fianko.expirysnap.domain.scan

import dev.fianko.expirysnap.domain.DateType
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The meaning of a label printed next to a date. */
enum class DateLabel {
  EXPIRY,
  USE_BY,
  BEST_BEFORE,
  MANUFACTURED,
  PACKED;

  /** Manufacture and packing dates are never proposed as the date to track. */
  val isProductionDate: Boolean
    get() = this == MANUFACTURED || this == PACKED

  /** The item date type this label maps to; null for production dates. */
  fun toDateType(): DateType? =
    when (this) {
      EXPIRY -> DateType.EXPIRY
      USE_BY -> DateType.USE_BY
      BEST_BEFORE -> DateType.BEST_BEFORE
      MANUFACTURED,
      PACKED -> null
    }
}

/** A date as read from the package. Only [Exact] values can be saved without asking the user. */
@Serializable
sealed interface ScannedDate {
  /** The earliest calendar day this value could mean; used for ranking. */
  val earliest: LocalDate

  @Serializable
  @SerialName("exact")
  data class Exact(@Serializable(with = LocalDateSerializer::class) val date: LocalDate) : ScannedDate {
    override val earliest: LocalDate
      get() = date
  }

  /**
   * A numeric date such as 03/04/2027 that is valid as both day/month and month/day, with nothing on
   * the package to tell which is meant.
   */
  @Serializable
  @SerialName("ambiguous")
  data class Ambiguous(
    @Serializable(with = LocalDateSerializer::class) val dayFirst: LocalDate,
    @Serializable(with = LocalDateSerializer::class) val monthFirst: LocalDate,
  ) : ScannedDate {
    override val earliest: LocalDate
      get() = minOf(dayFirst, monthFirst)
  }

  /** Only a month and year were printed, e.g. "SEP 2027". The day must be chosen by the user. */
  @Serializable
  @SerialName("month")
  data class MonthOnly(@Serializable(with = YearMonthSerializer::class) val month: YearMonth) : ScannedDate {
    override val earliest: LocalDate
      get() = month.atDay(1)
  }
}

/** How the day/month order of a numeric date was decided. */
enum class OrderSource {
  /** Only one order gives a real date, e.g. 25/12/2026 (25 can't be a month). */
  VALUES,
  /** Another date on the package settles the order, e.g. a manufacture date of 25/08/2026. */
  OTHER_DATES,
}

/** Where the label was found relative to the date. */
enum class LabelPlacement {
  SAME_LINE,
  /** On a nearby line or text block, matched by layout or reading order. */
  NEARBY,
}

/** How much the user needs to check before saving. */
enum class Confidence {
  /** Labelled, complete and unambiguous. Still requires the user to confirm. */
  CONFIDENT,
  /**
   * A full date, but the label is missing, the day/month order was inferred from context, or the
   * year was printed with two digits.
   */
  REVIEW,
  /** The user must choose: ambiguous day/month order, or no day printed. */
  CLARIFY,
}

@Serializable
data class DateCandidate(
  val value: ScannedDate,
  /** The label associated with the date; null if none was found. */
  val label: DateLabel?,
  /** The date as printed (after OCR clean-up), e.g. "25/12/2026". */
  val printedText: String,
  /** The label as printed, e.g. "BEST BEFORE"; null if none was found. */
  val labelText: String? = null,
  val labelPlacement: LabelPlacement? = null,
  /** Set for numeric dates whose order was decided by the parser rather than printed unambiguously. */
  val orderSource: OrderSource? = null,
  /** The year was printed with two digits ("25/12/26") and read as 20xx; the user should check it. */
  val shortYear: Boolean = false,
) {
  val confidence: Confidence
    get() =
      when {
        value !is ScannedDate.Exact -> Confidence.CLARIFY
        label == null || orderSource == OrderSource.OTHER_DATES || shortYear -> Confidence.REVIEW
        else -> Confidence.CONFIDENT
      }

  /** The date to prefill, or null when the user must clarify it first. */
  val exactDate: LocalDate?
    get() = (value as? ScannedDate.Exact)?.date
}

enum class RejectReason {
  /** Looks like a date but doesn't exist, e.g. 31/02/2027. */
  NOT_A_CALENDAR_DATE,
}

@Serializable
data class RejectedDate(val printedText: String, val label: DateLabel?, val reason: RejectReason)

enum class ScanOutcome {
  /** OCR found no text at all. */
  NO_TEXT,
  /** Text, but nothing that looks like a date. */
  NO_DATES,
  /** Only manufacture or packing dates were found. */
  ONLY_PRODUCTION_DATES,
  /** Only impossible dates were found. */
  ONLY_INVALID_DATES,
  /** At least one candidate to review. */
  FOUND,
}

/**
 * Everything the parser found in one scan, ready to explain to the user.
 *
 * Production dates are kept separately from [candidates] so they can be shown as "ignored" but can
 * never be selected as the item's date.
 */
@Serializable
data class DateScanResult(
  /** Ranked, most likely first. Never contains manufacture or packing dates. */
  val candidates: List<DateCandidate>,
  val productionDates: List<DateCandidate> = emptyList(),
  val rejected: List<RejectedDate> = emptyList(),
  /** The recognised text, shown on request so users can see what was read. */
  val recognizedText: String = "",
) {
  val best: DateCandidate?
    get() = candidates.firstOrNull()

  val outcome: ScanOutcome
    get() =
      when {
        candidates.isNotEmpty() -> ScanOutcome.FOUND
        productionDates.isNotEmpty() -> ScanOutcome.ONLY_PRODUCTION_DATES
        rejected.isNotEmpty() -> ScanOutcome.ONLY_INVALID_DATES
        recognizedText.isBlank() -> ScanOutcome.NO_TEXT
        else -> ScanOutcome.NO_DATES
      }
}

private object LocalDateSerializer : KSerializer<LocalDate> {
  override val descriptor = PrimitiveSerialDescriptor("expirysnap.LocalDate", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())

  override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

private object YearMonthSerializer : KSerializer<YearMonth> {
  override val descriptor = PrimitiveSerialDescriptor("expirysnap.YearMonth", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: YearMonth) = encoder.encodeString(value.toString())

  override fun deserialize(decoder: Decoder): YearMonth = YearMonth.parse(decoder.decodeString())
}
