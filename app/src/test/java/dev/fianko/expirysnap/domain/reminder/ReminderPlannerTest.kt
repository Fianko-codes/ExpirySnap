package dev.fianko.expirysnap.domain.reminder

import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.ON_DATE
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.ONE_DAY
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.SEVEN_DAYS
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold.THREE_DAYS
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPlannerTest {

  private val today: LocalDate = LocalDate.of(2026, 10, 14)
  private val all = ReminderThreshold.entries.toSet()

  private fun item(id: Long, daysAway: Long, type: DateType = DateType.USE_BY, status: ItemStatus = ItemStatus.ACTIVE, name: String = "Item $id") =
    FoodItem(id = id, name = name, date = today.plusDays(daysAway), dateType = type, status = status, createdAt = Instant.EPOCH)

  private fun due(vararg items: FoodItem, enabled: Set<ReminderThreshold> = all, on: LocalDate = today) =
    dueReminders(items.toList(), on, enabled)

  @Test
  fun defaults_areDisabledWithThreeAndOneDay() {
    val settings = ReminderSettings()
    assertEquals(false, settings.enabled)
    assertEquals(setOf(THREE_DAYS, ONE_DAY), settings.thresholds)
  }

  @Test
  fun dateSevenDaysAway_usesSevenDayThreshold() {
    assertEquals(SEVEN_DAYS, due(item(1, 7)).single().threshold)
    assertEquals(7, due(item(1, 7)).single().daysRemaining)
  }

  @Test
  fun dateThreeDaysAway_usesThreeDayThreshold() {
    assertEquals(THREE_DAYS, due(item(1, 3)).single().threshold)
  }

  @Test
  fun dateOneDayAway_usesOneDayThreshold() {
    assertEquals(ONE_DAY, due(item(1, 1)).single().threshold)
  }

  @Test
  fun dateIsToday_usesOnDateThreshold() {
    val reminder = due(item(1, 0)).single()
    assertEquals(ON_DATE, reminder.threshold)
    assertEquals(0, reminder.daysRemaining)
  }

  @Test
  fun datePassed_neverProducesReminder() {
    assertTrue(due(item(1, -1), item(2, -30)).isEmpty())
  }

  @Test
  fun dateBeyondEveryThreshold_producesNothing() {
    assertTrue(due(item(1, 8)).isEmpty())
    assertTrue(due(item(1, 4), enabled = setOf(THREE_DAYS, ONE_DAY)).isEmpty())
  }

  @Test
  fun multipleEnabledThresholds_pickClosestReachedOne() {
    assertEquals(SEVEN_DAYS, applicableThreshold(5, all))
    assertEquals(THREE_DAYS, applicableThreshold(2, all))
    assertEquals(THREE_DAYS, applicableThreshold(2, setOf(SEVEN_DAYS, THREE_DAYS)))
    assertEquals(ONE_DAY, applicableThreshold(0, setOf(THREE_DAYS, ONE_DAY)))
  }

  @Test
  fun noThresholdsEnabled_producesNothing() {
    assertNull(applicableThreshold(1, emptySet()))
    assertTrue(due(item(1, 0), item(2, 1), item(3, 7), enabled = emptySet()).isEmpty())
  }

  @Test
  fun delayedCheck_missedEarlierThreshold_usesMostRelevantOne() {
    // The 7- and 3-day checks never ran (phone off); with 1 day left only the 1-day reminder applies.
    val reminder = due(item(1, 1), enabled = setOf(SEVEN_DAYS, THREE_DAYS, ONE_DAY)).single()
    assertEquals(ONE_DAY, reminder.threshold)
  }

  @Test
  fun delayedCheck_pastLastEnabledThreshold_stillRemindsUntilTheDate() {
    // Only 7 days enabled, item added 2 days before its date: the 7-day reminder still applies.
    assertEquals(SEVEN_DAYS, due(item(1, 2), enabled = setOf(SEVEN_DAYS)).single().threshold)
  }

  @Test
  fun consumedAndDiscardedItems_areExcluded() {
    val result = due(item(1, 1, status = ItemStatus.CONSUMED), item(2, 1, status = ItemStatus.DISCARDED), item(3, 1))
    assertEquals(listOf(3L), result.map { it.item.id })
  }

  @Test
  fun restoredItem_isEligibleAgain() {
    val consumed = item(1, 3, status = ItemStatus.CONSUMED)
    assertTrue(due(consumed).isEmpty())
    assertEquals(THREE_DAYS, due(consumed.copy(status = ItemStatus.ACTIVE)).single().threshold)
  }

  @Test
  fun editedDate_isEvaluatedAgainstNewDate() {
    val original = item(1, 3)
    assertEquals(THREE_DAYS, due(original).single().threshold)
    val edited = original.copy(date = today.plusDays(1))
    val reminder = due(edited).single()
    assertEquals(ONE_DAY, reminder.threshold)
    assertEquals(today.plusDays(1), reminder.item.date)
  }

  @Test
  fun results_areNearestFirstThenByName() {
    val result = due(item(1, 3, name = "banana"), item(2, 0, name = "Milk"), item(3, 3, name = "Apple"))
    assertEquals(listOf(2L, 3L, 1L), result.map { it.item.id })
  }

  @Test
  fun leapYear_countsFebruary29() {
    val leapToday = LocalDate.of(2028, 2, 27)
    val leapItem = FoodItem(id = 1, name = "Cheese", date = LocalDate.of(2028, 3, 1), dateType = DateType.EXPIRY, createdAt = Instant.EPOCH)
    val reminder = dueReminders(listOf(leapItem), leapToday, all).single()
    assertEquals(3, reminder.daysRemaining)
    assertEquals(THREE_DAYS, reminder.threshold)

    val plainToday = LocalDate.of(2027, 2, 26)
    val plainItem = leapItem.copy(date = LocalDate.of(2027, 3, 1))
    assertEquals(3, dueReminders(listOf(plainItem), plainToday, all).single().daysRemaining)
  }

  @Test
  fun daylightSavingTransition_countsCalendarDays() {
    // Europe/Berlin springs forward on 2026-03-29 and falls back on 2026-10-25.
    val zone = ZoneId.of("Europe/Berlin")
    val springDay = LocalDate.now(Clock.fixed(Instant.parse("2026-03-28T23:30:00Z"), zone)) // 00:30 local, 29 March
    assertEquals(LocalDate.of(2026, 3, 29), springDay)
    val springItem = FoodItem(id = 1, name = "Milk", date = LocalDate.of(2026, 4, 1), dateType = DateType.USE_BY, createdAt = Instant.EPOCH)
    assertEquals(3, dueReminders(listOf(springItem), springDay, all).single().daysRemaining)

    val autumnDay = LocalDate.now(Clock.fixed(Instant.parse("2026-10-25T00:30:00Z"), zone)) // inside the repeated hour
    assertEquals(LocalDate.of(2026, 10, 25), autumnDay)
    val autumnItem = springItem.copy(date = LocalDate.of(2026, 10, 26))
    assertEquals(ONE_DAY, dueReminders(listOf(autumnItem), autumnDay, all).single().threshold)
  }

  @Test
  fun timeZoneChange_movesTodayByCalendarDate() {
    // The same instant is still 14 October in New York but already 15 October in Tokyo.
    val instant = Instant.parse("2026-10-14T20:00:00Z")
    val newYork = LocalDate.now(Clock.fixed(instant, ZoneId.of("America/New_York")))
    val tokyo = LocalDate.now(Clock.fixed(instant, ZoneId.of("Asia/Tokyo")))
    val item = item(1, 3)

    assertEquals(3, dueReminders(listOf(item), newYork, all).single().daysRemaining)
    val afterTravel = dueReminders(listOf(item), tokyo, all).single()
    assertEquals(2, afterTravel.daysRemaining)
    assertEquals(THREE_DAYS, afterTravel.threshold)
  }

  @Test
  fun reminderHorizon_coversLargestEnabledThreshold() {
    assertEquals(today.plusDays(7), reminderHorizon(today, all))
    assertEquals(today.plusDays(3), reminderHorizon(today, setOf(THREE_DAYS, ONE_DAY)))
    assertEquals(today, reminderHorizon(today, emptySet()))
  }

  @Test
  fun reminderMessage_singleForOneGroupedForSeveral() {
    assertNull(reminderMessage(emptyList()))
    val one = due(item(1, 3))
    assertEquals(ReminderMessage.Single(one.single()), reminderMessage(one))

    val several = due(item(1, 3, name = "Yogurt"), item(2, 1, name = "Bread"), item(3, 0, name = "Milk"))
    val grouped = reminderMessage(several) as ReminderMessage.Grouped
    assertEquals(listOf("Milk", "Bread", "Yogurt"), grouped.reminders.map { it.item.name })
  }
}
