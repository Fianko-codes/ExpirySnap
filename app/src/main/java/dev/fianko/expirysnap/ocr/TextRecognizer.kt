package dev.fianko.expirysnap.ocr

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.fianko.expirysnap.domain.scan.RecognizedText
import dev.fianko.expirysnap.domain.scan.TextBounds
import dev.fianko.expirysnap.domain.scan.TextLine
import java.io.Closeable
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Reads printed text from a captured image, entirely on the device. */
interface TextRecognizer : Closeable {
  /** Recognises text in [image] and always closes it, including on failure or cancellation. */
  suspend fun recognize(image: ImageProxy): RecognizedText
}

/** ML Kit's bundled Latin-script model: no network, no model download, no API key. */
class MlKitTextRecognizer : TextRecognizer {
  private val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

  @OptIn(ExperimentalGetImage::class)
  override suspend fun recognize(image: ImageProxy): RecognizedText {
    val task =
      try {
        val mediaImage = image.image ?: throw IllegalStateException("Captured image has no buffer")
        // ML Kit reads the JPEG directly and applies the rotation, so no bitmap is decoded here.
        client.process(InputImage.fromMediaImage(mediaImage, image.imageInfo.rotationDegrees))
      } catch (e: Throwable) {
        image.close()
        throw e
      }
    // ML Kit keeps reading the image until its task ends, even if this coroutine is cancelled
    // first (the scanner closed mid-scan), so the image is released only then: never earlier,
    // and never left open.
    task.addOnCompleteListener { image.close() }
    return task.awaitResult().toRecognizedText()
  }

  /** Recognises an already-prepared image; also used by on-device tests with rendered bitmaps. */
  suspend fun recognize(input: InputImage): RecognizedText = client.process(input).awaitResult().toRecognizedText()

  override fun close() = client.close()
}

private suspend fun com.google.android.gms.tasks.Task<Text>.awaitResult(): Text =
  suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
  }

private fun Text.toRecognizedText(): RecognizedText =
  RecognizedText(
    textBlocks.flatMap { block ->
      block.lines.map { line ->
        TextLine(
          text = line.text,
          bounds = line.boundingBox?.let { TextBounds(it.left, it.top, it.right, it.bottom) },
        )
      }
    }
  )
