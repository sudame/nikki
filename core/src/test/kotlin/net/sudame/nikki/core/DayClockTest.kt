package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DayClockTest {
  @Test
  fun `4 時より前は前の日に入る`() {
    assertEquals(DAY, DayClock.dateOf(at(3, 59, DAY.plusDays(1)), TOKYO))
    assertEquals(DAY.plusDays(1), DayClock.dateOf(at(4, 0, DAY.plusDays(1)), TOKYO))
  }

  @Test
  fun `夏時間が終わる日も壁時計の 4 時で区切る`() {
    val zone = java.time.ZoneId.of("America/New_York")
    val date = java.time.LocalDate.of(2026, 11, 1)
    val beforeBoundary =
      date
        .atTime(3, 30)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    assertEquals(date.minusDays(1), DayClock.dateOf(beforeBoundary, zone))
    assertEquals(DayClock.endOf(date.minusDays(1), zone), DayClock.startOf(date, zone))
  }

  @Test
  fun `1 日は 4 時から翌日の 4 時まで`() {
    assertEquals(at(4), DayClock.startOf(DAY, TOKYO))
    assertEquals(at(4, 0, DAY.plusDays(1)), DayClock.endOf(DAY, TOKYO))
  }
}
