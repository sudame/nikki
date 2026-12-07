package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferStaysTest {
  private fun spot(northM: Double) = point(0, northM = northM).let { it.latitude to it.longitude }

  /**
   * 北へ 3km の所に「見本中央」駅がある、架空の路線網。見本中央と見本北では、南北の見本線から東西の路線に乗り換えられる。
   * 線路の形は両端の 2 点だけなので、[day] で見本中央から乗った後の区切りには路線が付かない。そのため、乗り換えのできる駅かどうかでまとめるかが決まる。
   */
  private val railways =
    RailFixture()
      .apply {
        val line = line("見本線", listOf(0.0 to 0.0, 10_000.0 to 0.0))
        station("見本南", line, 0.0, 0.0)
        station("見本中央", line, 3_000.0, 0.0)
        station("見本北", line, 6_000.0, 0.0)
        crossing()
        val north = line("見本北横線", listOf(6_000.0 to -3_000.0, 6_000.0 to 3_000.0))
        station("見本北", north, 6_000.0, 0.0)
      }.build()

  /** 見本中央を乗り換えのできる駅にする、東西の路線。 */
  private fun RailFixture.crossing() {
    val cross = line("見本横線", listOf(3_000.0 to -3_000.0, 3_000.0 to 3_000.0))
    station("見本中央", cross, 3_000.0, 0.0)
  }

  /** [railways] から東西の路線を除いた路線網。どの駅にも見本線しか止まらない。 */
  private val single =
    RailFixture()
      .apply {
        val line = line("見本線", listOf(0.0 to 0.0, 10_000.0 to 0.0))
        station("見本南", line, 0.0, 0.0)
        station("見本中央", line, 3_000.0, 0.0)
        station("見本北", line, 6_000.0, 0.0)
      }.build()

  /**
   * 家から南の駅まで乗り、途中の [middleNorthM] の地点で [waitMin] 分の滞在をはさんで、[endNorthM] の所まで乗った日の取り込み。
   * 乗り物の手段は前が [before]、後が [after]。[homeOverlapSec] は家の滞在が前の乗り物の始まりより後ろに延びた秒数、
   * [earlySec] は次の乗り物が駅での滞在の終わりより前に始まった秒数。
   */
  private fun day(
    waitMin: Int = 12,
    middleNorthM: Double = 3_000.0,
    endNorthM: Double = 6_000.0,
    before: String = "IN_TRAIN",
    after: String = "IN_TRAIN",
    withRailways: Boolean = true,
    railways: RailNetwork = this.railways,
    steps: List<StepSample> = emptyList(),
    places: List<KnownPlace> = emptyList(),
    homeOverlapSec: Int = 0,
    earlySec: Int = 0,
    extra: List<TimelineSegment> = emptyList(),
  ): DayTimeline {
    val waitEnd = at(9, 10) + waitMin * MINUTE
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9) + homeOverlapSec * 1000L, spot(0.0).first, spot(0.0).second, null),
        TimelineSegment.Activity(at(9), at(9, 10), spot(0.0), spot(middleNorthM), before),
        TimelineSegment.Visit(at(9, 10), waitEnd, spot(middleNorthM).first, spot(middleNorthM).second, null),
        TimelineSegment.Activity(waitEnd - earlySec * 1000L, at(10), spot(middleNorthM), spot(endNorthM), after),
        TimelineSegment.Visit(at(10), at(12), spot(endNorthM).first, spot(endNorthM).second, null),
      ) + extra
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
    // 路線網の外を走った乗り物。路線は滞在の近くと、出発点と着いた所から東へ 1.5km の所にだけある。
    // 区切りのどの点も駅から 3km より十分に近く、線路のない所を走ったとはみなさない
    val far =
      RailFixture()
        .apply {
          val line = line("見本支線", listOf(3_000.0 to 0.0, 3_000.0 to 100.0))
          station("見本中央", line, 3_000.0, 0.0)
          crossing()
          val south = line("見本南支線", listOf(0.0 to 1_500.0, 0.0 to 1_600.0))
          station("見本南東", south, 0.0, 1_500.0)
          val north = line("見本北支線", listOf(6_000.0 to 1_500.0, 6_000.0 to 1_600.0))
          station("見本北東", north, 6_000.0, 1_500.0)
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
    // 見本中央には見本線しか止まらないが、前後の区切りの路線が分かっていて違うので、乗り換えとみなす
    val joined = TransferStays.join(listOf(before, DayStay(stay, null, 0), after), activities, emptyList(), single)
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

  @Test
  fun `駅そのものを登録した名前付きの場所に当たった滞在はまとめる`() {
    val named = KnownPlace(2, "見本中央駅", spot(3_000.0).first, spot(3_000.0).second)
    assertEquals(joined, kinds(day(places = listOf(named))))
    // 候補から選んだ施設（名前は空）で、中心が駅の上にあるもの
    val picked = KnownPlace(3, "", spot(3_000.0).first, spot(3_000.0).second, placeId = "station-place")
    assertEquals(joined, kinds(day(places = listOf(picked))))
  }

  @Test
  fun `候補から選んだ施設の中心が駅から離れていれば、駅の中の店とみなしてまとめない`() {
    // 中心は駅から 80m。半径を広げて、駅での滞在に当たるようにしてある
    val shop = KnownPlace(4, "", spot(3_080.0).first, spot(3_080.0).second, radiusM = 120.0, placeId = "shop-place")
    assertEquals(apart, kinds(day(places = listOf(shop))))
  }

  @Test
  fun `出発した所へ戻る往復なら、駅での滞在をまとめない`() {
    assertEquals(apart, kinds(day(endNorthM = 0.0)))
    assertEquals(apart, kinds(day(endNorthM = 1_000.0)))
  }

  @Test
  fun `滞在の端と乗り物の知らせが数十秒ずれていても、まとめる`() {
    // 次の電車が、駅での滞在の終わりの 20 秒前に始まった
    assertEquals(joined, kinds(day(earlySec = 20)))
    // 家の滞在が、前の電車の始まりより 30 秒後ろに延びた
    assertEquals(joined, kinds(day(homeOverlapSec = 30)))
    // 2 分ずれていれば、同じ乗り換えとはみなさない
    assertEquals(apart, kinds(day(earlySec = 120)))
  }

  @Test
  fun `手段を分けた後の取り込みで、電車と書いていない乗り物はまとめない`() {
    assertEquals(apart, kinds(day(after = "FLYING")))
    // 同じ日に電車・バス・車の知らせがあれば手段を分けた後の取り込みで、乗り物は電車でも車でもない
    val bus = listOf(TimelineSegment.Activity(at(13), at(13, 30), spot(6_000.0), spot(7_000.0), "IN_BUS"))
    val stays = day(before = "IN_VEHICLE", after = "IN_VEHICLE", extra = bus).stays.map { it.startMs }
    assertTrue(at(9, 10) in stays)
  }

  @Test
  fun `日の窓の始まりをまたいで乗っていた電車の後の乗り換えもまとめる`() {
    // 3:50 に乗った電車が 4 時をまたぎ、4:05 から 12 分駅にいて、また乗った。4 時で切った前の移動の始まりより、電車の知らせが前にある
    val segments =
      listOf(
        TimelineSegment.Visit(at(2), at(3, 50), spot(0.0).first, spot(0.0).second, null),
        TimelineSegment.Activity(at(3, 50), at(4, 5), spot(0.0), spot(3_000.0), "IN_TRAIN"),
        TimelineSegment.Visit(at(4, 5), at(4, 17), spot(3_000.0).first, spot(3_000.0).second, null),
        TimelineSegment.Activity(at(4, 17), at(4, 40), spot(3_000.0), spot(6_000.0), "IN_TRAIN"),
        TimelineSegment.Visit(at(4, 40), at(6), spot(6_000.0).first, spot(6_000.0).second, null),
      )
    val records = GoogleTimeline.convert(segments)
    val input = DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), records.activities, railways)
    val timeline = Timeline.build(DAY, TOKYO, input)
    assertEquals(listOf(DayMove::class, DayStay::class), kinds(timeline))
    assertEquals(at(4) to at(4, 40), timeline.moves.single().let { it.startMs to it.endMs })
  }

  @Test
  fun `道の駅を登録した名前付きの場所はまとめない`() {
    val roadside = KnownPlace(5, "見本の道の駅", spot(3_000.0).first, spot(3_000.0).second)
    assertEquals(apart, kinds(day(places = listOf(roadside))))
  }

  @Test
  fun `前後の区切りが鉄道の駅から大きく離れた所を通れば、電車ではないのでまとめない`() {
    // 駅を出た後の乗り物が、どの駅からも 3km より離れた東の道を回って北の駅へ着いた。バスか車である
    val detour = listOf(TimelineSegment.Path(listOf(at(9, 40) to point(0, northM = 4_500.0, eastM = 4_000.0).let { it.latitude to it.longitude })))
    assertEquals(apart, kinds(day(before = "IN_VEHICLE", after = "IN_VEHICLE", extra = detour)))
    // 線路のそばを走っていれば、これまでどおりまとめる
    val along = listOf(TimelineSegment.Path(listOf(at(9, 40) to point(0, northM = 4_500.0, eastM = 200.0).let { it.latitude to it.longitude })))
    assertEquals(joined, kinds(day(before = "IN_VEHICLE", after = "IN_VEHICLE", extra = along)))
  }

  @Test
  fun `電車と分かっている乗車は、駅から大きく離れた所を通ってもまとめる`() {
    // 駅と駅の間が長い路線。駅を出た後の電車が、どの駅からも 3km より離れた所を通った
    val between = listOf(TimelineSegment.Path(listOf(at(9, 40) to point(0, northM = 4_500.0, eastM = 4_000.0).let { it.latitude to it.longitude })))
    assertEquals(joined, kinds(day(extra = between)))
  }

  /** 南の駅から [stopNorthM] の駅まで乗り、12 分いてから [endNorthM] の駅まで乗った日を、[network] の路線網で組み立てる。どちらの乗車も 10 分で 3km 進む。 */
  private fun rideTwice(
    network: RailNetwork,
    stopNorthM: Double = 3_000.0,
    endNorthM: Double = 6_000.0,
  ): DayTimeline {
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9), spot(0.0).first, spot(0.0).second, null),
        TimelineSegment.Activity(at(9), at(9, 10), spot(0.0), spot(stopNorthM), "IN_TRAIN"),
        TimelineSegment.Visit(at(9, 10), at(9, 22), spot(stopNorthM).first, spot(stopNorthM).second, null),
        TimelineSegment.Activity(at(9, 22), at(9, 32), spot(stopNorthM), spot(endNorthM), "IN_TRAIN"),
        TimelineSegment.Visit(at(9, 32), at(12), spot(endNorthM).first, spot(endNorthM).second, null),
      )
    val records = GoogleTimeline.convert(segments)
    val input = DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), records.activities, network)
    return Timeline.build(DAY, TOKYO, input)
  }

  @Test
  fun `同じ路線の途中の駅での短い滞在は、乗り換えではないのでまとめない`() {
    // 見本線を南から北へ乗り続け、乗り換えのできる見本中央で 12 分降りていた。
    // 線路の形は 1km ごとに点を打つ。両端の 2 点だけでは、途中の駅から乗った後の路線が推測されない
    val straight =
      RailFixture()
        .apply {
          val line = line("見本線", straightLine(0.0 to 0.0, 10_000.0 to 0.0))
          station("見本南", line, 0.0, 0.0)
          station("見本中央", line, 3_000.0, 0.0)
          station("見本北", line, 6_000.0, 0.0)
          crossing()
        }.build()
    val timeline = rideTwice(straight)
    assertEquals(apart, kinds(timeline))
    assertEquals(
      listOf("見本線", "見本線"),
      timeline.moves.map {
        it.legs
          .single()
          .rail
          ?.label
      },
    )
    assertTrue(at(9, 10) in timeline.stays.map { it.startMs })
  }

  @Test
  fun `路線が変わる乗り換えの駅での短い滞在は、まとめる`() {
    // 見本中央で、見本南線から見本北線へ乗り換えた
    val transfer =
      RailFixture()
        .apply {
          val south = line("見本南線", listOf(0.0 to 0.0, 3_000.0 to 0.0))
          station("見本南", south, 0.0, 0.0)
          station("見本中央", south, 3_000.0, 0.0)
          val north = line("見本北線", listOf(3_000.0 to 0.0, 10_000.0 to 0.0))
          station("見本中央", north, 3_000.0, 0.0)
          station("見本北", north, 6_000.0, 0.0)
        }.build()
    val timeline = rideTwice(transfer)
    assertEquals(joined, kinds(timeline))
    assertEquals(
      listOf("見本南線", "見本北線"),
      timeline.moves
        .single()
        .legs
        .map { it.rail?.label },
    )
  }

  @Test
  fun `後の区切りの路線が分からなくても、1 つの路線にしかない駅での短い滞在はまとめない`() {
    // 見本中央に止まる路線が見本線だけで、乗り換えられない
    val timeline = day(railways = single)
    assertEquals(apart, kinds(timeline))
    assertEquals(
      listOf("見本線", null),
      timeline.moves.map {
        it.legs
          .single()
          .rail
          ?.label
      },
    )
  }
}
