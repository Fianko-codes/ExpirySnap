package dev.fianko.expirysnap.domain

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemListTest {
  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  private fun item(
    id: Long,
    name: String,
    offsetDays: Long,
    status: ItemStatus = ItemStatus.ACTIVE,
    type: DateType = DateType.EXPIRY,
    updatedAtMinutes: Long = 0,
  ) =
    FoodItem(
      id = id,
      name = name,
      date = today.plusDays(offsetDays),
      dateType = type,
      status = status,
      createdAt = Instant.parse("2026-10-01T00:00:00Z"),
      updatedAt = Instant.parse("2026-10-01T00:00:00Z").plusSeconds(updatedAtMinutes * 60),
    )

  private val sample =
    listOf(
      item(1, "Yogurt", 10),
      item(2, "Milk", -2),
      item(3, "Bread", 0),
      item(4, "Eggs", 3),
      item(5, "Cheese", 4),
      item(6, "Juice", -5, ItemStatus.CONSUMED, updatedAtMinutes = 10),
      item(7, "Ham", 1, ItemStatus.DISCARDED),
      item(8, "Soup", -1, ItemStatus.CONSUMED, updatedAtMinutes = 20),
    )

  private fun ItemListContent.ids(): List<Long> = sections.flatMap { s -> s.items.map { it.id } }

  private fun ItemListContent.kinds(): List<SectionKind> = sections.map { it.kind }

  private fun ItemListContent.kindOf(id: Long): SectionKind? =
    sections.firstOrNull { s -> s.items.any { it.id == id } }?.kind

  @Test
  fun emptyInputProducesEmptyContentForEveryFilter() {
    for (filter in ItemFilter.values()) {
      val content = buildItemList(emptyList(), today, filter, "")
      assertTrue("filter $filter", content.sections.isEmpty())
      assertTrue("filter $filter", content.isEmpty)
      assertEquals(0, content.totalItems)
      assertEquals(FilterCounts(0, 0, 0, 0), content.counts)
    }
  }

  @Test
  fun countsReflectAllItemsRegardlessOfFilter() {
    val content = buildItemList(sample, today, ItemFilter.ACTIVE, "")
    assertEquals(FilterCounts(active = 5, expired = 1, consumed = 2, discarded = 1), content.counts)
    assertEquals(8, content.totalItems)
    assertEquals(1, content.counts[ItemFilter.EXPIRED])
  }

  @Test
  fun activeItemsAreGroupedByExpiryStatusNearestFirst() {
    val content = buildItemList(sample, today, ItemFilter.ACTIVE, "")
    assertEquals(
      listOf(SectionKind.EXPIRED, SectionKind.EXPIRING_SOON, SectionKind.LATER),
      content.kinds(),
    )
    assertEquals(listOf(2L), content.sections[0].items.map { it.id })
    assertEquals(listOf(3L, 4L), content.sections[1].items.map { it.id })
    assertEquals(listOf(5L, 1L), content.sections[2].items.map { it.id })
  }

  @Test
  fun expiringSoonBoundaryIsThreeDaysAndLaterStartsAtFour() {
    val content = buildItemList(sample, today, ItemFilter.ACTIVE, "")
    assertEquals(SectionKind.EXPIRING_SOON, content.kindOf(4L))
    assertEquals(SectionKind.LATER, content.kindOf(5L))
  }

  @Test
  fun emptySectionsAreOmitted() {
    val items = listOf(item(1, "A", 5), item(2, "B", 9))
    val content = buildItemList(items, today, ItemFilter.ACTIVE, "")
    assertEquals(listOf(SectionKind.LATER), content.kinds())
  }

  @Test
  fun expiredFilterShowsOnlyActiveExpiredItems() {
    val content = buildItemList(sample, today, ItemFilter.EXPIRED, "")
    assertEquals(listOf(SectionKind.ALL), content.kinds())
    assertEquals(listOf(2L), content.ids())
  }

  @Test
  fun consumedFilterShowsMostRecentlyUpdatedFirst() {
    val content = buildItemList(sample, today, ItemFilter.CONSUMED, "")
    assertEquals(listOf(SectionKind.ALL), content.kinds())
    assertEquals(listOf(8L, 6L), content.ids())
  }

  @Test
  fun discardedFilterShowsDiscardedItems() {
    val content = buildItemList(sample, today, ItemFilter.DISCARDED, "")
    assertEquals(listOf(SectionKind.ALL), content.kinds())
    assertEquals(listOf(7L), content.ids())
  }

  @Test
  fun tiesInDateAreBrokenByCaseInsensitiveNameThenId() {
    val items = listOf(item(1, "banana", 2), item(2, "Apple", 2), item(3, "apple", 2))
    val content = buildItemList(items, today, ItemFilter.ACTIVE, "")
    assertEquals(listOf(2L, 3L, 1L), content.ids())
  }

  @Test
  fun searchIsCaseInsensitiveTrimmedAndUngroupedByDate() {
    val items = listOf(item(1, "Oat milk", 5), item(2, "Milk", 1), item(3, "Bread", 2))
    val content = buildItemList(items, today, ItemFilter.ACTIVE, "  MILK ")
    assertEquals(listOf(SectionKind.ALL), content.kinds())
    assertEquals(listOf(2L, 1L), content.ids())
  }

  @Test
  fun searchWithNoMatchIsEmptyButCountsIgnoreQuery() {
    val content = buildItemList(sample, today, ItemFilter.ACTIVE, "zzz")
    assertTrue(content.isEmpty)
    assertEquals(FilterCounts(5, 1, 2, 1), content.counts)
  }

  @Test
  fun pastBestBeforeDateStillAppearsInExpiredSection() {
    val items = listOf(item(1, "Crisps", -3, type = DateType.BEST_BEFORE))
    val content = buildItemList(items, today, ItemFilter.ACTIVE, "")
    assertEquals(listOf(SectionKind.EXPIRED), content.kinds())
  }

  @Test
  fun blankQueryMatchesEverything() {
    assertTrue(item(1, "X", 0).matchesQuery("   "))
    assertFalse(item(1, "X", 0).matchesQuery("Y"))
  }
}
