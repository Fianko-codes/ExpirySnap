package dev.fianko.expirysnap.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.mlkit.vision.common.InputImage
import dev.fianko.expirysnap.domain.scan.DateLabel
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.scan.ScanOutcome
import dev.fianko.expirysnap.domain.scan.ScannedDate
import dev.fianko.expirysnap.domain.scan.parseScannedDates
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real on-device ML Kit model and the date parser on rendered label images. This checks
 * OCR + parsing on device hardware without the camera; camera capture itself needs a manual test.
 */
@RunWith(AndroidJUnit4::class)
class OcrPipelineDeviceTest {
  private val recognizer = MlKitTextRecognizer()
  private val today = LocalDate.of(2026, 10, 14)

  @After
  fun tearDown() = recognizer.close()

  private fun label(vararg lines: String, width: Int = 900): Bitmap {
    val paint =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 56f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
      }
    val lineHeight = 90
    val bitmap = Bitmap.createBitmap(width, 80 + lines.size * lineHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.WHITE)
    lines.forEachIndexed { i, text -> canvas.drawText(text, 40f, 90f + i * lineHeight, paint) }
    return bitmap
  }

  private fun scan(bitmap: Bitmap, rotationDegrees: Int = 0): DateScanResult = runBlocking {
    val text = recognizer.recognize(InputImage.fromBitmap(bitmap, rotationDegrees))
    parseScannedDates(text, today)
  }

  @Test
  fun manufactureAndExpiry_proposesExpiryOnly() {
    val result = scan(label("MFG: 14/08/2026", "EXP: 14/02/2027"))
    assertEquals(result.recognizedText, ScannedDate.Exact(LocalDate.of(2027, 2, 14)), result.best?.value)
    assertEquals(DateLabel.EXPIRY, result.best?.label)
    assertEquals(ScannedDate.Exact(LocalDate.of(2026, 8, 14)), result.productionDates.single().value)
  }

  @Test
  fun useByWithMonthName() {
    val result = scan(label("USE BY 18 OCT 2026"))
    assertEquals(result.recognizedText, ScannedDate.Exact(LocalDate.of(2026, 10, 18)), result.best?.value)
    assertEquals(DateLabel.USE_BY, result.best?.label)
  }

  @Test
  fun bestBeforeMonthOnly() {
    val result = scan(label("BEST BEFORE SEP 2027"))
    assertEquals(result.recognizedText, ScannedDate.MonthOnly(YearMonth.of(2027, 9)), result.best?.value)
  }

  @Test
  fun ambiguousDate_staysAmbiguous() {
    val result = scan(label("EXP: 03/04/2027"))
    assertTrue(result.recognizedText, result.best?.value is ScannedDate.Ambiguous)
  }

  @Test
  fun sidewaysLabel_isReadUsingRotation() {
    val upright = label("EXP 25/12/2026")
    val sideways =
      Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, android.graphics.Matrix().apply { postRotate(90f) }, true)
    // The image must be turned a further 270° clockwise to be upright again.
    val result = scan(sideways, rotationDegrees = 270)
    assertEquals(result.recognizedText, ScannedDate.Exact(LocalDate.of(2026, 12, 25)), result.best?.value)
  }

  @Test
  fun blankImage_hasNoText() {
    assertEquals(ScanOutcome.NO_TEXT, scan(label()).outcome)
  }

  @Test
  fun heavilyBlurredImage_doesNotCrash() {
    val sharp = label("EXP 25/12/2026")
    // Downscale then upscale to destroy detail, like a badly out-of-focus photo.
    val tiny = Bitmap.createScaledBitmap(sharp, sharp.width / 24, sharp.height / 24, true)
    val blurred = Bitmap.createScaledBitmap(tiny, sharp.width, sharp.height, true)
    val result = scan(blurred)
    // Whatever is read, nothing is ever saved from here; the outcome just has to be well-formed.
    assertTrue(result.outcome in ScanOutcome.entries)
  }

  @Test
  fun largeImage_isProcessed() {
    val result = scan(label("BEST BEFORE 2027-03-15", width = 4000))
    assertEquals(result.recognizedText, ScannedDate.Exact(LocalDate.of(2027, 3, 15)), result.best?.value)
  }
}
