package dev.fianko.expirysnap.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import java.time.Instant
import java.time.LocalDate

/**
 * Stored form of a [FoodItem].
 *
 * The date is stored as an epoch day (days since 1970-01-01) so it stays a pure calendar date.
 * Enums are stored by name so reordering them never corrupts existing rows.
 */
@Entity(tableName = "food_items", indices = [Index(value = ["status", "date_epoch_day"])])
data class FoodItemEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  @ColumnInfo(name = "date_epoch_day") val dateEpochDay: Long,
  @ColumnInfo(name = "date_type") val dateType: String,
  val status: String,
  @ColumnInfo(name = "created_at") val createdAtMillis: Long,
  @ColumnInfo(name = "updated_at") val updatedAtMillis: Long,
)

fun FoodItemEntity.toDomain(): FoodItem =
  FoodItem(
    id = id,
    name = name,
    date = LocalDate.ofEpochDay(dateEpochDay),
    dateType = enumValueOrDefault(dateType, DateType.EXPIRY),
    status = enumValueOrDefault(status, ItemStatus.ACTIVE),
    createdAt = Instant.ofEpochMilli(createdAtMillis),
    updatedAt = Instant.ofEpochMilli(updatedAtMillis),
  )

fun FoodItem.toEntity(): FoodItemEntity =
  FoodItemEntity(
    id = id,
    name = name,
    dateEpochDay = date.toEpochDay(),
    dateType = dateType.name,
    status = status.name,
    createdAtMillis = createdAt.toEpochMilli(),
    updatedAtMillis = updatedAt.toEpochMilli(),
  )

/** Unknown values (e.g. written by a newer app version) fall back instead of crashing. */
private inline fun <reified E : Enum<E>> enumValueOrDefault(name: String, default: E): E =
  enumValues<E>().firstOrNull { it.name == name } ?: default
