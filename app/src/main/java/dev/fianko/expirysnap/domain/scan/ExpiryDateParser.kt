package dev.fianko.expirysnap.domain.scan

import dev.fianko.expirysnap.domain.MAX_YEARS_FROM_TODAY
import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth

/**
 * Finds the dates printed on a package and works out what each one means.
 *
 * Deterministic and offline: the same text and [today] always give the same result. The steps are:
 * 1. Clean up common OCR digit confusions (O→0, l→1, S→5…) inside numbers only.
 * 2. Find label keywords (EXP, USE BY, BEST BEFORE, BB, MFG, PKD…) and date expressions.
 * 3. Associate each date with a label: on the same line first, then on a nearby line, using the
 *    text layout when it is known and reading order otherwise. A label followed by a duration
 *    ("BEST BEFORE 6 MONTHS FROM MFG") describes a relative date, so it takes no date: otherwise
 *    the manufacture date printed after it would be proposed as the best-before date.
 * 4. Validate dates, rejecting impossible ones (31/02), and keep day/month order ambiguous unless
 *    the values or other dates on the package settle it.
 * 5. Separate manufacture and packing dates, which are never proposed, and rank the rest.
 *
 * [today] only bounds which years are plausible, so results don't depend on the device clock or
 * time zone beyond the date passed in.
 */
fun parseScannedDates(text: RecognizedText, today: LocalDate): DateScanResult = ExpiryDateParser(today).parse(text)

internal class ExpiryDateParser(today: LocalDate) {
  private val plausibleYears = (today.year - MAX_YEARS_FROM_TODAY.toInt())..(today.year + MAX_YEARS_FROM_TODAY.toInt())

  fun parse(text: RecognizedText): DateScanResult {
    val lines = text.lines.mapIndexed { index, line -> PreparedLine(index, line) }
    val labels = lines.flatMap { findLabels(it) }
    val dates = findDates(lines)

    associateOnSameLine(lines, labels, dates)
    val unlabeled = dates.filter { it.label == null }
    val dangling = labels.filterNot { it.used }
    if (unlabeled.isNotEmpty() && dangling.isNotEmpty()) {
      if (lines.all { it.bounds != null }) associateByLayout(lines, dangling, unlabeled)
      else associateByReadingOrder(dangling, unlabeled)
    }

    resolveDayMonthOrder(dates)
    return buildResult(dates, text.fullText)
  }

  // ---- Labels ---------------------------------------------------------------------------------

  private fun findLabels(line: PreparedLine): List<LabelToken> {
    val hits =
      LABEL_PATTERNS.flatMap { (regex, label) ->
        regex.findAll(line.forLabels).map { LabelToken(line.index, it.range.first, it.range.last + 1, label, it.value) }
      }
    return takeNonOverlapping(hits, { it.start }, { it.end }).onEach { token ->
      // Relative dates aren't supported, so such a label is set aside rather than paired.
      if (RELATIVE_DURATION.find(line.forLabels, token.end)?.range?.first == token.end) token.used = true
    }
  }

  // ---- Dates ----------------------------------------------------------------------------------

  private fun findDates(lines: List<PreparedLine>): List<DateToken> {
    val result = mutableListOf<DateToken>()
    val taken = lines.map { mutableListOf<IntRange>() }

    for (line in lines) {
      for (match in matchDates(line.forDates)) {
        result += DateToken(line.index, match.start, match.printed, match.interpretation)
        taken[line.index] += match.start until match.end
      }
    }

    // A date split over two consecutive lines, e.g. "BEST BEFORE SEP" / "2027".
    for (i in 0 until lines.size - 1) {
      val first = lines[i]
      val second = lines[i + 1]
      if (!areVerticallyAdjacent(first, second)) continue
      val joined = first.forDates + " " + second.forDates
      val boundary = first.forDates.length
      for (match in matchDates(joined)) {
        if (match.start >= boundary || match.end <= boundary + 1) continue
        val inFirst = match.start until boundary
        val inSecond = 0 until (match.end - boundary - 1)
        if (taken[i].any { it.overlaps(inFirst) } || taken[i + 1].any { it.overlaps(inSecond) }) continue
        result += DateToken(i, match.start, match.printed, match.interpretation)
        taken[i] += inFirst
        taken[i + 1] += inSecond
      }
    }
    return result.sortedWith(compareBy({ it.lineIndex }, { it.start }))
  }

  private fun matchDates(text: String): List<DateMatch> {
    val raw =
      DATE_PATTERNS.flatMap { (regex, shape) ->
        regex.findAll(text).mapNotNull { m ->
          val interpretation = interpret(shape, m.groupValues) ?: return@mapNotNull null
          DateMatch(m.range.first, m.range.last + 1, normalizeSpaces(m.value), interpretation)
        }
      }
    return takeNonOverlapping(raw, { it.start }, { it.end })
  }

  /** Returns null when the text isn't date-like at all (e.g. a batch number), so it's ignored. */
  private fun interpret(shape: Shape, groups: List<String>): Interpretation? =
    when (shape) {
      Shape.NUMERIC -> interpretNumeric(groups[1].toInt(), groups[2].toInt(), groups[3])?.withShortYear(groups[3])
      Shape.YEAR_FIRST -> {
        val year = groups[1].toInt()
        val month = groups[2].toInt()
        val day = groups[3].toInt()
        if (year !in plausibleYears || month !in 1..12 || day !in 1..31) null else exactOrRejected(year, month, day)
      }
      Shape.DAY_MONTH_NAME_YEAR -> {
        val day = groups[1].toInt()
        val year = expandYear(groups[3]) ?: return null
        if (day !in 1..31) null else exactOrRejected(year, monthNumber(groups[2]), day).withShortYear(groups[3])
      }
      Shape.MONTH_NAME_DAY_YEAR -> {
        val day = groups[2].toInt()
        val year = expandYear(groups[3]) ?: return null
        if (day !in 1..31) null else exactOrRejected(year, monthNumber(groups[1]), day)
      }
      Shape.MONTH_NAME_YEAR -> {
        val year = expandYear(groups[2]) ?: return null
        Interpretation.Value(ScannedDate.MonthOnly(YearMonth.of(year, monthNumber(groups[1]))))
      }
      Shape.NUMERIC_MONTH_YEAR -> {
        val month = groups[1].toInt()
        val year = expandYear(groups[2]) ?: return null
        if (month !in 1..12) null else Interpretation.Value(ScannedDate.MonthOnly(YearMonth.of(year, month))).withShortYear(groups[2])
      }
    }

  /** Marks a value read from a two-digit year, which the user is always asked to check. */
  private fun Interpretation.withShortYear(yearText: String): Interpretation =
    if (this is Interpretation.Value && yearText.length == 2) copy(shortYear = true) else this

  /** `a/b/year`, where either `a` or `b` may be the day. */
  private fun interpretNumeric(a: Int, b: Int, yearText: String): Interpretation? {
    val year = expandYear(yearText) ?: return null
    if (a !in 1..31 || b !in 1..31 || (a > 12 && b > 12)) return null
    val dayFirst = dateOrNull(year, month = b, day = a)
    val monthFirst = dateOrNull(year, month = a, day = b)
    return when {
      dayFirst != null && monthFirst != null ->
        if (dayFirst == monthFirst) Interpretation.Value(ScannedDate.Exact(dayFirst))
        else Interpretation.Value(ScannedDate.Ambiguous(dayFirst = dayFirst, monthFirst = monthFirst))
      // Only one order is a real date because the other would need a month above 12.
      dayFirst != null ->
        Interpretation.Value(ScannedDate.Exact(dayFirst), OrderSource.VALUES, evidence = DateOrder.DAY_FIRST)
      monthFirst != null ->
        Interpretation.Value(ScannedDate.Exact(monthFirst), OrderSource.VALUES, evidence = DateOrder.MONTH_FIRST)
      else -> Interpretation.Rejected(RejectReason.NOT_A_CALENDAR_DATE)
    }
  }

  private fun exactOrRejected(year: Int, month: Int, day: Int): Interpretation =
    dateOrNull(year, month, day)?.let { Interpretation.Value(ScannedDate.Exact(it)) }
      ?: Interpretation.Rejected(RejectReason.NOT_A_CALENDAR_DATE)

  /**
   * Two-digit years are read as 20xx, the only century within [plausibleYears]; such values are
   * marked [Interpretation.Value.shortYear] so the user is asked to check the year. Years far from
   * today are not dates (lot numbers, codes).
   */
  private fun expandYear(text: String): Int? {
    val year = if (text.length == 2) 2000 + text.toInt() else text.toInt()
    return year.takeIf { it in plausibleYears }
  }

  // ---- Association ----------------------------------------------------------------------------

  /**
   * Within a line, each date takes the earliest unused label before it. This pairs both
   * "MFG 01/08/26 EXP 01/02/27" and "MFG / EXP 01/08/26 01/02/27" correctly.
   */
  private fun associateOnSameLine(lines: List<PreparedLine>, labels: List<LabelToken>, dates: List<DateToken>) {
    for (line in lines) {
      val tokens =
        (labels.filter { it.lineIndex == line.index && !it.used }.map { it.start to it } +
            dates.filter { it.lineIndex == line.index }.map { it.start to it })
          .sortedBy { it.first }
      val pending = ArrayDeque<LabelToken>()
      for ((_, token) in tokens) {
        when (token) {
          is LabelToken -> pending.addLast(token)
          is DateToken -> pending.removeFirstOrNull()?.let { token.assign(it, LabelPlacement.SAME_LINE) }
        }
      }
    }
  }

  /**
   * Matches labels on other lines that sit to the left on the same row, or just above. Pairs are
   * taken closest first, each label and date used once, which handles label and date columns.
   */
  private fun associateByLayout(lines: List<PreparedLine>, labels: List<LabelToken>, dates: List<DateToken>) {
    data class LayoutPair(val label: LabelToken, val date: DateToken, val score: Double)
    val pairs =
      dates.flatMap { date ->
        val db = checkNotNull(lines[date.lineIndex].bounds)
        labels.mapNotNull { label ->
          if (label.lineIndex == date.lineIndex) return@mapNotNull null
          layoutScore(checkNotNull(lines[label.lineIndex].bounds), db)?.let { LayoutPair(label, date, it) }
        }
      }
    for (pair in pairs.sortedBy { it.score }) {
      if (pair.label.used || pair.date.label != null) continue
      pair.date.assign(pair.label, LabelPlacement.NEARBY)
    }
  }

  /** Lower is closer; null when the label can't refer to the date. */
  private fun layoutScore(label: TextBounds, date: TextBounds): Double? {
    val lineHeight = maxOf(label.height, date.height, 1).toDouble()
    val verticalOverlap = minOf(label.bottom, date.bottom) - maxOf(label.top, date.top)
    if (verticalOverlap >= 0.5 * minOf(label.height, date.height)) {
      // Same row: the label must be to the left.
      val gap = date.left - label.right
      return if (gap >= -0.5 * lineHeight && gap <= 12 * lineHeight) maxOf(gap, 0) / lineHeight else null
    }
    // Label just above the date, overlapping it horizontally.
    val verticalGap = date.top - label.bottom
    val horizontalOverlap = minOf(label.right, date.right) - maxOf(label.left, date.left)
    return if (verticalGap >= -0.5 * lineHeight && verticalGap <= 2 * lineHeight && horizontalOverlap > 0) {
      ROW_BELOW_PENALTY + maxOf(verticalGap, 0) / lineHeight
    } else {
      null
    }
  }

  /**
   * Without layout, a date takes the earliest unused label from the few lines before it. Queuing
   * keeps stacked labels and stacked dates in order ("MFG:" "EXP:" then two dates).
   */
  private fun associateByReadingOrder(labels: List<LabelToken>, dates: List<DateToken>) {
    val queue = ArrayDeque<LabelToken>()
    val remaining = labels.sortedWith(compareBy({ it.lineIndex }, { it.start })).toMutableList()
    for (date in dates.sortedWith(compareBy({ it.lineIndex }, { it.start }))) {
      while (remaining.isNotEmpty() && remaining.first().lineIndex < date.lineIndex) queue.addLast(remaining.removeAt(0))
      while (queue.isNotEmpty() && date.lineIndex - queue.first().lineIndex > MAX_LINES_BETWEEN_LABEL_AND_DATE) {
        queue.removeFirst()
      }
      queue.removeFirstOrNull()?.let { date.assign(it, LabelPlacement.NEARBY) }
    }
  }

  // ---- Day/month order ------------------------------------------------------------------------

  /**
   * A package prints all its dates the same way, so an ambiguous date can be settled by another
   * date: either one whose values only work in one order (25/08/2026), or because only one order
   * puts every manufacture date before every expiry date.
   */
  private fun resolveDayMonthOrder(dates: List<DateToken>) {
    val values = dates.mapNotNull { it.interpretation as? Interpretation.Value }
    if (values.none { it.value is ScannedDate.Ambiguous }) return

    val evidence = values.mapNotNull { it.evidence }.toSet()
    val order =
      when (evidence.size) {
        0 -> orderFromChronology(dates)
        1 -> evidence.single()
        else -> null // The package contradicts itself; leave it to the user.
      } ?: return

    for (date in dates) {
      val value = date.interpretation as? Interpretation.Value ?: continue
      val ambiguous = value.value as? ScannedDate.Ambiguous ?: continue
      date.interpretation = value.copy(value = ScannedDate.Exact(ambiguous.reading(order)), orderSource = OrderSource.OTHER_DATES)
    }
  }

  private fun orderFromChronology(dates: List<DateToken>): DateOrder? {
    val labelled = dates.filter { it.label != null && it.interpretation is Interpretation.Value }
    val production = labelled.filter { checkNotNull(it.label).label.isProductionDate }
    val expiry = labelled.filterNot { checkNotNull(it.label).label.isProductionDate }
    if (production.isEmpty() || expiry.isEmpty()) return null

    fun consistent(order: DateOrder): Boolean {
      val made = production.mapNotNull { it.dateIn(order) }
      val ends = expiry.mapNotNull { it.dateIn(order) }
      return made.isNotEmpty() && ends.isNotEmpty() && made.max() < ends.min()
    }
    return DateOrder.entries.filter { consistent(it) }.singleOrNull()
  }

  private fun DateToken.dateIn(order: DateOrder): LocalDate? =
    when (val value = (interpretation as? Interpretation.Value)?.value) {
      is ScannedDate.Exact -> value.date
      is ScannedDate.Ambiguous -> value.reading(order)
      is ScannedDate.MonthOnly,
      null -> null
    }

  private fun ScannedDate.Ambiguous.reading(order: DateOrder): LocalDate =
    if (order == DateOrder.DAY_FIRST) dayFirst else monthFirst

  // ---- Result ---------------------------------------------------------------------------------

  private fun buildResult(dates: List<DateToken>, recognizedText: String): DateScanResult {
    val candidates = mutableListOf<RankedCandidate>()
    val production = mutableListOf<DateCandidate>()
    val rejected = mutableListOf<RejectedDate>()

    for (date in dates) {
      val label = date.label
      when (val interpretation = date.interpretation) {
        is Interpretation.Rejected ->
          rejected += RejectedDate(date.printed, label?.label, interpretation.reason)
        is Interpretation.Value -> {
          val candidate =
            DateCandidate(
              value = interpretation.value,
              label = label?.label,
              printedText = date.printed,
              labelText = label?.let { normalizeSpaces(it.text) },
              labelPlacement = date.placement,
              orderSource = interpretation.orderSource,
              shortYear = interpretation.shortYear,
            )
          when {
            label?.label?.isProductionDate == true -> production += candidate
            // "08/26" alone is as likely a size, ratio or code as a month: only trusted with a label.
            label == null && interpretation.shortYear && interpretation.value is ScannedDate.MonthOnly -> Unit
            else -> candidates += RankedCandidate(candidate, date.lineIndex, date.start)
          }
        }
      }
    }

    // The same date printed again without a label is the production date, not a new candidate.
    val productionValues = production.map { it.value }.toSet()
    val ranked =
      candidates
        .filterNot { it.candidate.label == null && it.candidate.value in productionValues }
        .sortedWith(CandidateRanking)
        .map { it.candidate }
        .distinctBy { it.value }

    return DateScanResult(
      candidates = ranked,
      productionDates = production.distinctBy { it.label to it.value },
      rejected = rejected.distinctBy { it.printedText },
      recognizedText = recognizedText,
    )
  }

  private class RankedCandidate(val candidate: DateCandidate, val lineIndex: Int, val start: Int)

  private companion object {
    const val MAX_LINES_BETWEEN_LABEL_AND_DATE = 3
    const val ROW_BELOW_PENALTY = 2.0

    /**
     * Labelled before unlabelled; then dates the user needs to check least; then labels on the same
     * line. Among labelled dates the earliest comes first (the more cautious choice when a package
     * has several); among unlabelled ones the latest, since an earlier date is more often the
     * manufacture date.
     */
    val CandidateRanking: Comparator<RankedCandidate> =
      compareBy<RankedCandidate> { if (it.candidate.label != null) 0 else 1 }
        .thenBy { it.candidate.confidence.ordinal }
        .thenBy { if (it.candidate.labelPlacement == LabelPlacement.SAME_LINE) 0 else 1 }
        .thenComparator { a, b ->
          val byDate = a.candidate.value.earliest.compareTo(b.candidate.value.earliest)
          if (a.candidate.label != null) byDate else -byDate
        }
        .thenBy { it.lineIndex }
        .thenBy { it.start }
  }
}

// ---- Text preparation -----------------------------------------------------------------------

private class PreparedLine(val index: Int, line: TextLine) {
  val bounds: TextBounds? = line.bounds
  private val normalized = normalizePunctuation(line.text)

  /** Same length as the original, so positions line up between the two. */
  val forLabels: String = upper(normalized)
  val forDates: String = upper(fixDigitConfusions(normalized))
}

private fun areVerticallyAdjacent(first: PreparedLine, second: PreparedLine): Boolean {
  val a = first.bounds ?: return second.bounds == null
  val b = second.bounds ?: return false
  val lineHeight = maxOf(a.height, b.height, 1)
  val gap = b.top - a.bottom
  val horizontalOverlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
  return gap >= -lineHeight / 2 && gap <= lineHeight * 3 / 2 && horizontalOverlap > -lineHeight
}

/** Char-by-char so the string keeps its length (unlike String.uppercase for e.g. "ß"). */
private fun upper(text: String): String = String(CharArray(text.length) { text[it].uppercaseChar() })

/** Typographic dashes and slashes to ASCII, one char for one char. */
private fun normalizePunctuation(text: String): String =
  String(
    CharArray(text.length) {
      when (val c = text[it]) {
        '‐', '‑', '‒', '–', '—', '−' -> '-'
        '⁄', '∕' -> '/'
        ' ' -> ' '
        else -> c
      }
    }
  )

private val DIGIT_LOOKALIKES =
  mapOf('O' to '0', 'o' to '0', 'I' to '1', 'l' to '1', 'i' to '1', '|' to '1', 'S' to '5', 's' to '5', 'B' to '8', 'Z' to '2', 'z' to '2')

/**
 * Replaces letters OCR commonly reads instead of digits, but only inside numbers: a run of one
 * lookalike letter touching a digit ("2O26", "l5/12"), or two between digits ("2OO6"). Words such as
 * "OCT", "BEST" or "BB" are never touched, because they contain other letters or don't touch digits.
 * Keeps the string's length.
 */
internal fun fixDigitConfusions(text: String): String {
  val chars = text.toCharArray()
  var i = 0
  while (i < chars.size) {
    if (!chars[i].isLetter() && chars[i] != '|') {
      i++
      continue
    }
    var end = i
    while (end < chars.size && (chars[end].isLetter() || chars[end] == '|')) end++
    val length = end - i
    val digitBefore = i > 0 && chars[i - 1].isDigit()
    val digitAfter = end < chars.size && chars[end].isDigit()
    val allLookalikes = (i until end).all { chars[it] in DIGIT_LOOKALIKES }
    if (allLookalikes && ((length == 1 && (digitBefore || digitAfter)) || (length == 2 && digitBefore && digitAfter))) {
      for (k in i until end) chars[k] = DIGIT_LOOKALIKES.getValue(chars[k])
    }
    i = end
  }
  return String(chars)
}

private fun normalizeSpaces(text: String): String = text.trim().replace(Regex("\\s+"), " ")

private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? =
  try {
    LocalDate.of(year, month, day)
  } catch (e: DateTimeException) {
    null
  }

private fun IntRange.overlaps(other: IntRange): Boolean = first <= other.last && other.first <= last

/** Leftmost first, longest first at the same position; drops anything overlapping a kept item. */
private fun <T> takeNonOverlapping(items: List<T>, start: (T) -> Int, end: (T) -> Int): List<T> {
  val kept = mutableListOf<T>()
  var keptEnd = -1
  for (item in items.sortedWith(compareBy<T>(start).thenByDescending(end))) {
    if (start(item) >= keptEnd) {
      kept += item
      keptEnd = end(item)
    }
  }
  return kept
}

// ---- Tokens ---------------------------------------------------------------------------------

private enum class DateOrder {
  DAY_FIRST,
  MONTH_FIRST,
}

private sealed interface Interpretation {
  data class Value(
    val value: ScannedDate,
    val orderSource: OrderSource? = null,
    /** Set when this date's values alone prove the package's day/month order. */
    val evidence: DateOrder? = null,
    /** The year was printed with two digits. */
    val shortYear: Boolean = false,
  ) : Interpretation

  data class Rejected(val reason: RejectReason) : Interpretation
}

private class DateMatch(val start: Int, val end: Int, val printed: String, val interpretation: Interpretation)

private class LabelToken(val lineIndex: Int, val start: Int, val end: Int, val label: DateLabel, val text: String) {
  var used = false
}

private class DateToken(val lineIndex: Int, val start: Int, val printed: String, var interpretation: Interpretation) {
  var label: LabelToken? = null
    private set

  var placement: LabelPlacement? = null
    private set

  fun assign(label: LabelToken, placement: LabelPlacement) {
    this.label = label
    this.placement = placement
    label.used = true
  }
}

// ---- Patterns -------------------------------------------------------------------------------

/** Matching runs on upper-cased text. Labels may touch digits ("EXP25/12/2026") but not letters. */
private fun keyword(pattern: String) = Regex("(?<![A-Z])(?:$pattern)(?![A-Z])")

private val LABEL_PATTERNS: List<Pair<Regex, DateLabel>> =
  listOf(
    keyword("""USE\s*-?\s*(?:BY|BEFORE|BEF)""") to DateLabel.USE_BY,
    keyword("""BEST\s*-?\s*(?:BEFORE|BEF|BY)|BBE|BB|B\.\s?B\.?""") to DateLabel.BEST_BEFORE,
    keyword("""EXP(?:IRY|IRATION|IRES|IRED|IRE)?""") to DateLabel.EXPIRY,
    keyword("""MANUFACTURED|MANUFACTURING|MANUFACTURE|MANUF|MFGD|MFG|MFD|MNF|PRODUCED|PROD|PRODUCTION\s*DATE|D\.?O\.?M""") to
      DateLabel.MANUFACTURED,
    keyword("""PACKED|PACKAGED|PACKING|PKD|PKG\s*DATE""") to DateLabel.PACKED,
  )

private enum class Shape {
  NUMERIC,
  YEAR_FIRST,
  DAY_MONTH_NAME_YEAR,
  MONTH_NAME_DAY_YEAR,
  MONTH_NAME_YEAR,
  NUMERIC_MONTH_YEAR,
}

private val MONTHS =
  listOf("JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER")

/** Digits OCR reads instead of letters in month names ("0CT", "N0V", "5EP"), mapped back. */
private fun canonicalMonth(text: String): String =
  String(
    CharArray(text.length) {
      when (val c = text[it]) {
        '0' -> 'O'
        '1' -> 'I'
        '5' -> 'S'
        '8' -> 'B'
        else -> c
      }
    }
  )

private fun monthNumber(matched: String): Int {
  val name = canonicalMonth(matched).replace('L', 'I')
  return if (name.startsWith("SEPT")) 9 else MONTHS.indexOfFirst { it.replace('L', 'I').startsWith(name.take(3)) } + 1
}

/** A month name that also accepts the digits OCR confuses with its letters, e.g. "0CT" for "OCT". */
private fun tolerantMonth(name: String): String =
  name.map {
    when (it) {
      'O' -> "[O0]"
      'I' -> "[I1]"
      'L' -> "[L1]"
      'S' -> "[S5]"
      'B' -> "[B8]"
      else -> it.toString()
    }
  }.joinToString("")

/** Full names before abbreviations so the longest form wins. */
private val MONTH =
  "(?<![A-Z])(" + (MONTHS + "SEPT" + MONTHS.map { it.take(3) }).distinct().joinToString("|") { tolerantMonth(it) } +
    """)\.?(?![A-Z])"""

/** Numeric separators, tolerating OCR noise such as "25 /12" or "25./12". */
private const val SEP = """\s*[/\\\-.,]{1,2}\s*"""

/** Between a month name and numbers: optional punctuation and spaces, or nothing ("25DEC2026"). */
private const val NAME_SEP = """\s*[/\-.,]?\s*"""

private const val ORDINAL = "(?:ST|ND|RD|TH)?"

private val DATE_PATTERNS: List<Pair<Regex, Shape>> =
  listOf(
    Regex("""(?<!\d)(\d{1,2})$SEP(\d{1,2})$SEP(\d{4}|\d{2})(?!\d)""") to Shape.NUMERIC,
    Regex("""(?<![\d/.\-])(\d{1,2}) (\d{1,2}) (\d{4})(?![\d/.\-])""") to Shape.NUMERIC,
    Regex("""(?<!\d)(\d{4})$SEP(\d{1,2})$SEP(\d{1,2})(?!\d)""") to Shape.YEAR_FIRST,
    Regex("""(?<!\d)(\d{1,2})$ORDINAL$NAME_SEP$MONTH$NAME_SEP(\d{4}|\d{2})(?!\d)""") to Shape.DAY_MONTH_NAME_YEAR,
    Regex("""$MONTH$NAME_SEP(\d{1,2})$ORDINAL\s*[,.]?\s*(\d{4})(?!\d)""") to Shape.MONTH_NAME_DAY_YEAR,
    Regex("""$MONTH$NAME_SEP(\d{4})(?!\d)""") to Shape.MONTH_NAME_YEAR,
    Regex("""(?<![\d/.\-])(\d{1,2})\s*[/\-.]\s*(\d{4})(?![\d/.\-]?\d)""") to Shape.NUMERIC_MONTH_YEAR,
    // "08/26": slash only, since "1.25" and "10-20" are usually sizes or ranges. Kept only when labelled.
    Regex("""(?<![\d/.\-])(\d{1,2})\s*/\s*(\d{2})(?![\d/.\-]?\d)""") to Shape.NUMERIC_MONTH_YEAR,
  )

/**
 * A duration right after a label, as in "BEST BEFORE 6 MONTHS FROM MFG" or "EXP: 24 MTHS FROM PKD".
 * Matched on upper-cased text from the end of the label.
 */
private val RELATIVE_DURATION =
  Regex("""\s*[:.\-]?\s*(?:WITHIN\s+)?\d{1,3}\s*(?:DAYS?|WEEKS?|WKS?|MONTHS?|MNTHS?|MTHS?|MOS?|YEARS?|YRS?)(?![A-Z])""")
