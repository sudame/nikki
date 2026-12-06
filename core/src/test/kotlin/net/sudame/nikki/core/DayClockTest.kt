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
  fun `1 日は 4 時から翌日の 4 時まで`() {
    assertEquals(at(4), DayClock.startOf(DAY, TOKYO))
    assertEquals(at(4, 0, DAY.plusDays(1)), DayClock.endOf(DAY, TOKYO))
  }
}
