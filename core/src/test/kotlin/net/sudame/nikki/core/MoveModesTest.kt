package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveModesTest {
  // 20 分で 1500m（時速 4.5km）
  private val move = Move(at(9), at(9, 20), listOf(point(at(9)), point(at(9, 20), northM = 1500.0)))

  private fun modeOf(kind: ActivityKind): MoveMode = MoveLegs.split(move, listOf(ActivityEvent(at(9), kind)), emptyList()).single().mode

  @Test
  fun `動きの種類をそれぞれの手段に読み替える`() {
    assertEquals(MoveMode.RUN, modeOf(ActivityKind.RUNNING))
    assertEquals(MoveMode.BICYCLE, modeOf(ActivityKind.ON_BICYCLE))
    assertEquals(MoveMode.WALK, modeOf(ActivityKind.WALKING))
    assertEquals(MoveMode.VEHICLE, modeOf(ActivityKind.IN_VEHICLE))
    assertEquals(MoveMode.TRAIN, modeOf(ActivityKind.IN_TRAIN))
    assertEquals(MoveMode.BUS, modeOf(ActivityKind.IN_BUS))
    assertEquals(MoveMode.CAR, modeOf(ActivityKind.IN_CAR))
  }

  @Test
  fun `区間より後の知らせは使わない`() {
    assertEquals(MoveMode.UNKNOWN, MoveLegs.split(move, listOf(ActivityEvent(at(10), ActivityKind.IN_VEHICLE)), emptyList()).single().mode)
  }

  @Test
  fun `速いと乗り物`() {
    assertEquals(MoveMode.VEHICLE, MoveModes.fromSpeed(20_000.0, 20 * MINUTE, 0))
  }

  @Test
  fun `歩数が多く速めなら走り`() {
    assertEquals(MoveMode.RUN, MoveModes.fromSpeed(4000.0, 20 * MINUTE, 3000))
  }

  @Test
  fun `歩数がなく速めなら乗り物`() {
    assertEquals(MoveMode.VEHICLE, MoveModes.fromSpeed(4000.0, 20 * MINUTE, 0))
  }

  @Test
  fun `歩いた分の歩数しかなく歩けない速さなら、走りではなく乗り物`() {
    // 30 分で 6km（時速 12km）、1 分あたり 60 歩。歩きと電車が混じった移動で、走ってはいない
    assertEquals(MoveMode.VEHICLE, MoveModes.fromSpeed(6000.0, 30 * MINUTE, 1800))
  }

  @Test
  fun `歩数があっても時速 8km を超えれば徒歩にしない`() {
    // 20 分で 3000m（時速 9km）
    assertEquals(MoveMode.VEHICLE, MoveModes.fromSpeed(3000.0, 20 * MINUTE, 2000))
    assertEquals(MoveMode.WALK, MoveModes.fromSpeed(2500.0, 20 * MINUTE, 2000))
  }

  @Test
  fun `歩数がなく遅ければ決めない`() {
    assertEquals(MoveMode.UNKNOWN, MoveModes.fromSpeed(500.0, 20 * MINUTE, 0))
    assertEquals(MoveMode.UNKNOWN, MoveModes.fromSpeed(500.0, 0, 0))
  }
}
