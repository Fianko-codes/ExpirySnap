package dev.fianko.expirysnap.data.local

import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class FoodItemEntityMappingTest {
  @Test
  fun roundTrip() {
    val item =
      FoodItem(
        id = 7,
        name = "Eggs",
        date = LocalDate.of(2026, 10, 14),
        dateType = DateType.BEST_BEFORE,
        status = ItemStatus.DISCARDED,
        createdAt = Instant.ofEpochMilli(1000),
        updatedAt = Instant.ofEpochMilli(2000),
      )

    val entity = item.toEntity()

    assertEquals(item, entity.toDomain())
    assertEquals(LocalDate.of(2026, 10, 14).toEpochDay(), entity.dateEpochDay)
  }

  @Test
  fun unknownEnumsFallBack() {
    val entity =
      FoodItemEntity(
        id = 1,
        name = "X",
        dateEpochDay = 0,
        dateType = "SOMETHING_NEW",
        status = "ARCHIVED",
        createdAtMillis = 0,
        updatedAtMillis = 0,
      )

    val domain = entity.toDomain()

    assertEquals(DateType.EXPIRY, domain.dateType)
    assertEquals(ItemStatus.ACTIVE, domain.status)
  }
}
