package dev.fianko.expirysnap

import android.content.Context
import dev.fianko.expirysnap.data.FoodItemRepository
import dev.fianko.expirysnap.data.OfflineFoodItemRepository
import dev.fianko.expirysnap.data.local.ExpirySnapDatabase
import java.time.Clock

/** Manual dependency container, created once per process by [ExpirySnapApplication]. */
class AppContainer(context: Context) {
  private val database by lazy { ExpirySnapDatabase.create(context) }

  val foodItemRepository: FoodItemRepository by lazy { OfflineFoodItemRepository(database.foodItemDao()) }

  /** Re-read on each use so time-zone changes are picked up. */
  val clock: () -> Clock = { Clock.systemDefaultZone() }
}
