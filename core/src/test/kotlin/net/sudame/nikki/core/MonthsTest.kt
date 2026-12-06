package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class MonthsTest {
  private val month = YearMonth.of(2026, 12)

  @Test
  fun `日ごとに歩数と写真を数える`() {
    val steps = listOf(StepSample(at(9), at(10), 1000), StepSample(at(9, 0, DAY.plusDays(1)), at(10, 0, DAY.plusDays(1)), 500))
    val photos = listOf(Photo(1, at(12)), Photo(2, at(13)))
    val summary = Months.summarize(month, TOKYO, steps, photos)

    assertEquals(31, summary.size)
    assertEquals(DaySummary(1000, 2), summary[DAY])
    assertEquals(DaySummary(500, 0), summary[DAY.plusDays(1)])
  }

  @Test
  fun `4 時より前の写真は前の日に数える`() {
    val summary = Months.summarize(month, TOKYO, emptyList(), listOf(Photo(1, at(2, 0, DAY.plusDays(1)))))
    assertEquals(1, summary[DAY]?.photos)
  }

  @Test
  fun `月の範囲は 1 日の 4 時から翌月 1 日の 4 時まで`() {
    val range = Months.range(month, TOKYO)
    assertEquals(at(4, 0, month.atDay(1)), range.first)
    assertEquals(at(4, 0, month.plusMonths(1).atDay(1)) - 1, range.last)
  }
}
