package net.sudame.nikki.core

import kotlin.math.floor
import kotlin.math.roundToLong

object Apportion {
  /**
   * 0 以上の [values] を整数にする。和は [total]（省けば [values] の和を四捨五入したもの）にそろえる。
   * それぞれを切り捨て、足りない分を、切り捨てた端数の大きいものから 1 ずつ配る（最大剰余）。
   * 区切りごとに丸めて並べると、和が合計の行と合わなくなるためである。
   */
  fun largestRemainder(
    values: List<Double>,
    total: Long = values.sum().roundToLong(),
  ): List<Long> {
    val floors = values.map { floor(it).toLong() }.toMutableList()
    val order = values.indices.sortedByDescending { values[it] - floor(values[it]) }
    var rest = total - floors.sum()
    var k = 0
    while (rest > 0 && order.isNotEmpty()) {
      floors[order[k % order.size]]++
      rest--
      k++
    }
    // 合計が切り捨ての和より小さいときは、端数の小さいものから 1 ずつ減らす
    val reverse = order.reversed().filter { floors[it] > 0 }
    k = 0
    while (rest < 0 && k < reverse.size) {
      floors[reverse[k]]--
      rest++
      k++
    }
    return floors
  }
}
