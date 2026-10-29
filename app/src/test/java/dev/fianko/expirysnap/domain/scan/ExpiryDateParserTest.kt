package dev.fianko.expirysnap.domain.scan

import java.time.LocalDate
import java.time.YearMonth
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpiryDateParserTest {
  /** Fixed reference date: tests never read the real clock. */
  private val today = LocalDate.of(2026, 10, 14)

  private fun parse(text: String): DateScanResult = parse(RecognizedText.of(text))

  private fun parse(text: RecognizedText): DateScanResult =
    parseScannedDates(text, today).also { result ->
      // Invariant for every input: production dates are never proposed.
      assertTrue(result.candidates.none { it.label?.isProductionDate == true })
    }

  private fun exact(y: Int, m: Int, d: Int) = ScannedDate.Exact(LocalDate.of(y, m, d))

  // ---- Required cases ---------------------------------------------------------------------------

  @Test
  fun exp_dayFirstNumeric() {
    val best = parse("EXP 25/12/2026").best!!
    assertEquals(exact(2026, 12, 25), best.value)
    assertEquals(DateLabel.EXPIRY, best.label)
    assertEquals(Confidence.CONFIDENT, best.confidence)
    assertEquals(OrderSource.VALUES, best.orderSource)
    assertEquals("25/12/2026", best.printedText)
    assertEquals(LabelPlacement.SAME_LINE, best.labelPlacement)
  }

  @Test
  fun useBy_monthName() {
    val best = parse("USE BY 18 OCT 2026").best!!
    assertEquals(exact(2026, 10, 18), best.value)
    assertEquals(DateLabel.USE_BY, best.label)
    assertEquals(Confidence.CONFIDENT, best.confidence)
  }

  @Test
  fun bestBefore_isoDate() {
    val best = parse("BEST BEFORE 2027-03-15").best!!
    assertEquals(exact(2027, 3, 15), best.value)
    assertEquals(DateLabel.BEST_BEFORE, best.label)
    assertEquals(Confidence.CONFIDENT, best.confidence)
  }

  @Test
  fun mfgOnly_hasNoCandidate() {
    val result = parse("MFG 12/08/2026")
    assertTrue(result.candidates.isEmpty())
    assertEquals(1, result.productionDates.size)
    assertEquals(DateLabel.MANUFACTURED, result.productionDates.single().label)
    assertEquals(ScanOutcome.ONLY_PRODUCTION_DATES, result.outcome)
  }

  @Test
  fun exp_ambiguousDayMonth_requiresClarification() {
    val best = parse("EXP 03/04/2027").best!!
    assertEquals(ScannedDate.Ambiguous(dayFirst = LocalDate.of(2027, 4, 3), monthFirst = LocalDate.of(2027, 3, 4)), best.value)
    assertEquals(Confidence.CLARIFY, best.confidence)
    assertNull(best.exactDate)
  }

  @Test
  fun bb_monthOnly_isPartialAndRequiresClarification() {
    val best = parse("BB SEP 2027").best!!
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 9)), best.value)
    assertEquals(DateLabel.BEST_BEFORE, best.label)
    assertEquals(Confidence.CLARIFY, best.confidence)
    assertNull("No day is invented", best.exactDate)
  }

  @Test
  fun exp_impossibleDate_isRejected() {
    val result = parse("EXP 31/02/2027")
    assertTrue(result.candidates.isEmpty())
    assertEquals(listOf(RejectedDate("31/02/2027", DateLabel.EXPIRY, RejectReason.NOT_A_CALENDAR_DATE)), result.rejected)
    assertEquals(ScanOutcome.ONLY_INVALID_DATES, result.outcome)
  }

  // ---- Manufacture and expiry together -----------------------------------------------------------

  @Test
  fun mfgAndExpOnSeparateLines_proposesExpNeverMfg() {
    val result = parse("MFG: 01/08/2026\nEXP: 01/02/2027")
    val best = result.candidates.single()
    assertEquals(DateLabel.EXPIRY, best.label)
    assertEquals("01/02/2027", best.printedText)
    // Both dates read either way, and both orders put manufacture first: the user must choose.
    assertEquals(ScannedDate.Ambiguous(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 1, 2)), best.value)
    assertEquals("01/08/2026", result.productionDates.single().printedText)
  }

  @Test
  fun mfgAndExpOnSameLine() {
    val result = parse("MFG 14/08/2026 EXP 14/02/2027")
    assertEquals(exact(2027, 2, 14), result.candidates.single().value)
    assertEquals(exact(2026, 8, 14), result.productionDates.single().value)
  }

  @Test
  fun stackedLabelsThenStackedDates_pairInOrder() {
    val result = parse("MFG:\nEXP:\n14/08/2026\n14/02/2027")
    assertEquals(exact(2027, 2, 14), result.candidates.single().value)
    assertEquals(LabelPlacement.NEARBY, result.candidates.single().labelPlacement)
    assertEquals(exact(2026, 8, 14), result.productionDates.single().value)
  }

  @Test
  fun combinedLabelThenTwoDates_pairInOrder() {
    val result = parse("MFG/EXP 14/08/2026 14/02/2027")
    assertEquals(exact(2027, 2, 14), result.candidates.single().value)
    assertEquals(exact(2026, 8, 14), result.productionDates.single().value)
  }

  @Test
  fun packedAndUseBy() {
    val result = parse("PKD 10/10/26 USE BY 17/10/26")
    assertEquals(exact(2026, 10, 17), result.best!!.value)
    assertEquals(DateLabel.USE_BY, result.best!!.label)
    assertEquals(DateLabel.PACKED, result.productionDates.single().label)
  }

  @Test
  fun multipleManufactureAndExpiryDates() {
    val result = parse("MFG 14/08/2026 EXP 14/02/2027\nMFG 20/08/2026 EXP 20/02/2027")
    assertEquals(listOf(exact(2027, 2, 14), exact(2027, 2, 20)), result.candidates.map { it.value })
    assertEquals(2, result.productionDates.size)
  }

  @Test
  fun multipleExpiryCandidates_rankedEarliestFirst() {
    val result = parse("BEST BEFORE 25 OCT 2026\nUSE BY 20 OCT 2026")
    assertEquals(listOf(DateLabel.USE_BY, DateLabel.BEST_BEFORE), result.candidates.map { it.label })
    assertEquals(exact(2026, 10, 20), result.best!!.value)
  }

  @Test
  fun labelledDatesRankAboveUnlabelled() {
    val result = parse("2027-06-01\nEXP 25/12/2026")
    assertEquals(DateLabel.EXPIRY, result.best!!.label)
    assertEquals(2, result.candidates.size)
  }

  @Test
  fun unambiguousDatesRankAboveOnesNeedingClarification() {
    val result = parse("EXP 03/04/2027\nBEST BEFORE 15 MAR 2027")
    assertEquals(exact(2027, 3, 15), result.best!!.value)
    assertEquals(Confidence.CLARIFY, result.candidates[1].confidence)
  }

  // ---- Day/month order from context --------------------------------------------------------------

  @Test
  fun ambiguousExpiry_resolvedByAnotherDateOnThePackage() {
    val result = parse("MFG: 25/08/2026\nEXP: 03/04/2027")
    val best = result.best!!
    assertEquals(exact(2027, 4, 3), best.value)
    assertEquals(OrderSource.OTHER_DATES, best.orderSource)
    assertEquals(Confidence.REVIEW, best.confidence)
  }

  @Test
  fun ambiguousExpiry_resolvedByMonthFirstEvidence() {
    val best = parse("MFG 08/25/2026 EXP 03/04/2027").best!!
    assertEquals(exact(2027, 3, 4), best.value)
  }

  @Test
  fun ambiguousExpiry_resolvedByChronology() {
    // Day-first: made 5 Jan, expires 3 Feb. Month-first would expire before it was made.
    val best = parse("MFG 05/01/2027 EXP 03/02/2027").best!!
    assertEquals(exact(2027, 2, 3), best.value)
    assertEquals(OrderSource.OTHER_DATES, best.orderSource)
  }

  @Test
  fun contradictoryContext_staysAmbiguous() {
    val result = parse("LOT 25/08/2026\nLOT 08/25/2026\nEXP 03/04/2027")
    val exp = result.candidates.single { it.label == DateLabel.EXPIRY }
    assertTrue(exp.value is ScannedDate.Ambiguous)
  }

  @Test
  fun sameDayAndMonth_isNotAmbiguous() {
    val best = parse("EXP 05/05/2027").best!!
    assertEquals(exact(2027, 5, 5), best.value)
    assertEquals(Confidence.CONFIDENT, best.confidence)
  }

  @Test
  fun monthFirstOnlyValidReading() {
    assertEquals(exact(2026, 12, 25), parse("EXP 12/25/2026").best!!.value)
  }

  // ---- Formats ---------------------------------------------------------------------------------

  @Test
  fun supportedFormats() {
    val expected = exact(2026, 12, 25)
    for (text in
      listOf(
        "EXP 25/12/2026",
        "EXP 25-12-2026",
        "EXP 25.12.2026",
        "EXP 2026-12-25",
        "EXP 2026/12/25",
        "EXP 25 DEC 2026",
        "EXP 25-DEC-2026",
        "EXP 25DEC2026",
        "EXP 25th December 2026",
        "EXP DEC 25 2026",
        "EXP Dec 25, 2026",
        "EXP 25/12/26",
        "EXP 25 DEC 26",
        "EXP 25 12 2026",
      )) {
      val best = parse(text).best
      assertEquals(text, expected, best?.value)
      assertEquals(text, DateLabel.EXPIRY, best?.label)
    }
  }

  @Test
  fun bestBeforeMonthYear_formats() {
    for (text in listOf("BEST BEFORE SEP 2027", "BEST BEFORE SEPT 2027", "BEST BEFORE September 2027", "BEST BEFORE 09/2027")) {
      assertEquals(text, ScannedDate.MonthOnly(YearMonth.of(2027, 9)), parse(text).best?.value)
    }
  }

  @Test
  fun expWithColon() {
    val best = parse("EXP: 18 OCT 2026").best!!
    assertEquals(exact(2026, 10, 18), best.value)
    assertEquals("EXP", best.labelText)
  }

  @Test
  fun labelVariants() {
    val cases =
      mapOf(
        "EXPIRY 25/12/2026" to DateLabel.EXPIRY,
        "Expiration date 25/12/2026" to DateLabel.EXPIRY,
        "Expires 25/12/2026" to DateLabel.EXPIRY,
        "Exp. 25/12/2026" to DateLabel.EXPIRY,
        "EXP25/12/2026" to DateLabel.EXPIRY,
        "Use-by 25/12/2026" to DateLabel.USE_BY,
        "use by: 25/12/2026" to DateLabel.USE_BY,
        "Best by 25/12/2026" to DateLabel.BEST_BEFORE,
        "Best before end 25/12/2026" to DateLabel.BEST_BEFORE,
        "BBE 25/12/2026" to DateLabel.BEST_BEFORE,
      )
    for ((text, label) in cases) assertEquals(text, label, parse(text).best?.label)
  }

  @Test
  fun productionLabelVariants() {
    for (text in
      listOf(
        "MFG 25/08/2026",
        "MFD: 25/08/2026",
        "Manufactured on 25/08/2026",
        "Date of manufacture 25/08/2026",
        "PACKED 25/08/2026",
        "Packed on: 25/08/2026",
        "PKD 25/08/2026",
        "Date of packing 25/08/2026",
      )) {
      val result = parse(text)
      assertTrue(text, result.candidates.isEmpty())
      assertEquals(text, exact(2026, 8, 25), result.productionDates.single().value)
    }
  }

  @Test
  fun labelWordsInsideOtherWords_areNotLabels() {
    // "EXPORT", "EXPRESS" and "PRODUCT" contain label prefixes but aren't labels.
    val result = parse("EXPORT QUALITY 25/12/2026\nPRODUCT OF INDIA")
    assertNull(result.best!!.label)
  }

  // ---- OCR noise ---------------------------------------------------------------------------------

  @Test
  fun ocrLetterDigitConfusions() {
    assertEquals(exact(2026, 12, 25), parse("EXP: 2S/12/2O26").best!!.value)
    assertEquals(exact(2026, 10, 18), parse("USE BY l8 OCT 2026").best!!.value)
    assertEquals(exact(2027, 3, 15), parse("Best Before: 15-O3-2027").best!!.value)
    assertEquals(exact(2026, 11, 20), parse("EXP 2O/11/2026").best!!.value)
    // After correction, 10/11 is a genuine day/month ambiguity.
    assertTrue(parse("EXP 1O/11/2026").best!!.value is ScannedDate.Ambiguous)
  }

  @Test
  fun ocrDigitsInsideMonthNames() {
    // Seen on device: ML Kit read "OCT" as "0CT".
    assertEquals(exact(2026, 10, 18), parse("USE BY 18 0CT 2026").best!!.value)
    assertEquals(exact(2026, 10, 18), parse("USE BY 180CT2026").best!!.value)
    assertEquals(exact(2026, 11, 5), parse("EXP 05 N0V 2026").best!!.value)
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 9)), parse("BB 5EP 2027").best!!.value)
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 7)), parse("BB JU1 2027").best!!.value)
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 6)), parse("BB JUN 2027").best!!.value)
  }

  @Test
  fun ocrWhitespaceAndPunctuationNoise() {
    for (text in listOf("EXP 25 /12/ 2026", "EXP 25./12./2026", "EXP:25.12.2026", "EXP 25 / 12 / 2026", "EXP 25—12—2026")) {
      assertEquals(text, exact(2026, 12, 25), parse(text).best?.value)
    }
  }

  @Test
  fun digitConfusionFix_leavesWordsAlone() {
    assertEquals("BEST BEFORE 18OCT2026", fixDigitConfusions("BEST BEFORE 18OCT2026"))
    assertEquals("BB 25/12/2026", fixDigitConfusions("BB 25/12/2026"))
    assertEquals("SEP 2027", fixDigitConfusions("SEP 2O27"))
    assertEquals("2026", fixDigitConfusions("2O26"))
  }

  // ---- No usable date ------------------------------------------------------------------------------

  @Test
  fun emptyOcr() {
    assertEquals(ScanOutcome.NO_TEXT, parse(RecognizedText.Empty).outcome)
    assertEquals(ScanOutcome.NO_TEXT, parse("  \n ").outcome)
  }

  @Test
  fun textWithoutDates() {
    val result = parse("INGREDIENTS: WHEAT FLOUR, SUGAR\nNET WT 500 G")
    assertEquals(ScanOutcome.NO_DATES, result.outcome)
    assertTrue(result.recognizedText.contains("WHEAT"))
  }

  @Test
  fun labelWithoutDate() {
    assertEquals(ScanOutcome.NO_DATES, parse("BEST BEFORE 6 MONTHS FROM MFG").outcome)
  }

  @Test
  fun unrelatedNumbers_areIgnored() {
    val result =
      parse(
        """
        NET WT 500 G   MRP RS 45.00 (INCL. OF ALL TAXES)
        FSSAI LIC NO 10012345000123   BATCH B2310
        CUSTOMER CARE 1800-123-4567   12:30
        EAN 8901234567890
        EXP 25/12/2026
        """.trimIndent()
      )
    assertEquals(listOf(exact(2026, 12, 25)), result.candidates.map { it.value })
    assertTrue(result.rejected.isEmpty())
  }

  @Test
  fun implausibleYears_areNotDates() {
    assertEquals(ScanOutcome.NO_DATES, parse("REF 12/10/1975").outcome)
    assertEquals(ScanOutcome.NO_DATES, parse("CODE 12/10/2099").outcome)
  }

  // ---- Unlabelled dates ------------------------------------------------------------------------

  @Test
  fun dateWithoutLabel_isProposedForReview() {
    val best = parse("25/12/2026").best!!
    assertNull(best.label)
    assertEquals(exact(2026, 12, 25), best.value)
    assertEquals(Confidence.REVIEW, best.confidence)
  }

  @Test
  fun unlabelledDateBesideManufactureDate_isProposedForReview() {
    val result = parse("MFG 14/08/2026\n14/02/2027")
    assertEquals(exact(2027, 2, 14), result.best!!.value)
    assertEquals(Confidence.REVIEW, result.best!!.confidence)
  }

  @Test
  fun manufactureDateRepeatedWithoutLabel_isNotProposed() {
    val result = parse("MFG 14/08/2026\nLOT A1 14/08/2026")
    assertTrue(result.candidates.isEmpty())
    assertEquals(ScanOutcome.ONLY_PRODUCTION_DATES, result.outcome)
  }

  @Test
  fun unlabelledDates_latestFirst() {
    val result = parse("14/08/2026\n14/02/2027")
    assertEquals(exact(2027, 2, 14), result.best!!.value)
  }

  // ---- Calendar edge cases ---------------------------------------------------------------------

  @Test
  fun alreadyPassedDate_isStillProposed() {
    val best = parse("EXP 30/09/2026").best!!
    assertEquals(exact(2026, 9, 30), best.value)
    assertTrue(best.exactDate!!.isBefore(today))
    assertEquals(Confidence.CONFIDENT, best.confidence)
  }

  @Test
  fun leapYears() {
    assertEquals(exact(2028, 2, 29), parse("EXP 29/02/2028").best!!.value)
    assertEquals(ScanOutcome.ONLY_INVALID_DATES, parse("EXP 29/02/2027").outcome)
    assertEquals(exact(2028, 2, 29), parse("EXP 29 FEB 2028").best!!.value)
  }

  @Test
  fun invalidCalendarDates_areRejected() {
    for (text in listOf("EXP 31/04/2027", "EXP 2027-02-30", "EXP 31 JUN 2027", "EXP 30 FEB 2028")) {
      val result = parse(text)
      assertEquals(text, ScanOutcome.ONLY_INVALID_DATES, result.outcome)
      assertEquals(text, DateLabel.EXPIRY, result.rejected.single().label)
    }
  }

  @Test
  fun invalidDateDoesNotHideValidOne() {
    val result = parse("EXP 31/02/2027\nBEST BEFORE 15 MAR 2027")
    assertEquals(exact(2027, 3, 15), result.best!!.value)
    assertEquals(1, result.rejected.size)
    assertEquals(ScanOutcome.FOUND, result.outcome)
  }

  // ---- Layout ----------------------------------------------------------------------------------

  private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int) =
    TextLine(text, TextBounds(left, top, right, bottom))

  @Test
  fun labelAndDateColumns_matchedByRowNotReadingOrder() {
    // OCR returned the label column first, then the date column in the wrong vertical order.
    val text =
      RecognizedText(
        listOf(
          line("MFG:", 0, 0, 60, 20),
          line("EXP:", 0, 40, 60, 60),
          line("14/02/2027", 100, 40, 260, 60),
          line("14/08/2026", 100, 0, 260, 20),
        )
      )
    val result = parse(text)
    assertEquals(exact(2027, 2, 14), result.candidates.single().value)
    assertEquals(DateLabel.EXPIRY, result.candidates.single().label)
    assertEquals(exact(2026, 8, 14), result.productionDates.single().value)
  }

  @Test
  fun labelAboveDate_inSeparateBlock() {
    val text = RecognizedText(listOf(line("BEST BEFORE", 0, 0, 200, 20), line("15/03/2027", 10, 28, 150, 48)))
    val best = parse(text).best!!
    assertEquals(DateLabel.BEST_BEFORE, best.label)
    assertEquals(LabelPlacement.NEARBY, best.labelPlacement)
  }

  @Test
  fun distantLabel_isNotAssociated() {
    val text = RecognizedText(listOf(line("MFG", 0, 0, 60, 20), line("14/02/2027", 600, 900, 760, 920)))
    val result = parse(text)
    assertNull(result.best!!.label)
  }

  @Test
  fun labelToTheRightOfDate_isNotAssociated() {
    val text = RecognizedText(listOf(line("14/02/2027", 0, 0, 160, 20), line("MFG", 300, 0, 360, 20)))
    assertNull(parse(text).best!!.label)
  }

  @Test
  fun dateSplitAcrossLines() {
    val best = parse("BEST BEFORE SEP\n2027").best!!
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 9)), best.value)
    assertEquals(DateLabel.BEST_BEFORE, best.label)

    val dayMonthYear = parse("USE BY 18 OCT\n2026").best!!
    assertEquals(exact(2026, 10, 18), dayMonthYear.value)
  }

  @Test
  fun readingOrderLabel_tooFarAway_isNotAssociated() {
    val result = parse("EXP\nA\nB\nC\nD\n25/12/2026")
    assertNull(result.best!!.label)
  }

  // ---- Determinism -----------------------------------------------------------------------------

  @Test
  fun resultIndependentOfDeviceTimeZone() {
    val text = "MFG: 25/08/2026\nEXP: 03/04/2027\nBB SEP 2027\nUSE BY 18 OCT 2026"
    val original = TimeZone.getDefault()
    try {
      val results =
        listOf("Pacific/Kiritimati", "Pacific/Pago_Pago", "UTC", "Asia/Kathmandu").map {
          TimeZone.setDefault(TimeZone.getTimeZone(it))
          parse(text)
        }
      assertTrue(results.all { it == results.first() })
    } finally {
      TimeZone.setDefault(original)
    }
  }

  @Test
  fun deterministic() {
    val text = "MFG 14/08/2026 EXP 14/02/2027\nBEST BEFORE 25 OCT 2026\n03/04/2027"
    assertEquals(parse(text), parse(text))
  }

  @Test
  fun recognizedTextIsKept() {
    assertEquals("EXP 25/12/2026\nLOT 42", parse("EXP 25/12/2026\nLOT 42").recognizedText)
    assertFalse(parse("EXP 25/12/2026").recognizedText.isBlank())
  }

  // ---- M4: relative dates, USE BEFORE, two-digit years, MM/YY ---------------------------------

  /** A label followed by a duration describes a relative date; it must not claim the MFG/PKD date. */
  @Test
  fun relativeBestBefore_neverTurnsAProductionDateIntoACandidate() {
    for (text in
      listOf(
        "BEST BEFORE 6 MONTHS FROM PKD 08/2026",
        "BEST BEFORE 9 MONTHS FROM MFG 12/08/2026",
        "Best before: 12 months from manufacture. MFD 05/2026",
        "EXP: 24 MTHS FROM MFD 01/08/2026",
        "USE BEFORE 18 MONTHS FROM PACKAGING PKD 12/08/2026",
        "BEST BEFORE WITHIN 6 MONTHS OF PKD 08/2026",
      )) {
      val result = parse(text)
      assertTrue(text, result.candidates.isEmpty())
      assertEquals(text, 1, result.productionDates.size)
      assertEquals(text, ScanOutcome.ONLY_PRODUCTION_DATES, result.outcome)
    }
  }

  @Test
  fun relativeLabelOnItsOwnLine_productionDateBelowIsStillProduction() {
    val result = parse("BEST BEFORE 6 MONTHS FROM PKD\nPKD 12/08/2026")
    assertTrue(result.candidates.isEmpty())
    assertEquals(DateLabel.PACKED, result.productionDates.single().label)
  }

  @Test
  fun relativePhrase_doesNotStopARealExpiryElsewhere() {
    val result = parse("BEST BEFORE 6 MONTHS FROM MFG\nMFG 25/08/2026 EXP 25/02/2027")
    assertEquals(exact(2027, 2, 25), result.best!!.value)
    assertEquals(DateLabel.EXPIRY, result.best!!.label)
  }

  @Test
  fun numbersThatAreNotDurations_keepTheLabel() {
    // "6 MAR" is a date, not "6 months".
    assertEquals(exact(2027, 3, 6), parse("BEST BEFORE 6 MAR 2027").best!!.value)
    assertEquals(DateLabel.BEST_BEFORE, parse("BEST BEFORE 6 MAR 2027").best!!.label)
  }

  @Test
  fun useBefore_isAUseByLabel() {
    for (text in listOf("USE BEFORE 18/10/2026", "Use Before: 18 Oct 2026", "USE BEF 18.10.2026")) {
      val best = parse(text).best!!
      assertEquals(text, exact(2026, 10, 18), best.value)
      assertEquals(text, DateLabel.USE_BY, best.label)
      assertEquals(text, Confidence.CONFIDENT, best.confidence)
    }
  }

  @Test
  fun twoDigitYear_isReadAs20xx_butAlwaysNeedsReview() {
    for (text in listOf("EXP 25/12/26", "EXP 25 DEC 26", "EXP 25-12-26")) {
      val best = parse(text).best!!
      assertEquals(text, exact(2026, 12, 25), best.value)
      assertTrue(text, best.shortYear)
      assertEquals(text, Confidence.REVIEW, best.confidence)
    }
    val fourDigit = parse("EXP 25/12/2026").best!!
    assertFalse(fourDigit.shortYear)
    assertEquals(Confidence.CONFIDENT, fourDigit.confidence)
  }

  @Test
  fun twoDigitYear_flagSurvivesOrderResolvedFromOtherDates() {
    val best = parse("MFG 25/08/26 EXP 03/04/27").best!!
    assertEquals(exact(2027, 4, 3), best.value)
    assertEquals(OrderSource.OTHER_DATES, best.orderSource)
    assertTrue(best.shortYear)
  }

  @Test
  fun labelledMonthAndTwoDigitYear_isAMonthToClarify() {
    val exp = parse("EXP 08/26").best!!
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2026, 8)), exp.value)
    assertTrue(exp.shortYear)
    assertEquals(Confidence.CLARIFY, exp.confidence)
    assertNull(exp.exactDate)

    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 9)), parse("BEST BEFORE 09/27").best!!.value)
  }

  @Test
  fun unlabelledMonthAndTwoDigitYear_isNotADate() {
    for (text in listOf("08/26", "NET WT 1/25 KG", "SERVES 3/4", "Ratio 10/20")) {
      assertTrue(text, parse(text).candidates.isEmpty())
    }
  }

  @Test
  fun monthAndTwoDigitYear_productionAndExpiry() {
    val result = parse("MFG 08/26 EXP 07/27")
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2027, 7)), result.best!!.value)
    assertEquals(ScannedDate.MonthOnly(YearMonth.of(2026, 8)), result.productionDates.single().value)
  }

  @Test
  fun monthYearPatterns_neverSplitAFullDate() {
    for (text in listOf("EXP 25/12/26", "EXP 12/2026", "EXP 25/12/2026")) {
      assertTrue(text, parse(text).candidates.none { it.value is ScannedDate.MonthOnly && it.value != ScannedDate.MonthOnly(YearMonth.of(2026, 12)) })
    }
    assertEquals(exact(2026, 12, 25), parse("EXP 25/12/26").best!!.value)
  }

  @Test
  fun sameDatePrintedTwice_isOneCandidate() {
    val result = parse("EXP 25/12/2026\nBEST BEFORE 25.12.2026\n25/12/2026")
    assertEquals(1, result.candidates.size)
    assertEquals(exact(2026, 12, 25), result.best!!.value)
  }

  /** ML Kit may return blocks out of reading order; layout, not list order, pairs them. */
  @Test
  fun outOfOrderLines_arePairedByPosition() {
    val text =
      RecognizedText(
        listOf(
          TextLine("25/02/2027", TextBounds(220, 200, 400, 230)),
          TextLine("25/08/2026", TextBounds(220, 100, 400, 130)),
          TextLine("EXP", TextBounds(100, 200, 180, 230)),
          TextLine("MFG", TextBounds(100, 100, 180, 130)),
        )
      )
    val result = parse(text)
    assertEquals(exact(2027, 2, 25), result.best!!.value)
    assertEquals(DateLabel.EXPIRY, result.best!!.label)
    assertEquals(exact(2026, 8, 25), result.productionDates.single().value)
  }
}
