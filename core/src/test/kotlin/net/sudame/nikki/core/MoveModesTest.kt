package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveModesTest {
  private val move = Move(at(9), at(9, 20), listOf(point(at(9)), point(at(9, 20), northM = 1500.0)))

  @Test
  fun `区間の中でいちばん長く続いた動きを使う`() {
    val events =
      listOf(
        ActivityEvent(at(8), ActivityKind.STILL),
        ActivityEvent(at(9), ActivityKind.WALKING),
        ActivityEvent(at(9, 5), ActivityKind.IN_VEHICLE),
        ActivityEvent(at(9, 18), ActivityKind.WALKING),
      )
    assertEquals(MoveMode.VEHICLE, MoveModes.classify(move, 0, events))
  }

  @Test
  fun `止まっている知らせしかなければ速さから決める`() {
    val events = listOf(ActivityEvent(at(8), ActivityKind.STILL))
    // 20 分で 1500m（時速 4.5km）、1 分あたり 100 歩
    assertEquals(MoveMode.WALK, MoveModes.classify(move, 2000, events))
  }

  @Test
  fun `動きの種類をそれぞれの手段に読み替える`() {
    assertEquals(MoveMode.RUN, MoveModes.classify(move, 0, listOf(ActivityEvent(at(9), ActivityKind.RUNNING))))
    assertEquals(MoveMode.BICYCLE, MoveModes.classify(move, 0, listOf(ActivityEvent(at(9), ActivityKind.ON_BICYCLE))))
    assertEquals(MoveMode.WALK, MoveModes.classify(move, 0, listOf(ActivityEvent(at(9), ActivityKind.WALKING))))
    assertEquals(MoveMode.TRAIN, MoveModes.classify(move, 0, listOf(ActivityEvent(at(9), ActivityKind.IN_TRAIN))))
    assertEquals(MoveMode.BUS, MoveModes.classify(move, 0, listOf(ActivityEvent(at(9), ActivityKind.IN_BUS))))
    assertEquals(MoveMode.CAR, MoveModes.classify(move, 0, listOf(ActivityEvent(at(9), ActivityKind.IN_CAR))))
  }

  @Test
  fun `区間より後の知らせは使わない`() {
    assertEquals(MoveMode.UNKNOWN, MoveModes.classify(move, 0, listOf(ActivityEvent(at(10), ActivityKind.IN_VEHICLE))))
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
  fun `歩数がなく遅ければ決めない`() {
    assertEquals(MoveMode.UNKNOWN, MoveModes.fromSpeed(500.0, 20 * MINUTE, 0))
    assertEquals(MoveMode.UNKNOWN, MoveModes.fromSpeed(500.0, 0, 0))
  }
}
