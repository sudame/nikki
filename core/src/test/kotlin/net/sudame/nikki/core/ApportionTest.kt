package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ApportionTest {
  @Test
  fun `端数の大きいものから 1 ずつ配って和をそろえる`() {
    assertEquals(listOf(334L, 333L, 333L), Apportion.largestRemainder(listOf(333.34, 333.33, 333.33)))
    assertEquals(listOf(1L, 1L), Apportion.largestRemainder(listOf(0.7, 1.6)))
  }

  @Test
  fun `合計を指定すれば、それにそろえる`() {
    assertEquals(listOf(10L, 10L, 10L), Apportion.largestRemainder(listOf(10.25, 10.25, 9.5), 30))
    // 合計が切り捨ての和より小さければ、端数の小さいものから減らす
    assertEquals(listOf(2L, 0L), Apportion.largestRemainder(listOf(2.9, 1.1), 2))
    assertEquals(emptyList<Long>(), Apportion.largestRemainder(emptyList(), 0))
  }
}
