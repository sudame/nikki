package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferStaysTest {
  private fun spot(northM: Double) = point(0, northM = northM).let { it.latitude to it.longitude }

  /** 北へ 3km の所に「見本中央」駅がある、架空の路線網。 */
  private val railways =
    RailFixture()
      .apply {
        val line = line("見本線", listOf(0.0 to 0.0, 10_000.0 to 0.0))
        station("見本南", line, 0.0, 0.0)
        station("見本中央", line, 3_000.0, 0.0)
        station("見本北", line, 6_000.0, 0.0)
      }.build()

  /**
   * 家から南の駅まで乗り、途中の [middleNorthM] の地点で [waitMin] 分の滞在をはさんで、北の駅まで乗った日の取り込み。
   * 乗り物の手段は前が [before]、後が [after]。
   */
  private fun day(
    waitMin: Int = 12,
    middleNorthM: Double = 3_000.0,
    before: String = "IN_TRAIN",
    after: String = "IN_TRAIN",
    withRailways: Boolean = true,
    railways: RailNetwork = this.railways,
    steps: List<StepSample> = emptyList(),
    places: List<KnownPlace> = emptyList(),
  ): DayTimeline {
    val wait = 9 * 60 + 10 + waitMin
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9), spot(0.0).first, spot(0.0).second, null),
        TimelineSegment.Activity(at(9), at(9, 10), spot(0.0), spot(middleNorthM), before),
        TimelineSegment.Visit(at(9, 10), at(wait / 60, wait % 60), spot(middleNorthM).first, spot(middleNorthM).second, null),
        TimelineSegment.Activity(at(wait / 60, wait % 60), at(10), spot(middleNorthM), spot(6_000.0), after),
        TimelineSegment.Visit(at(10), at(12), spot(6_000.0).first, spot(6_000.0).second, null),
      )
    val records = GoogleTimeline.convert(segments)
    val input = DayInput(records.points, steps, emptyList(), emptyList(), places, records.activities, railways.takeIf { withRailways })
    return Timeline.build(DAY, TOKYO, input)
  }

  private fun kinds(timeline: DayTimeline) = timeline.traces.filter { it !is DayGap }.map { it::class }

  private val joined = listOf(DayStay::class, DayMove::class, DayStay::class)
  private val apart = listOf(DayStay::class, DayMove::class, DayStay::class, DayMove::class, DayStay::class)

  @Test
  fun `取り込んだ日の乗り物と乗り物の間の駅での短い滞在は、前後の移動とまとめる`() {
    val timeline = day()
    assertEquals(joined, kinds(timeline))
    val move = timeline.moves.single()
    assertEquals(at(9), move.startMs)
    assertEquals(at(10), move.endMs)
    // 前後の区切りと路線はまとめる前のまま並べ、12 分の待ちは半分ずつ前後の区切りに入れる
    assertEquals(listOf(MoveMode.TRAIN, MoveMode.TRAIN), move.legs.map { it.mode })
    assertEquals(listOf(at(9) to at(9, 16), at(9, 16) to at(10)), move.legs.map { it.startMs to it.endMs })
  }

  @Test
  fun `路線の付かない同じ手段の区切りは、1 つにする`() {
    // 路線網の外を走った乗り物。駅は滞在の近くにだけある
    val far =
      RailFixture()
        .apply {
          val line = line("見本支線", listOf(3_000.0 to 0.0, 3_000.0 to 100.0))
          station("見本中央", line, 3_000.0, 0.0)
        }.build()
    val timeline = day(before = "IN_VEHICLE", after = "IN_VEHICLE", railways = far)
    assertEquals(joined, kinds(timeline))
    val legs = timeline.moves.single().legs
    assertEquals(listOf(null), legs.map { it.rail })
    assertEquals(listOf(at(9) to at(10)), legs.map { it.startMs to it.endMs })
  }

  @Test
  fun `まとめた移動の区切りの歩数の和は、移動の歩数と同じになる`() {
    val steps = listOf(StepSample(at(9), at(10), 600))
    val timeline = day(steps = steps)
    val move = timeline.moves.single()
    assertEquals(600L, move.steps)
    assertEquals(600L, move.legs.sumOf { it.steps })
  }

  @Test
  fun `20 分以上の滞在はまとめない`() {
    assertEquals(apart, kinds(day(waitMin = 20)))
    assertEquals(joined, kinds(day(waitMin = 19)))
  }

  @Test
  fun `駅から離れた所での滞在はまとめない`() {
    // 見本南と見本中央の間。どちらの駅からも、駅の近くとみなす 150m より遠い
    assertEquals(apart, kinds(day(middleNorthM = 1_500.0)))
  }

  @Test
  fun `路線網がなければまとめない`() {
    assertEquals(apart, kinds(day(withRailways = false)))
  }

  @Test
  fun `前後のどちらかが徒歩や車やバスならまとめない`() {
    assertEquals(apart, kinds(day(before = "WALKING")))
    assertEquals(apart, kinds(day(after = "WALKING")))
    assertEquals(apart, kinds(day(after = "IN_PASSENGER_VEHICLE")))
    assertEquals(apart, kinds(day(before = "IN_BUS")))
  }

  @Test
  fun `手段を分ける前の乗り物の知らせでもまとめる`() {
    assertEquals(joined, kinds(day(before = "IN_VEHICLE", after = "IN_VEHICLE")))
  }

  @Test
  fun `自分で記録した日の駅での滞在はまとめない`() {
    // 止まっていた知らせが自分の記録のもの。Google の区切りではないので、駅で待っていたのかもしれない
    val points = still(at(7), at(9)) + still(at(9, 10), at(9, 22), northM = 3_000.0) + still(at(10), at(12), northM = 6_000.0)
    val activities =
      listOf(
        ActivityEvent(at(7), ActivityKind.STILL),
        ActivityEvent(at(9), ActivityKind.IN_VEHICLE),
        ActivityEvent(at(9, 10), ActivityKind.STILL),
        ActivityEvent(at(9, 22), ActivityKind.IN_VEHICLE),
        ActivityEvent(at(10), ActivityKind.STILL),
      )
    val input = DayInput(points, emptyList(), emptyList(), emptyList(), emptyList(), activities, railways)
    assertEquals(apart, kinds(Timeline.build(DAY, TOKYO, input)))
  }

  @Test
  fun `前後の区切りの路線は、まとめる前のまま残す`() {
    val stayPoints = still(at(9, 10), at(9, 22), northM = 3_000.0, everyMs = 6 * MINUTE)
    val stay = Stay(at(9, 10), at(9, 22), stayPoints.first().latitude, stayPoints.first().longitude, stayPoints)

    fun move(
      from: LocationPoint,
      to: LocationPoint,
      line: String,
    ): DayMove {
      val path = listOf(from, to)
      return DayMove(Move(from.timeMs, to.timeMs, path), listOf(Leg(from.timeMs, to.timeMs, MoveMode.TRAIN, path, 0, RailRoute(listOf(line)))), 0)
    }
    val before = move(point(at(9)), stayPoints.first(), "見本線")
    val after = move(stayPoints.last(), point(at(10), northM = 6_000.0), "見本支線")
    val activities =
      listOf(
        ActivityEvent(at(9), ActivityKind.IN_TRAIN, imported = true),
        ActivityEvent(at(9, 10), ActivityKind.STILL, imported = true),
        ActivityEvent(at(9, 22), ActivityKind.IN_TRAIN, imported = true),
      )
    val joined = TransferStays.join(listOf(before, DayStay(stay, null, 0), after), activities, emptyList(), railways)
    val move = joined.single() as DayMove
    assertEquals(listOf("見本線", "見本支線"), move.legs.map { it.rail?.label })
    assertEquals(listOf(at(9) to at(9, 16), at(9, 16) to at(10)), move.legs.map { it.startMs to it.endMs })
    assertEquals(3_000.0 + 3_000.0, move.distanceM, 10.0)
  }

  @Test
  fun `名前付きの場所に当たった滞在はまとめない`() {
    val shop = KnownPlace(1, "駅の中の見本パン店", spot(3_000.0).first, spot(3_000.0).second)
    assertEquals(apart, kinds(day(places = listOf(shop))))
  }

  @Test
  fun `乗り換えが続けば、1 つの移動にまとめる`() {
    val stop = { northM: Double -> spot(northM).first to spot(northM).second }
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9), stop(0.0).first, stop(0.0).second, null),
        TimelineSegment.Activity(at(9), at(9, 10), spot(0.0), spot(3_000.0), "IN_TRAIN"),
        TimelineSegment.Visit(at(9, 10), at(9, 22), stop(3_000.0).first, stop(3_000.0).second, null),
        TimelineSegment.Activity(at(9, 22), at(9, 40), spot(3_000.0), spot(6_000.0), "IN_TRAIN"),
        TimelineSegment.Visit(at(9, 40), at(9, 52), stop(6_000.0).first, stop(6_000.0).second, null),
        TimelineSegment.Activity(at(9, 52), at(10, 10), spot(6_000.0), spot(9_000.0), "IN_TRAIN"),
        TimelineSegment.Visit(at(10, 10), at(12), stop(9_000.0).first, stop(9_000.0).second, null),
      )
    val records = GoogleTimeline.convert(segments)
    val steps = listOf(StepSample(at(9), at(10, 10), 700))
    val input = DayInput(records.points, steps, emptyList(), emptyList(), emptyList(), records.activities, railways)
    val timeline = Timeline.build(DAY, TOKYO, input)
    assertEquals(joined, kinds(timeline))
    val move = timeline.moves.single()
    assertEquals(at(9) to at(10, 10), move.startMs to move.endMs)
    assertEquals(at(9) to at(10, 10), move.legs.first().startMs to move.legs.last().endMs)
    assertTrue(move.legs.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
    assertEquals(700L, move.legs.sumOf { it.steps })
  }

  @Test
  fun `滞在の間に知らせがなければまとめない`() {
    val records =
      GoogleTimeline.convert(
        listOf(
          TimelineSegment.Visit(at(7), at(9), spot(0.0).first, spot(0.0).second, null),
          TimelineSegment.Activity(at(9), at(9, 10), spot(0.0), spot(3_000.0), "IN_TRAIN"),
          TimelineSegment.Visit(at(9, 10), at(9, 22), spot(3_000.0).first, spot(3_000.0).second, null),
          TimelineSegment.Activity(at(9, 22), at(10), spot(3_000.0), spot(6_000.0), "IN_TRAIN"),
          TimelineSegment.Visit(at(10), at(12), spot(6_000.0).first, spot(6_000.0).second, null),
        ),
      )
    // 滞在の始まりの止まっていた知らせを落とす
    val activities = records.activities.filterNot { it.timeMs == at(9, 10) }
    val input = DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), activities, railways)
    assertEquals(apart, kinds(Timeline.build(DAY, TOKYO, input)))
  }
}
