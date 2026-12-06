package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 時刻と道のりはどれも架空の値である。 */
class MoveLegsTest {
  /** 8 時から 1 分ごとに点を打ち、[parts] の（分, 1 分に進むメートル）の順に北へ進む移動。 */
  private fun trip(vararg parts: Pair<Int, Double>): Move {
    val points = mutableListOf(point(at(8)))
    var t = at(8)
    var north = 0.0
    for ((minutes, perMinute) in parts) {
      repeat(minutes) {
        t += MINUTE
        north += perMinute
        points += point(t, northM = north)
      }
    }
    return Move(at(8), t, points)
  }

  private fun event(
    minute: Int,
    kind: ActivityKind,
  ) = ActivityEvent(at(8, minute), kind)

  private fun split(
    move: Move,
    events: List<ActivityEvent>,
    steps: List<StepSample> = emptyList(),
  ) = MoveLegs.split(move, events, steps)

  @Test
  fun `乗り換えの待ちを挟む乗り物と、その前後の徒歩を別の区切りにする`() {
    // 徒歩 11 分、乗り物 7 分、乗り換えの待ち 6 分、乗り物 8 分、徒歩 9 分。徒歩の方が長く続いている
    val move = trip(11 to 70.0, 7 to 450.0, 6 to 0.0, 8 to 450.0, 9 to 70.0)
    val events =
      listOf(
        event(0, ActivityKind.WALKING),
        event(11, ActivityKind.IN_VEHICLE),
        event(18, ActivityKind.STILL),
        event(24, ActivityKind.IN_VEHICLE),
        event(32, ActivityKind.WALKING),
        event(41, ActivityKind.STILL),
      )
    val steps = listOf(StepSample(at(8), at(8, 11), 1100), StepSample(at(8, 32), at(8, 41), 900))
    val legs = split(move, events, steps)

    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE, MoveMode.WALK), legs.map { it.mode })
    assertEquals(listOf(at(8), at(8, 11), at(8, 32)), legs.map { it.startMs })
    assertEquals(listOf(at(8, 11), at(8, 32), at(8, 41)), legs.map { it.endMs })
    // 見本の点と道のりの測り方で地球の大きさが少し違うので、0.2% ほどずれてよい
    assertEquals(770.0, legs[0].distanceM, 2.0)
    assertEquals(6750.0, legs[1].distanceM, 15.0)
    assertEquals(630.0, legs[2].distanceM, 2.0)
    assertEquals(listOf(1100L, 0L, 900L), legs.map { it.steps })
  }

  @Test
  fun `区切りの道のりを足すと移動の道のりになる`() {
    // 知らせが点と点の間で変わっても、境目の位置を補って道のりを分ける
    val move = trip(10 to 70.0, 10 to 450.0)
    val events = listOf(ActivityEvent(at(8) + 10 * MINUTE + 30_000, ActivityKind.IN_VEHICLE), event(0, ActivityKind.WALKING))
    val legs = split(move, events)

    assertEquals(2, legs.size)
    assertEquals(move.distanceM, legs.sumOf { it.distanceM }, 1.0)
    assertEquals(legs[0].path.last(), legs[1].path.first())
  }

  @Test
  fun `数分に満たない動きのぶれは、前後の区切りに吸収する`() {
    val move = trip(15 to 70.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(5, ActivityKind.IN_VEHICLE), event(6, ActivityKind.WALKING))
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.WALK), legs.map { it.mode })
    assertEquals(at(8), legs.single().startMs)
    assertEquals(at(8, 15), legs.single().endMs)
  }

  @Test
  fun `違う動きの間のぶれは、長く続いた方へ吸収する`() {
    val move = trip(10 to 70.0, 2 to 150.0, 18 to 450.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(10, ActivityKind.RUNNING), event(12, ActivityKind.IN_VEHICLE))
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE), legs.map { it.mode })
    assertEquals(at(8, 10), legs[1].startMs)
  }

  @Test
  fun `違う動きの間で止まっていた時間は、半分ずつ前後に分ける`() {
    val move = trip(10 to 70.0, 4 to 0.0, 10 to 450.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(10, ActivityKind.STILL), event(14, ActivityKind.IN_VEHICLE))
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE), legs.map { it.mode })
    assertEquals(at(8, 12), legs[0].endMs)
  }

  @Test
  fun `移動の前から続く知らせと、知らせのない頭の時間は最初の区切りに入れる`() {
    val move = trip(20 to 70.0)
    val legs = split(move, listOf(ActivityEvent(at(7), ActivityKind.STILL), event(2, ActivityKind.WALKING)))

    assertEquals(MoveMode.WALK, legs.single().mode)
    assertEquals(at(8), legs.single().startMs)
  }

  @Test
  fun `知らせがなければ、移動の全体を速さと歩数で決める`() {
    val move = trip(20 to 70.0)
    val steps = listOf(StepSample(at(8), at(8, 20), 2000))

    assertEquals(listOf(MoveMode.WALK), split(move, emptyList(), steps).map { it.mode })
    assertEquals(listOf(MoveMode.WALK), split(move, listOf(event(0, ActivityKind.STILL)), steps).map { it.mode })
    assertEquals(2000L, split(move, emptyList(), steps).single().steps)
  }

  @Test
  fun `知らせが歩きでも、歩けない速さなら徒歩にしない`() {
    // 1 分に 200m（時速 12km）
    val move = trip(20 to 200.0)
    assertEquals(listOf(MoveMode.VEHICLE), split(move, listOf(event(0, ActivityKind.WALKING))).map { it.mode })
  }

  @Test
  fun `知らせが遅れて徒歩の端に乗り物が少し混じっても、徒歩のままにする`() {
    // 徒歩 10 分のあとの 2 分は、もう乗り物で進んでいる。平均では時速 8km を超えるが、ほとんどの時間は歩いている
    val move = trip(10 to 70.0, 2 to 600.0, 10 to 600.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(12, ActivityKind.IN_VEHICLE))
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE), legs.map { it.mode })
    assertTrue(legs[0].distanceM / 12 > 8_000.0 / 60)
  }

  @Test
  fun `区切りが同じ手段になったら 1 つにまとめる`() {
    // 歩きの知らせのまま乗り物の速さで進み、そのあと乗り物の知らせが届いた
    val move = trip(10 to 450.0, 10 to 450.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(10, ActivityKind.IN_VEHICLE))
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.VEHICLE), legs.map { it.mode })
    assertEquals(at(8), legs.single().startMs)
    assertEquals(at(8, 20), legs.single().endMs)
  }

  @Test
  fun `走りの知らせでも、乗り物の速さなら乗り物にする`() {
    val move = trip(20 to 450.0)
    assertEquals(listOf(MoveMode.VEHICLE), split(move, listOf(event(0, ActivityKind.RUNNING))).map { it.mode })
    assertEquals(listOf(MoveMode.RUN), split(trip(20 to 180.0), listOf(event(0, ActivityKind.RUNNING))).map { it.mode })
  }

  @Test
  fun `区切りの名前は手段と路線をつなぐ`() {
    val walk = Leg(at(8), at(8, 10), MoveMode.WALK, emptyList(), 0)
    val train = Leg(at(8, 10), at(8, 30), MoveMode.TRAIN, emptyList(), 0, RailRoute(listOf("見本線"), listOf(listOf("南の駅"), listOf("北の駅"))))
    assertEquals("徒歩", walk.label)
    assertEquals("電車（見本線）", train.label)
  }

  @Test
  fun `地下鉄で点が取れない間の道のりは、徒歩ではなく電車の区切りに入れる`() {
    // 駅まで歩き（最後の点は 8:09）、4 分待って 28 分乗り、地上に出た 8:41 にやっと点が取れる
    val walkIn = (0..9).map { point(at(8, it), northM = it * 70.0) }
    val walkOut = (41..50).map { point(at(8, it), northM = 12_630.0 + (it - 41) * 70.0) }
    val move = Move(at(8), at(8, 50), walkIn + walkOut)
    val events =
      listOf(
        event(0, ActivityKind.WALKING),
        event(9, ActivityKind.STILL),
        event(13, ActivityKind.IN_TRAIN),
        event(41, ActivityKind.WALKING),
      )
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.WALK, MoveMode.TRAIN, MoveMode.WALK), legs.map { it.mode })
    assertEquals(at(8, 11), legs[0].endMs)
    assertEquals(630.0, legs[0].distanceM, 2.0)
    assertEquals(12_000.0, legs[1].distanceM, 30.0)
    assertEquals(move.distanceM, legs.sumOf { it.distanceM }, 1.0)
  }

  @Test
  fun `地上に出る前から歩いていても、乗り物から徒歩への境目は地上の点に寄せる`() {
    val walkIn = (0..9).map { point(at(8, it), northM = it * 70.0) }
    val walkOut = (41..50).map { point(at(8, it), northM = 12_630.0 + (it - 41) * 70.0) }
    val move = Move(at(8), at(8, 50), walkIn + walkOut)
    val events = listOf(event(0, ActivityKind.WALKING), event(9, ActivityKind.IN_VEHICLE), event(38, ActivityKind.WALKING))
    val legs = split(move, events)

    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE, MoveMode.WALK), legs.map { it.mode })
    assertEquals(630.0, legs[2].distanceM, 2.0)
  }

  @Test
  fun `点のない移動は 1 つの区切りにする`() {
    val legs = split(Move(at(8), at(8, 20), emptyList()), listOf(event(0, ActivityKind.WALKING)), listOf(StepSample(at(8), at(8, 20), 1500)))
    assertEquals(listOf(MoveMode.WALK), legs.map { it.mode })
    assertEquals(1500L, legs.single().steps)
  }

  @Test
  fun `地下で乗り換えて点の空きに境目が 2 つ入っても、道のりを重ねて数えない`() {
    // 10 時と 10 時 40 分の点だけで、その間は 1200m。乗り物、乗り換えの徒歩、乗り物の順に知らせが来た
    val move = Move(at(10), at(10, 40), listOf(point(at(10)), point(at(10, 40), northM = 1200.0)))
    val events =
      listOf(
        ActivityEvent(at(10), ActivityKind.IN_VEHICLE),
        ActivityEvent(at(10, 10), ActivityKind.WALKING),
        ActivityEvent(at(10, 22), ActivityKind.IN_VEHICLE),
      )
    val legs = split(move, events)

    assertEquals(move.distanceM, legs.sumOf { it.distanceM }, 1.0)
    assertTrue(legs.zipWithNext().all { (a, b) -> a.path.last() == b.path.first() })
  }

  @Test
  fun `日の境目で切った移動の端と区切りの境目が同じ点の空きにあっても、経路を戻らない`() {
    // 日の境目の 4 時で切った移動。4 時の前後の点は 3:50 と 4:10 で、その空きの途中で乗り物の知らせが来た
    val ride = (11..20).map { point(at(4, it), northM = 600.0 + (it - 10) * 400.0) }
    val move = Move(at(4), at(4, 20), listOf(point(at(3, 50)), point(at(4, 10), northM = 600.0)) + ride)
    val events = listOf(ActivityEvent(at(3, 45), ActivityKind.WALKING), ActivityEvent(at(4, 5), ActivityKind.IN_VEHICLE))
    val legs = split(move, events)

    // 日の中の道のりは、4 時の位置（北へ 300m）から先の分だけ
    val inDay = Geo.pathLengthM(listOf(point(at(4), northM = 300.0)) + move.path.drop(1))
    assertEquals(inDay, legs.sumOf { it.distanceM }, 1.0)
    assertTrue(legs.zipWithNext().all { (a, b) -> a.path.last() == b.path.first() })
  }

  @Test
  fun `区切りの歩数の和は移動の歩数と同じになる`() {
    // 3 つの区切りに 1000 歩を時間で割ると 333.3 歩ずつで、区切りごとに丸めると 999 歩になる
    val move = trip(10 to 70.0, 10 to 450.0, 10 to 70.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(10, ActivityKind.IN_VEHICLE), event(20, ActivityKind.WALKING))
    val legs = split(move, events, listOf(StepSample(at(8), at(8, 30), 1000)))

    assertEquals(3, legs.size)
    assertEquals(1000L, legs.sumOf { it.steps })
  }

  @Test
  fun `区切りの時間は、画面に出す区切りの時刻の差にする`() {
    // 8:10:00、8:22:50、8:43:10、8:52:10。画面の時刻は 8:10・8:22・8:43・8:52 になる。
    // 経った時間で端数を配ると 13 分・20 分・9 分になり、8:10 に 13 分を足しても 8:22 にならない
    val bounds = listOf(at(8, 10), at(8, 22) + 50_000, at(8, 43) + 10_000, at(8, 52) + 10_000)
    val legs = bounds.zipWithNext { a, b -> Leg(a, b, MoveMode.WALK, emptyList(), 0) }
    val entry = DayMove(Move(bounds.first(), bounds.last(), emptyList()), legs, 0)

    assertEquals(listOf(12 * MINUTE, 21 * MINUTE, 9 * MINUTE), entry.legDurationsMs)
    assertEquals(Format.span(entry.startMs, entry.endMs), entry.legDurationsMs.sum())
  }

  @Test
  fun `日の境目で切った移動の終わりと区切りの境目が同じ点の空きにあっても、経路を戻らない`() {
    // 3:40 から乗り物で進み、3:50 の点のあとは 4:10 まで点がない。その空きの 3:55 に歩きの知らせが来て、4 時で日が切れた
    val ride = (40..50).map { point(at(3, it), northM = (it - 40) * 400.0) }
    val move = Move(at(3, 40), at(4), ride + point(at(4, 10), northM = 4600.0))
    val events = listOf(ActivityEvent(at(3, 40), ActivityKind.IN_VEHICLE), ActivityEvent(at(3, 55), ActivityKind.WALKING))
    val legs = split(move, events)

    // 日の中の道のりは、4 時の位置（3:50 と 4:10 の点のまん中、北へ 4300m）までの分だけ
    val inDay = Geo.pathLengthM(ride + point(at(4), northM = 4300.0))
    assertEquals(inDay, legs.sumOf { it.distanceM }, 1.0)
    assertTrue(legs.zipWithNext().all { (a, b) -> a.path.last() == b.path.first() })
  }

  @Test
  fun `記録なしに接する移動の徒歩は、道のりと時間の平均が時速 8km を超えたら徒歩にしない`() {
    // 歩きの知らせのまま 8 分で 1.6km（時速 12km）。点の間は 2 つしかなく、速さの中央値は徒歩に収まる
    val points = listOf(point(at(8)), point(at(8, 1), northM = 1200.0), point(at(8, 8), northM = 1600.0))
    val walking = listOf(event(0, ActivityKind.WALKING))
    assertEquals(listOf(MoveMode.VEHICLE), split(Move(at(8), at(8, 8), points, afterGap = true), walking).map { it.mode })
    assertEquals(listOf(MoveMode.VEHICLE), split(Move(at(8), at(8, 8), points, beforeGap = true), walking).map { it.mode })
    // 記録なしに接しない移動は、これまでどおり中央値で見る
    assertEquals(listOf(MoveMode.WALK), split(Move(at(8), at(8, 8), points), walking).map { it.mode })
  }

  @Test
  fun `記録なしに接する端の短い動きは、隣の区切りに吸い込まない`() {
    // 歩き 2 分のあと乗り物 10 分
    val move = trip(2 to 60.0, 10 to 500.0)
    val events = listOf(event(0, ActivityKind.WALKING), event(2, ActivityKind.IN_VEHICLE))
    assertEquals(listOf(MoveMode.VEHICLE), split(move, events).map { it.mode })
    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE), split(move.copy(afterGap = true), events).map { it.mode })

    // 尻の側も同じ。乗り物 10 分のあと歩き 2 分
    val back = trip(10 to 500.0, 2 to 60.0)
    val backEvents = listOf(event(0, ActivityKind.IN_VEHICLE), event(10, ActivityKind.WALKING))
    assertEquals(listOf(MoveMode.VEHICLE), split(back, backEvents).map { it.mode })
    assertEquals(listOf(MoveMode.VEHICLE, MoveMode.WALK), split(back.copy(beforeGap = true), backEvents).map { it.mode })
  }

  @Test
  fun `点の多い徒歩の区切りは、端に乗り物で進んだ分が混じっても徒歩のまま`() {
    // 徒歩 10 分（1 分に 70m）のあと、知らせの遅れで 1 分だけ乗り物で 800m 進んだ分が混じる
    val legs = split(trip(10 to 70.0, 1 to 800.0), listOf(event(0, ActivityKind.WALKING)))
    assertEquals(listOf(MoveMode.WALK), legs.map { it.mode })
  }

  @Test
  fun `記録なしの後に駅まで歩いて乗っても、知らせの遅れで混じった乗り物の分で徒歩を乗り物にしない`() {
    // 夜に記録が切れた翌朝。徒歩 10 分（1 分に 70m）、知らせの遅れで乗り物 2 分（1 分に 600m）、乗り物 10 分
    val move = trip(10 to 70.0, 2 to 600.0, 10 to 600.0).copy(afterGap = true)
    assertEquals(
      listOf(MoveMode.WALK, MoveMode.VEHICLE),
      split(move, listOf(event(0, ActivityKind.WALKING), event(12, ActivityKind.IN_VEHICLE))).map { it.mode },
    )
    assertEquals(listOf(MoveMode.WALK, MoveMode.TRAIN), split(move, listOf(event(0, ActivityKind.WALKING), event(12, ActivityKind.IN_TRAIN))).map { it.mode })
  }

  @Test
  fun `記録なしに接する端の区切りでも、点の間が 3 つあれば中央値で見る`() {
    // 8 分で 1.6km（時速 12km）だが、点の間が 3 つあるので中央値（徒歩の速さ）で見て、徒歩のまま残す
    val points = listOf(point(at(8)), point(at(8, 1), northM = 1200.0), point(at(8, 5), northM = 1400.0), point(at(8, 8), northM = 1600.0))
    assertEquals(listOf(MoveMode.WALK), split(Move(at(8), at(8, 8), points, afterGap = true), listOf(event(0, ActivityKind.WALKING))).map { it.mode })
  }
}
