package dev.fianko.expirysnap.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayFlowTest {

  @Test
  fun firstEmission_usesClockZone() = runTest {
    val today =
      todayFlow {
          Clock.fixed(Instant.parse("2026-10-14T23:30:00Z"), ZoneId.of("Asia/Kathmandu"))
        }
        .first()

    assertEquals(LocalDate.of(2026, 10, 15), today)
  }

  @Test
  fun firstEmission_westOfUtc() = runTest {
    val today =
      todayFlow {
          Clock.fixed(Instant.parse("2026-10-14T23:30:00Z"), ZoneId.of("America/New_York"))
        }
        .first()

    assertEquals(LocalDate.of(2026, 10, 14), today)
  }

  @Test
  fun emitsNextDayAfterMidnight() = runTest {
    val start = Instant.parse("2026-10-14T23:59:00Z")
    val zone = ZoneId.of("UTC")
    val provider: () -> Clock = { Clock.fixed(start.plusMillis(testScheduler.currentTime), zone) }
    val emissions = mutableListOf<LocalDate>()

    backgroundScope.launch { todayFlow(provider).toList(emissions) }

    runCurrent()
    assertEquals(listOf(LocalDate.of(2026, 10, 14)), emissions)

    // The flow sleeps until local midnight plus a 1000 ms margin: 61_000 ms from 23:59:00.
    advanceTimeBy(61_001)
    runCurrent()
    assertEquals(
      listOf(LocalDate.of(2026, 10, 14), LocalDate.of(2026, 10, 15)),
      emissions,
    )
  }
}
