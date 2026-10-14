package dev.fianko.expirysnap.domain

import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/**
 * Emits the current local date, then again shortly after each local midnight while collected.
 *
 * The clock's zone is read on every emission, so a re-collection after the app returns to the
 * foreground picks up time-zone changes and any days that passed while it was stopped.
 */
fun todayFlow(clock: () -> Clock): Flow<LocalDate> =
  flow {
      while (true) {
        val c = clock()
        val now = ZonedDateTime.now(c)
        emit(now.toLocalDate())
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(c.zone)
        // A small margin so the next emission lands on the new day even with coarse timers.
        delay(Duration.between(now, nextMidnight).toMillis().coerceAtLeast(0) + 1_000)
      }
    }
    .distinctUntilChanged()
