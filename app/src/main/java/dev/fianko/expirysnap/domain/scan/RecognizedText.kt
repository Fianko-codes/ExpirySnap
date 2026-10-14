package dev.fianko.expirysnap.domain.scan

/** A box in image pixels, in the upright (rotation-corrected) image. */
data class TextBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
  val height: Int
    get() = bottom - top
}

/** One recognised line. [bounds] is null when the layout is unknown. */
data class TextLine(val text: String, val bounds: TextBounds? = null)

/** OCR output in reading order (text blocks in order, lines in order within each block). */
data class RecognizedText(val lines: List<TextLine>) {
  val isBlank: Boolean
    get() = lines.all { it.text.isBlank() }

  val fullText: String
    get() = lines.joinToString("\n") { it.text }

  companion object {
    val Empty = RecognizedText(emptyList())

    /** Plain text without layout, one entry per line; used by tests and text-only sources. */
    fun of(text: String): RecognizedText = RecognizedText(text.lines().map { TextLine(it) })
  }
}
