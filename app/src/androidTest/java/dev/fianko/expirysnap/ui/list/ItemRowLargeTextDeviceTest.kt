package dev.fianko.expirysnap.ui.list

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A list row at 200% system text on a phone-width screen: the date must be shown in full, never
 * cut to "Oct 1…", with the status moved below it. Renders the row alone; no app data is touched.
 */
@RunWith(AndroidJUnit4::class)
class ItemRowLargeTextDeviceTest {
  @get:Rule val compose = createComposeRule()

  private val today = LocalDate.of(2026, 10, 14)
  private val item =
    FoodItem(id = 1, name = "Greek yogurt with honey", date = today.minusDays(1), dateType = DateType.EXPIRY, createdAt = Instant.EPOCH)

  private fun showRow(fontScale: Float) {
    compose.setContent {
      val density = LocalDensity.current
      CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
        ExpirySnapTheme { ItemRow(item, today, onClick = {}, actions = ItemRowActions({}, {}, {}, {})) }
      }
    }
  }

  private fun SemanticsNodeInteraction.isEllipsized(): Boolean {
    val results = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
    val layout = results.single()
    return (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
  }

  @Test
  fun doubleSizeText_showsTheWholeNameAndDate_withStatusBelow() {
    showRow(fontScale = 2f)
    val name = compose.onNode(hasText(item.name), useUnmergedTree = true)
    val date = compose.onNode(hasText("Expiry ·", substring = true), useUnmergedTree = true)
    val status = compose.onNode(hasText("Expired 1 day ago"), useUnmergedTree = true)

    date.assertIsDisplayed()
    assertFalse("date line is cut short", date.isEllipsized())
    assertFalse("name is cut short", name.isEllipsized())
    assertTrue("status sits under the date", status.getUnclippedBoundsInRoot().top >= date.getUnclippedBoundsInRoot().bottom)
  }

  @Test
  fun normalText_keepsTheStatusBesideTheDate() {
    showRow(fontScale = 1f)
    val date = compose.onNode(hasText("Expiry ·", substring = true), useUnmergedTree = true)
    val status = compose.onNode(hasText("Expired 1 day ago"), useUnmergedTree = true)
    assertFalse(date.isEllipsized())
    assertTrue("status is beside the text", status.getUnclippedBoundsInRoot().left > date.getUnclippedBoundsInRoot().left)
  }
}
