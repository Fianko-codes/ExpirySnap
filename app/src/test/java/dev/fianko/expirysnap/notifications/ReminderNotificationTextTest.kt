package dev.fianko.expirysnap.notifications

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class ReminderNotificationTextTest {

  private val resources = ApplicationProvider.getApplicationContext<Context>().resources
  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  private fun reminder(name: String, daysAway: Int, type: DateType, id: Long = 1) =
    DueReminder(
      item = FoodItem(id = id, name = name, date = today.plusDays(daysAway.toLong()), dateType = type, createdAt = Instant.EPOCH),
      threshold = ReminderThreshold.THREE_DAYS,
      daysRemaining = daysAway,
    )

  private fun single(name: String, daysAway: Int, type: DateType) =
    reminderNotificationText(resources, ReminderMessage.Single(reminder(name, daysAway, type)), Locale.US)

  @Test
  fun useBy_countsDownAndStatesRecordedDate() {
    val text = single("Greek yogurt", 3, DateType.USE_BY)
    assertEquals("Greek yogurt has 3 days remaining", text.title)
    assertEquals("Its recorded use-by date is October 17.", text.body)
  }

  @Test
  fun useBy_singularAndToday() {
    assertEquals("Milk has 1 day remaining", single("Milk", 1, DateType.USE_BY).title)
    val today = single("Milk", 0, DateType.USE_BY)
    assertEquals("Milk's use-by date is today", today.title)
    assertEquals("Its recorded use-by date is October 14.", today.body)
  }

  @Test
  fun expiry_usesExpiryWording() {
    assertEquals("Its recorded expiry date is October 21.", single("Ham", 7, DateType.EXPIRY).body)
    assertEquals("Ham's expiry date is today", single("Ham", 0, DateType.EXPIRY).title)
  }

  @Test
  fun bestBefore_isAboutQualityNotSafety() {
    val tomorrow = single("Bread", 1, DateType.BEST_BEFORE)
    assertEquals("Bread's best-before date is tomorrow", tomorrow.title)
    assertEquals("Review this item's recorded quality date.", tomorrow.body)
    assertEquals("Bread's best-before date is in 3 days", single("Bread", 3, DateType.BEST_BEFORE).title)
    assertEquals("Bread's best-before date is today", single("Bread", 0, DateType.BEST_BEFORE).title)
  }

  @Test
  fun bestBefore_differsFromUseByAndAvoidsSafetyClaims() {
    for (days in listOf(0, 1, 3, 7)) {
      val bestBefore = single("Bread", days, DateType.BEST_BEFORE)
      val useBy = single("Bread", days, DateType.USE_BY)
      assertFalse(bestBefore.title == useBy.title && bestBefore.body == useBy.body)
      val wording = (bestBefore.title + " " + bestBefore.body).lowercase()
      for (alarming in listOf("safe", "expire", "spoil", "remaining", "throw", "unsafe", "danger")) {
        assertFalse("'$alarming' in: $wording", alarming in wording)
      }
    }
  }

  @Test
  fun grouped_summarizesCountAndListsItemsNearestFirst() {
    val message =
      ReminderMessage.Grouped(
        listOf(
          reminder("Milk", 0, DateType.USE_BY, id = 1),
          reminder("Bread", 1, DateType.BEST_BEFORE, id = 2),
          reminder("Greek yogurt", 3, DateType.EXPIRY, id = 3),
        )
      )
    val text = reminderNotificationText(resources, message, Locale.US)
    assertEquals("3 food dates are approaching", text.title)
    assertEquals("Check your saved items in ExpirySnap.", text.body)
    assertEquals(
      listOf("Milk · use-by date today", "Bread · best-before date tomorrow", "Greek yogurt · expiry date in 3 days"),
      text.lines,
    )
    assertEquals(0, text.hiddenCount)
  }

  @Test
  fun grouped_showsAtMostFiveLines() {
    val message = ReminderMessage.Grouped((1..7).map { reminder("Item $it", 2, DateType.USE_BY, id = it.toLong()) })
    val text = reminderNotificationText(resources, message, Locale.US)
    assertEquals("7 food dates are approaching", text.title)
    assertEquals(MAX_GROUP_LINES, text.lines.size)
    assertEquals(2, text.hiddenCount)
  }

  @Test
  fun dates_followTheLocale() {
    val text = reminderNotificationText(resources, ReminderMessage.Single(reminder("Milk", 3, DateType.USE_BY)), Locale.UK)
    assertEquals("Its recorded use-by date is 17 October.", text.body)
  }
}
