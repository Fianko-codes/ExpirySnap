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
  override suspend fun recognize(image: ImageProxy): RecognizedText =
    image.use { proxy ->
      val mediaImage = proxy.image ?: throw IllegalStateException("Captured image has no buffer")
      // ML Kit reads the JPEG directly and applies the rotation, so no bitmap is decoded here. The
      // image must stay open until processing completes, which `use` guarantees.
      recognize(InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees))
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
