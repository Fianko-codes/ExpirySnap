package dev.fianko.expirysnap.domain

import java.time.LocalDate

/** The list filters offered on the home screen. */
enum class ItemFilter {
  /** Everything still in the kitchen, including items past their date. */
  ACTIVE,
  /** Active items whose date has passed. */
  EXPIRED,
  CONSUMED,
  DISCARDED,
}

enum class SectionKind {
  EXPIRED,
  EXPIRING_SOON,
  LATER,
  /** A single ungrouped section, used for consumed and discarded lists and search results. */
  ALL,
}

data class ItemSection(val kind: SectionKind, val items: List<FoodItem>)

data class FilterCounts(val active: Int, val expired: Int, val consumed: Int, val discarded: Int) {
  operator fun get(filter: ItemFilter): Int =
    when (filter) {
      ItemFilter.ACTIVE -> active
      ItemFilter.EXPIRED -> expired
      ItemFilter.CONSUMED -> consumed
      ItemFilter.DISCARDED -> discarded
    }
}

data class ItemListContent(val sections: List<ItemSection>, val counts: FilterCounts, val totalItems: Int) {
  val isEmpty: Boolean
    get() = sections.all { it.items.isEmpty() }
}

fun FoodItem.matchesFilter(filter: ItemFilter, today: LocalDate): Boolean =
  when (filter) {
    ItemFilter.ACTIVE -> status == ItemStatus.ACTIVE
    ItemFilter.EXPIRED -> status == ItemStatus.ACTIVE && expiryStatus(today) == ExpiryStatus.EXPIRED
    ItemFilter.CONSUMED -> status == ItemStatus.CONSUMED
    ItemFilter.DISCARDED -> status == ItemStatus.DISCARDED
  }

fun FoodItem.matchesQuery(query: String): Boolean {
  val q = query.trim()
  return q.isEmpty() || name.contains(q, ignoreCase = true)
}

/** Nearest date first; ties broken by name, then by id for a stable order. */
val NearestExpiryFirst: Comparator<FoodItem> =
  compareBy<FoodItem> { it.date }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }

/** Most recently consumed or discarded first. */
private val RecentlyUpdatedFirst: Comparator<FoodItem> =
  compareByDescending<FoodItem> { it.updatedAt }.thenBy { it.id }

/**
 * Builds the home-screen list. Active and expired items are sorted by nearest date; the active list
 * is grouped into expired / expiring soon / later sections unless a search query is present.
 * Consumed and discarded lists show the most recently handled items first.
 */
fun buildItemList(items: List<FoodItem>, today: LocalDate, filter: ItemFilter, query: String): ItemListContent {
  val counts =
    FilterCounts(
      active = items.count { it.matchesFilter(ItemFilter.ACTIVE, today) },
      expired = items.count { it.matchesFilter(ItemFilter.EXPIRED, today) },
      consumed = items.count { it.matchesFilter(ItemFilter.CONSUMED, today) },
      discarded = items.count { it.matchesFilter(ItemFilter.DISCARDED, today) },
    )
  val visible = items.filter { it.matchesFilter(filter, today) && it.matchesQuery(query) }
  val sections =
    when (filter) {
      ItemFilter.ACTIVE ->
        if (query.isNotBlank()) {
          listOf(ItemSection(SectionKind.ALL, visible.sortedWith(NearestExpiryFirst)))
        } else {
          val byKind =
            visible.sortedWith(NearestExpiryFirst).groupBy {
              when (it.expiryStatus(today)) {
                ExpiryStatus.EXPIRED -> SectionKind.EXPIRED
                ExpiryStatus.EXPIRES_TODAY,
                ExpiryStatus.EXPIRING_SOON -> SectionKind.EXPIRING_SOON
                ExpiryStatus.FRESH -> SectionKind.LATER
              }
            }
          listOf(SectionKind.EXPIRED, SectionKind.EXPIRING_SOON, SectionKind.LATER).mapNotNull { kind ->
            byKind[kind]?.let { ItemSection(kind, it) }
          }
        }
      ItemFilter.EXPIRED -> listOf(ItemSection(SectionKind.ALL, visible.sortedWith(NearestExpiryFirst)))
      ItemFilter.CONSUMED,
      ItemFilter.DISCARDED -> listOf(ItemSection(SectionKind.ALL, visible.sortedWith(RecentlyUpdatedFirst)))
    }.filter { it.items.isNotEmpty() }
  return ItemListContent(sections = sections, counts = counts, totalItems = items.size)
}
