package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class StepsTest {
  @Test
  fun `区間に収まる記録はそのまま数える`() {
    val samples = listOf(StepSample(at(9), at(9, 10), 1000))
    assertEquals(1000L, Steps.between(samples, at(8), at(10)))
  }

  @Test
  fun `はみ出した記録は重なった割合で数える`() {
    val samples = listOf(StepSample(at(9), at(9, 10), 1000))
    assertEquals(300L, Steps.between(samples, at(9, 7), at(10)))
  }

  @Test
  fun `重ならない記録は数えない`() {
    val samples = listOf(StepSample(at(9), at(9, 10), 1000))
    assertEquals(0L, Steps.between(samples, at(10), at(11)))
  }

  @Test
  fun `長さのない記録は始まりが区間にあれば数える`() {
    val samples = listOf(StepSample(at(9), at(9), 50))
    assertEquals(50L, Steps.between(samples, at(9), at(10)))
    assertEquals(0L, Steps.between(samples, at(8), at(9)))
  }

  @Test
  fun `1 時間ごとに分けて数える`() {
    val samples = listOf(StepSample(at(9, 30), at(10, 30), 600))
    val hourly = Steps.hourly(samples, at(9), at(12))
    assertEquals(listOf(300L, 300L, 0L), hourly)
  }

  @Test
  fun `最後の区切りは終わりの時刻で切る`() {
    val hourly = Steps.hourly(emptyList(), at(9), at(10, 30))
    assertEquals(2, hourly.size)
  }
}
