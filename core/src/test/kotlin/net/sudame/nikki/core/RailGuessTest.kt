package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 架空の路線網で、路線の推測を確かめる。位置は基準の地点から（北へ, 東へ）のメートル。 */
class RailGuessTest {
  private val network =
    RailFixture()
      .apply {
        // 東西に走る路線。途中で線がわずかに途切れている
        val x = line("東西線", straightLine(0.0 to 0.0, 0.0 to 5000.0), straightLine(0.0 to 5010.0, 0.0 to 10000.0))
        station("東A", x, 0.0, 0.0)
        station("東近", x, 0.0, 300.0)
        station("東中", x, 0.0, 550.0)
        station("東B", x, 0.0, 5000.0)
        station("東C", x, 0.0, 10000.0)
        // 東西線の 150m 北を並んで走る路線
        val w = line("並行線", straightLine(150.0 to 0.0, 150.0 to 9800.0))
        station("並A", w, 150.0, 0.0)
        station("並B", w, 150.0, 5000.0)
        // 東西線の東の端から北へ。東C と南A は歩いて乗り換えられる
        val y = line("南北線", straightLine(0.0 to 10250.0, 8000.0 to 10250.0))
        station("南A", y, 0.0, 10250.0)
        station("南B", y, 8000.0, 10250.0)
        // 南北線の北の端から東へ
        val v = line("支線", straightLine(8000.0 to 10500.0, 8000.0 to 16000.0))
        station("支A", v, 8000.0, 10500.0)
        station("支B", v, 8000.0, 16000.0)
        // 線路が途中で 1km 途切れている路線
        val z = line("途切れ線", straightLine(-5000.0 to 0.0, -5000.0 to 3000.0), straightLine(-5000.0 to 4000.0, -5000.0 to 7000.0))
        station("切A", z, -5000.0, 0.0)
        station("切B", z, -5000.0, 7000.0)
        // 大きく回り込む路線
        val u =
          line(
            "回り道線",
            listOf(-10000.0 to 0.0, -20000.0 to 0.0, -20000.0 to 1000.0, -10000.0 to 1000.0),
          )
        station("回A", u, -10000.0, 0.0)
        station("回B", u, -10000.0, 1000.0)
        // JR の正式な線名の境目。同じ駅で東海道線と東北線に分かれる
        val tokaido = line("東海道線", straightLine(30000.0 to 0.0, 30000.0 to 5000.0), operator = RailLine.JR)
        val tohoku = line("東北線", straightLine(30000.0 to 5000.0, 30000.0 to 10000.0), operator = RailLine.JR)
        station("有A", tokaido, 30000.0, 0.0)
        station("境", tokaido, 30000.0, 5000.0)
        station("境", tohoku, 30000.0, 5000.0)
        station("北B", tohoku, 30000.0, 10000.0)
      }.build()

  private val train = listOf(ActivityEvent(at(9), ActivityKind.IN_TRAIN))

  /** 駅から駅まで、両端の点だけの移動。地下鉄のように途中の点がない。 */
  private fun hop(
    from: Pair<Double, Double>,
    to: Pair<Double, Double>,
    minutes: Int = 20,
  ): Move {
    val end = at(9) + minutes * MINUTE
    return Move(at(9), end, listOf(point(at(9), from.first, from.second), point(end, to.first, to.second)))
  }

  /** 経由する点を順に結び、1 分おきに点を打った移動。 */
  private fun ride(
    vararg via: Pair<Double, Double>,
    offsetNorthM: Double = 0.0,
  ): Move {
    val points = mutableListOf(point(at(9), via[0].first, via[0].second))
    var t = at(9)
    via.toList().zipWithNext { a, b ->
      val minutes = maxOf(2, (Math.hypot(b.first - a.first, b.second - a.second) / 500).toInt())
      for (i in 1 until minutes) {
        val r = i.toDouble() / minutes
        points += point(t + i * MINUTE, a.first + (b.first - a.first) * r + offsetNorthM, a.second + (b.second - a.second) * r)
      }
      t += minutes * MINUTE
      points += point(t, b.first, b.second)
    }
    return Move(at(9), t, points)
  }

  private fun guess(
    move: Move,
    mode: MoveMode = MoveMode.TRAIN,
    events: List<ActivityEvent> = train,
  ) = RailGuess.guess(move, mode, events, network)?.label

  @Test
  fun `点に合う路線を当てる`() {
    assertEquals("東西線", guess(ride(0.0 to 0.0, 0.0 to 5000.0)))
  }

  @Test
  fun `並んで走る路線は、点がなければ決めない`() {
    assertNull(guess(hop(0.0 to 0.0, 0.0 to 5000.0)))
  }

  @Test
  fun `電車と分かっていれば、線路から少し離れた点でも当てる`() {
    // 線路から 130m 南を通った
    val move = ride(0.0 to 0.0, 0.0 to 5000.0, offsetNorthM = -130.0)
    assertEquals("東西線", guess(move, MoveMode.TRAIN))
  }

  @Test
  fun `乗り物としか分からなければ、線路から離れた点では当てない`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0, offsetNorthM = -130.0)
    assertNull(guess(move, MoveMode.VEHICLE, listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE))))
  }

  @Test
  fun `乗り物としか分からなくても、線路に沿っていれば当てる`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    assertEquals("東西線", guess(move, MoveMode.VEHICLE, listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE))))
  }

  @Test
  fun `乗り物としか分からなくても、地下で点が取れなければ当てる`() {
    val vehicle = listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE))
    assertEquals("東西線 → 南北線", guess(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 40), MoveMode.VEHICLE, vehicle))
  }

  @Test
  fun `乗り物としか分からない短い移動は、点がなければ当てない`() {
    val vehicle = listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE))
    assertNull(guess(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 5), MoveMode.VEHICLE, vehicle))
  }

  @Test
  fun `乗り物としか分からず、点が駅のそばにしかなければ当てない`() {
    // 駅の間が短く、途中の点がどれも駅から 300m 以内で、線路と比べられない
    val move =
      ride(0.0 to 0.0, 0.0 to 550.0).let { m ->
        val points = (0..8).map { point(at(9) + it * MINUTE, eastM = it * 550.0 / 8) }
        m.copy(endMs = points.last().timeMs, path = points)
      }
    assertNull(guess(move, MoveMode.VEHICLE, listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE))))
    assertEquals("東西線", guess(move, MoveMode.TRAIN))
  }

  @Test
  fun `JR の線名の境目をまたぐだけの乗り換えは出さない`() {
    assertNull(guess(ride(30000.0 to 0.0, 30000.0 to 5000.0, 30000.0 to 10000.0)))
  }

  @Test
  fun `乗り換えた路線を順に並べる`() {
    assertEquals("東西線 → 南北線", guess(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 40)))
  }

  @Test
  fun `乗り換えが 2 回でも、つながる乗り継ぎが 1 つなら当てる`() {
    assertEquals("東西線 → 南北線 → 支線", guess(hop(0.0 to 0.0, 8000.0 to 16000.0, minutes = 60)))
  }

  @Test
  fun `バスと車には付けない`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    assertNull(guess(move, MoveMode.BUS, listOf(ActivityEvent(at(9), ActivityKind.IN_BUS))))
    assertNull(guess(move, MoveMode.CAR, listOf(ActivityEvent(at(9), ActivityKind.IN_CAR))))
  }

  @Test
  fun `徒歩の移動には、電車の知らせがなければ付けない`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    assertNull(guess(move, MoveMode.WALK, listOf(ActivityEvent(at(9), ActivityKind.WALKING))))
  }

  @Test
  fun `歩いた時間が長くても、電車の知らせがあれば付ける`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    val events = listOf(ActivityEvent(at(8), ActivityKind.WALKING), ActivityEvent(at(9), ActivityKind.IN_TRAIN))
    assertEquals("東西線", guess(move, MoveMode.WALK, events))
  }

  @Test
  fun `駅から始まらない移動には付けない`() {
    assertNull(guess(hop(-30000.0 to 0.0, 0.0 to 5000.0)))
  }

  @Test
  fun `隣り合う近い駅の間には付けない`() {
    assertNull(guess(hop(0.0 to 0.0, 0.0 to 300.0, minutes = 3)))
  }

  @Test
  fun `線路がつながらない駅の間には付けない`() {
    assertNull(guess(hop(-5000.0 to 0.0, -5000.0 to 7000.0)))
  }

  @Test
  fun `大きく回り込む線路には付けない`() {
    assertNull(guess(hop(-10000.0 to 0.0, -10000.0 to 1000.0)))
  }

  @Test
  fun `乗り物の知らせの前後の点から乗った駅と降りた駅を探す`() {
    // 駅から 2km 離れた所から歩き、駅に着いてから乗り、遅れて乗り物の知らせが届く
    val walkIn = (0..20).map { point(at(8, 30) + it * MINUTE, northM = -2000.0 + it * 100.0) }
    val train = ride(0.0 to 0.0, 0.0 to 5000.0).path
    val walkOut = (1..10).map { point(train.last().timeMs + it * MINUTE, northM = it * 150.0, eastM = 5000.0) }
    val path = walkIn + train + walkOut
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    val events =
      listOf(
        ActivityEvent(at(8, 30), ActivityKind.WALKING),
        ActivityEvent(at(9, 2), ActivityKind.IN_VEHICLE),
        ActivityEvent(train.last().timeMs + MINUTE, ActivityKind.WALKING),
      )
    assertEquals("東西線", guess(move, MoveMode.VEHICLE, events))
  }

  @Test
  fun `区間の外の知らせは使わない`() {
    // 前の日の電車の知らせが残っていても、区間の中の知らせだけを見る
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    val events = listOf(ActivityEvent(at(7), ActivityKind.IN_TRAIN), ActivityEvent(at(8), ActivityKind.WALKING))
    assertNull(guess(move, MoveMode.WALK, events))
  }

  @Test
  fun `路線の並びを矢印でつなぐ`() {
    assertEquals("千代田線 → 京成本線", RailRoute(listOf("千代田線", "京成本線")).label)
  }
}
