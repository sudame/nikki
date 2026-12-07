package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
  private val home = KnownPlace(1, "自宅", point(0).latitude, point(0).longitude)
  private val commute =
    still(at(7), at(9)) + walk(at(9), at(9, 20), 0.0, 3000.0) + still(at(9, 20), at(12), northM = 3000.0)

  private fun input(
    points: List<LocationPoint> = commute,
    steps: List<StepSample> = emptyList(),
    photos: List<Photo> = emptyList(),
    notes: List<Note> = emptyList(),
    places: List<KnownPlace> = listOf(home),
    activities: List<ActivityEvent> = emptyList(),
  ) = DayInput(points, steps, photos, notes, places, activities)

  @Test
  fun `滞在に名前付きの場所を当てる`() {
    val timeline = Timeline.build(DAY, TOKYO, input())
    val stays = timeline.stays
    assertEquals("自宅", stays[0].place?.name)
    assertNull(stays[1].place)
  }

  @Test
  fun `駅と近くの店を別々に登録すれば、それぞれの滞在に正しく当たる`() {
    val station = KnownPlace(2, "見本の駅", point(0).latitude, point(0).longitude)
    val bar = KnownPlace(3, "見本の店", point(0, northM = 80.0).latitude, point(0).longitude)
    val atStation = StayDetector.traces(still(at(8), at(8, 15), northM = 10.0)).single() as Stay
    val atBar = StayDetector.traces(still(at(20), at(22), northM = 75.0)).single() as Stay

    assertEquals("見本の駅", Timeline.matchPlace(atStation, listOf(station, bar))?.name)
    assertEquals("見本の店", Timeline.matchPlace(atBar, listOf(station, bar))?.name)
  }

  @Test
  fun `離れた滞在で名前を変えるときは、別の場所として登録するのを勧める`() {
    val station = KnownPlace(2, "見本の駅", point(0).latitude, point(0).longitude)
    val near = StayDetector.traces(still(at(8), at(8, 15), northM = 5.0)).single() as Stay
    val far = StayDetector.traces(still(at(20), at(22), northM = 25.0)).single() as Stay

    assertEquals(false, PlaceChoice.suggestSeparate(near, station))
    assertEquals(true, PlaceChoice.suggestSeparate(far, station))
  }

  @Test
  fun `半径の外の場所は当てない`() {
    val far = KnownPlace(2, "遠く", point(0, northM = 500.0).latitude, point(0).longitude, radiusM = 100.0)
    val stay = StayDetector.traces(still(at(9), at(9, 30))).single() as Stay
    assertNull(Timeline.matchPlace(stay, listOf(far)))
  }

  @Test
  fun `近い場所が複数あればいちばん近いものを当てる`() {
    val near = KnownPlace(2, "となり", point(0, northM = 50.0).latitude, point(0).longitude)
    val stay = StayDetector.traces(still(at(9), at(9, 30), northM = 40.0)).single() as Stay
    assertEquals("となり", Timeline.matchPlace(stay, listOf(home, near))?.name)
  }

  @Test
  fun `足どりごとに歩数を数え、移動の手段を決める`() {
    val steps = listOf(StepSample(at(9), at(9, 20), 2000), StepSample(at(10), at(10, 10), 300))
    // 20 分で 2400m（時速 7.2km）急いで歩いた
    val points = still(at(7), at(9)) + walk(at(9), at(9, 20), 0.0, 2400.0) + still(at(9, 20), at(12), northM = 2400.0)
    val timeline = Timeline.build(DAY, TOKYO, input(points = points, steps = steps))
    val move = timeline.moves.single()
    val office = timeline.stays.last()

    assertEquals(2000L, move.steps)
    assertEquals(MoveMode.WALK, move.mode)
    assertEquals(300L, office.steps)
    assertEquals(2300L, timeline.totalSteps)
    assertEquals(24, timeline.hourlySteps.size)
    assertEquals(2000L, timeline.hourlySteps[5])
  }

  @Test
  fun `その日の写真と一言を時刻の順に持つ`() {
    val photos = listOf(Photo(2, at(11)), Photo(1, at(9, 10)))
    val notes = listOf(Note(1, at(8), null, "朝ごはん"))
    val timeline = Timeline.build(DAY, TOKYO, input(photos = photos, notes = notes))

    assertEquals(listOf(1L, 2L), timeline.photos.map { it.id })
    assertEquals(listOf("朝ごはん"), timeline.notes.map { it.text })
  }

  @Test
  fun `点がなければ、1 日がまるごと記録なしになる`() {
    val timeline = Timeline.build(DAY, TOKYO, input(points = emptyList(), photos = listOf(Photo(1, at(9))), notes = listOf(Note(1, at(9), null, "メモ"))))
    val gap = timeline.traces.single() as DayGap

    assertEquals(timeline.startMs, gap.startMs)
    assertEquals(timeline.endMs, gap.endMs)
    assertNull(gap.trace.before)
    assertNull(gap.trace.after)
    assertTrue(timeline.unrecorded)
    assertEquals(1, timeline.photos.size)
    assertEquals(1, timeline.notes.size)
  }

  @Test
  fun `点のない日の始まりと終わりは記録なしで埋め、足どりは 1 日をすき間なく覆う`() {
    val timeline = Timeline.build(DAY, TOKYO, input())
    val traces = timeline.traces

    assertEquals(listOf(DayGap::class, DayStay::class, DayMove::class, DayStay::class, DayGap::class), traces.map { it::class })
    assertEquals(timeline.startMs, traces.first().startMs)
    assertEquals(at(7), traces[0].endMs)
    assertEquals(at(12), traces[4].startMs)
    assertEquals(timeline.endMs, traces.last().endMs)
    assertEquals(at(7), (traces[0] as DayGap).trace.after?.timeMs)
    assertEquals(at(12), (traces[4] as DayGap).trace.before?.timeMs)
    assertTrue(traces.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
    assertTrue(!timeline.unrecorded)
  }

  @Test
  fun `何時間も点がなく別の場所に移っていた間は、乗り物の移動ではなく記録なしにする`() {
    // 2 時間点が取れず、その間に 28km 離れた。平均の速さは時速 14km で、乗り物の速さに見える
    val points = still(at(7), at(9)) + still(at(11), at(12), northM = 28_000.0)
    val traces = Timeline.build(DAY, TOKYO, input(points = points)).traces

    assertEquals(listOf(DayGap::class, DayStay::class, DayGap::class, DayStay::class, DayGap::class), traces.map { it::class })
    val gap = traces[2] as DayGap
    assertEquals(at(9), gap.startMs)
    assertEquals(at(11), gap.endMs)
    assertEquals(at(9), gap.trace.before?.timeMs)
    assertEquals(at(11), gap.trace.after?.timeMs)
  }

  @Test
  fun `ほかの日の写真と一言は入れない`() {
    val photos = listOf(Photo(1, at(3)), Photo(2, at(5, 0, DAY.plusDays(1))))
    val timeline = Timeline.build(DAY, TOKYO, input(photos = photos))
    assertTrue(timeline.photos.isEmpty())
  }

  @Test
  fun `日をまたぐ滞在は日の境目で切る`() {
    val night = still(at(22), at(6, 0, DAY.plusDays(1)), everyMs = 10 * MINUTE)
    val today = Timeline.build(DAY, TOKYO, input(points = night))
    val tomorrow = Timeline.build(DAY.plusDays(1), TOKYO, input(points = night))

    assertEquals(at(22), today.stays.single().startMs)
    assertEquals(at(4, 0, DAY.plusDays(1)), today.stays.single().endMs)
    assertEquals(at(4, 0, DAY.plusDays(1)), tomorrow.stays.single().startMs)
    assertEquals(at(6, 0, DAY.plusDays(1)), tomorrow.stays.single().endMs)
    assertEquals(tomorrow.startMs, tomorrow.traces.first().startMs)
  }

  @Test
  fun `日をまたぐ滞在の長さは、切る前の始まりから終わりまでを数える`() {
    val night = still(at(22), at(6, 0, DAY.plusDays(1)), everyMs = 10 * MINUTE)
    val today = Timeline.build(DAY, TOKYO, input(points = night)).stays.single()
    val tomorrow = Timeline.build(DAY.plusDays(1), TOKYO, input(points = night)).stays.single()

    assertEquals(at(22), today.wholeStartMs)
    assertEquals(at(6, 0, DAY.plusDays(1)), today.wholeEndMs)
    assertEquals(8 * 60 * MINUTE, today.lengthMs(today.endMs))
    assertEquals(8 * 60 * MINUTE, tomorrow.lengthMs(tomorrow.endMs))
  }

  @Test
  fun `前の日から続いていまも続く滞在の長さは、切る前の始まりからいままでを数える`() {
    val night = still(at(22, 0, DAY.minusDays(1)), at(9), everyMs = 10 * MINUTE)
    val stay = Timeline.build(DAY, TOKYO, input(points = night), nowMs = at(9, 5)).stays.single()

    assertEquals(at(4), stay.startMs)
    assertEquals((11 * 60 + 5) * MINUTE, stay.lengthMs(at(9, 5)))
  }

  @Test
  fun `家から出ない週末も、どの日の画面でも同じ長さを出す`() {
    // 土曜 19:00 に帰宅し、日曜はずっと家にいて、月曜 8:00 に出かけた
    val saturday = DAY.minusDays(1)
    val monday = DAY.plusDays(1)
    val stored =
      walk(at(18, 40, saturday), at(19, 0, saturday), -2000.0, 0.0) +
        still(at(19, 0, saturday), at(8, 0, monday), everyMs = 10 * MINUTE).drop(1) +
        walk(at(8, 0, monday), at(8, 20, monday), 0.0, 2000.0).drop(1)

    val lengths =
      listOf(saturday, DAY, monday).map { date ->
        val (from, to) = Timeline.readRange(date, TOKYO)
        val stay = Timeline.build(date, TOKYO, input(points = stored.filter { it.timeMs in from until to })).stays.single()
        stay.lengthMs(stay.endMs)
      }

    // 出かけて 1 分後の点はまだ家の半径の内にあるので、滞在は 8:01 まで続く
    assertEquals(List(3) { (37 * 60 + 1) * MINUTE }, lengths)
  }

  @Test
  fun `窓の中で始まって終わる滞在の長さは、行の始まりから終わりまで`() {
    val stay = Timeline.build(DAY, TOKYO, input()).stays.first()

    assertEquals(stay.startMs, stay.wholeStartMs)
    assertEquals(stay.endMs, stay.wholeEndMs)
    assertEquals(Format.span(stay.startMs, stay.endMs), stay.lengthMs(stay.endMs))
  }

  @Test
  fun `日をまたぐ移動は経路を境目の前後の点まで残す`() {
    val points =
      still(at(2, 0, DAY.plusDays(1)), at(3, 30, DAY.plusDays(1))) +
        walk(at(3, 30, DAY.plusDays(1)), at(4, 30, DAY.plusDays(1)), 0.0, 3000.0) +
        still(at(4, 30, DAY.plusDays(1)), at(5, 0, DAY.plusDays(1)), northM = 3000.0)
    val timeline = Timeline.build(DAY, TOKYO, input(points = points))
    val move = timeline.moves.last()

    assertEquals(at(4, 0, DAY.plusDays(1)), move.endMs)
    // 4 時ちょうどの点と、その次の点まで残る
    assertEquals(
      at(4, 1, DAY.plusDays(1)),
      move.trace.path
        .last()
        .timeMs,
    )
    // 道のりは、日の中の分（滞在の端を除いた 3:32 から 4:00、1 分に 50m）だけを数える
    assertEquals(1400.0, move.distanceM, 30.0)
    assertTrue(move.trace.distanceM > move.distanceM)
  }

  @Test
  fun `ほかの日だけの足どりは入れない`() {
    val timeline = Timeline.build(DAY.plusDays(3), TOKYO, input())
    assertTrue(timeline.unrecorded)
  }

  @Test
  fun `駅から駅への電車の移動に路線を付け、手段を電車にする`() {
    val railways =
      RailFixture()
        .apply {
          val line = line("見本線", straightLine(0.0 to 0.0, 3000.0 to 0.0))
          station("南の駅", line, 0.0, 0.0)
          station("北の駅", line, 3000.0, 0.0)
        }.build()
    val activities = listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE), ActivityEvent(at(9, 20), ActivityKind.STILL))
    val move = Timeline.build(DAY, TOKYO, input(activities = activities).copy(railways = railways)).moves.single()
    assertEquals(listOf("見本線"), move.rail?.lines)
    assertEquals(MoveMode.TRAIN, move.mode)

    val without = Timeline.build(DAY, TOKYO, input(activities = activities)).moves.single()
    assertNull(without.rail)
    assertEquals(MoveMode.VEHICLE, without.mode)
  }

  @Test
  fun `徒歩と電車と徒歩の移動を区切りに分け、電車の区切りに路線と駅を付ける`() {
    val railways =
      RailFixture()
        .apply {
          val line = line("見本線", straightLine(600.0 to 0.0, 5600.0 to 0.0))
          station("南", line, 600.0, 0.0)
          station("北", line, 5600.0, 0.0)
        }.build()
    // 歩いて駅へ行き、2 分待って乗り、降りてまた歩く。歩いた時間の方が乗っていた時間より長い
    val points =
      still(at(7), at(8)) +
        walk(at(8), at(8, 8), 0.0, 600.0) +
        still(at(8, 8), at(8, 10), northM = 600.0) +
        walk(at(8, 10), at(8, 20), 600.0, 5600.0) +
        point(at(8, 20), northM = 5600.0) +
        walk(at(8, 20), at(8, 28), 5600.0, 6200.0) +
        still(at(8, 28), at(10), northM = 6200.0)
    val activities =
      listOf(
        ActivityEvent(at(8), ActivityKind.WALKING),
        ActivityEvent(at(8, 8), ActivityKind.STILL),
        ActivityEvent(at(8, 10), ActivityKind.IN_VEHICLE),
        ActivityEvent(at(8, 20), ActivityKind.WALKING),
        ActivityEvent(at(8, 28), ActivityKind.STILL),
      )
    val steps = listOf(StepSample(at(8, 2), at(8, 7), 900), StepSample(at(8, 21), at(8, 26), 800))
    val timeline = Timeline.build(DAY, TOKYO, input(points = points, steps = steps, activities = activities).copy(railways = railways))
    val move = timeline.moves.single()

    assertEquals(listOf(MoveMode.WALK, MoveMode.TRAIN, MoveMode.WALK), move.legs.map { it.mode })
    assertEquals(listOf(900L, 0L, 800L), move.legs.map { it.steps })
    assertEquals("南駅 見本線 北駅", move.legs[1].rail?.detail)
    assertEquals(MoveMode.TRAIN, move.mode)
    assertEquals(listOf("見本線"), move.rail?.lines)
    assertEquals("徒歩 → 電車（見本線） → 徒歩", move.summary)
  }

  @Test
  fun `日の始まりの記録なしと、点が抜けた記録なしが続けば 1 つにまとめる`() {
    // その日の最初の点のあと、すぐに 3 時間点が抜けた
    val points = listOf(point(at(9), northM = -5000.0)) + still(at(12), at(13))
    val traces = Timeline.build(DAY, TOKYO, input(points = points)).traces

    assertEquals(listOf(DayGap::class, DayStay::class, DayGap::class), traces.map { it::class })
    assertEquals(at(12), (traces[0] as DayGap).trace.after?.timeMs)
  }

  @Test
  fun `記録なしの始まりの点は入る前の点、終わりの点は抜けた後の点`() {
    val before = point(at(9))
    val after = point(at(11), northM = 3000.0)
    val gap = Gap(at(9), at(11), before, after)
    assertEquals(before, Timeline.firstPoint(gap))
    assertEquals(after, Timeline.lastPoint(gap))
    assertEquals(before, Timeline.firstPoint(Move(at(9), at(11), listOf(before, after))))
    assertEquals(after, Timeline.lastPoint(Stay(at(9), at(11), 0.0, 0.0, listOf(before, after))))
  }

  @Test
  fun `記録なしで切られた移動の区切りは、切られる前の移動全体で決めて切り取る`() {
    val railways =
      RailFixture()
        .apply {
          val line = line("見本線", straightLine(0.0 to 0.0, 5000.0 to 0.0))
          station("南", line, 0.0, 0.0)
          station("北", line, 5000.0, 0.0)
        }.build()
    // 南へ歩き始めて点が途切れ、2 時間ほど後に南の駅の手前に現れ、すぐ電車に乗った
    val points =
      still(at(6), at(7), northM = -3000.0) +
        walk(at(7), at(7, 10), -3000.0, -2600.0) +
        listOf(point(at(8, 58), northM = -60.0), point(at(8, 59), northM = 0.0), point(at(9), northM = 0.0)) +
        walk(at(9), at(9, 10), 0.0, 5000.0) +
        still(at(9, 10), at(10), northM = 5000.0)
    val activities =
      listOf(ActivityEvent(at(7), ActivityKind.WALKING), ActivityEvent(at(9), ActivityKind.IN_VEHICLE), ActivityEvent(at(9, 10), ActivityKind.STILL))
    val timeline = Timeline.build(DAY, TOKYO, input(points = points, activities = activities).copy(railways = railways))

    assertTrue(timeline.traces.any { it is DayGap })
    val ride = timeline.moves.last()
    // 切られた移動の頭の 2 分の歩きは、切られる前の長い徒歩の区切りの続きで、乗り物の区切りに吸い込まれない
    assertEquals(listOf(MoveMode.WALK, MoveMode.TRAIN), ride.legs.map { it.mode })
    assertEquals(at(8, 58), ride.legs[0].startMs)
    assertEquals(ride.startMs, ride.legs.first().startMs)
    assertEquals(ride.endMs, ride.legs.last().endMs)
    assertEquals(listOf("見本線"), ride.rail?.lines)
  }

  @Test
  fun `記録なしの両側で同じ手段に乗っても、それぞれの乗車に路線を付ける`() {
    val railways =
      RailFixture()
        .apply {
          val a = line("A線", straightLine(0.0 to 0.0, 4000.0 to 0.0))
          station("A1", a, 0.0, 0.0)
          station("A2", a, 4000.0, 0.0)
          val b = line("B線", straightLine(4000.0 to 3000.0, 8000.0 to 3000.0))
          station("B1", b, 4000.0, 3000.0)
          station("B2", b, 8000.0, 3000.0)
        }.build()
    // 7:00〜7:06 に A 線、8:30〜8:36 に B 線。間は点も動きの知らせもなく、記録なしになる
    val points =
      still(at(6), at(7)) +
        walk(at(7), at(7, 6), 0.0, 4000.0) +
        point(at(7, 6), northM = 4000.0) +
        (0..5).map { point(at(8, 30 + it), northM = 4000.0 + 800.0 * it, eastM = 3000.0) } +
        still(at(8, 36), at(9, 30), northM = 8000.0, eastM = 3000.0)
    val activities =
      listOf(
        ActivityEvent(at(7), ActivityKind.IN_TRAIN),
        ActivityEvent(at(7, 6), ActivityKind.STILL),
        ActivityEvent(at(8, 30), ActivityKind.IN_TRAIN),
        ActivityEvent(at(8, 36), ActivityKind.STILL),
      )
    val timeline = Timeline.build(DAY, TOKYO, input(points = points, activities = activities).copy(railways = railways))

    assertTrue(timeline.traces.any { it is DayGap })
    assertEquals(listOf(listOf("A線"), listOf("B線")), timeline.moves.map { it.rail?.lines })
  }

  /** 7:00〜7:30 に徒歩、記録なし（その間に歩数が多い）をはさんで 9:00〜9:10 に徒歩では速すぎる 1.5km、9:10〜9:20 に乗り物。 */
  private fun afterGapRide(): DayMove {
    val points =
      still(at(6), at(7)) +
        walk(at(7), at(7, 30), 0.0, 2000.0) +
        point(at(7, 30), northM = 2000.0) +
        point(at(9), northM = 2300.0) +
        walk(at(9), at(9, 10), 2300.0, 3800.0) +
        point(at(9, 10), northM = 3800.0) +
        walk(at(9, 10), at(9, 20), 3800.0, 11_800.0) +
        still(at(9, 20), at(10), northM = 11_800.0)
    val activities =
      listOf(ActivityEvent(at(7), ActivityKind.WALKING), ActivityEvent(at(9, 10), ActivityKind.IN_VEHICLE), ActivityEvent(at(9, 20), ActivityKind.STILL))
    // 記録なしの間（7:30〜9:00）に 4000 歩。記録なしの後の移動には入らない
    val steps = listOf(StepSample(at(7, 30), at(9), 4000))
    val timeline = Timeline.build(DAY, TOKYO, input(points = points, steps = steps, activities = activities))
    assertTrue(timeline.traces.any { it is DayGap })
    return timeline.moves.last()
  }

  @Test
  fun `記録なしの後の移動の手段は、その移動の範囲の歩数で決める`() {
    // 記録なしの間の歩数を数えると、1 分に 400 歩になって走りと取り違える
    val ride = afterGapRide()
    assertTrue(ride.legs.none { it.mode == MoveMode.RUN })
    assertEquals(0L, ride.legs.sumOf { it.steps })
  }

  @Test
  fun `記録なしの後の速すぎる徒歩は、隣の乗り物の区切りとまとめる`() {
    val ride = afterGapRide()
    assertEquals(listOf(MoveMode.VEHICLE), ride.legs.map { it.mode })
    assertEquals(ride.startMs, ride.legs.single().startMs)
  }

  @Test
  fun `前の日の窓にある記録なしに接する移動も、4 時で切った端では短い動きを吸い込む`() {
    val next = DAY.plusDays(1)
    // 23:00 から記録なし。翌 2:30 に 30km 先で点が戻り、4:01 まで電車、4:01〜4:20 に歩いた
    val points =
      still(at(22), at(23)) +
        (0..91).map { point(at(2, 30, next) + it * MINUTE, northM = 30_000.0 + 400.0 * it) } +
        (1..18).map { point(at(4, 1, next) + it * MINUTE, northM = 66_400.0 + 70.0 * it) } +
        still(at(4, 20, next), at(5, 0, next), northM = 66_400.0 + 70.0 * 19)
    val activities = listOf(ActivityEvent(at(2, 30, next), ActivityKind.IN_TRAIN), ActivityEvent(at(4, 1, next), ActivityKind.WALKING))
    val yesterday = Timeline.build(DAY, TOKYO, input(points = points, activities = activities))
    assertTrue(yesterday.traces.any { it is DayGap })
    val walk = Timeline.build(next, TOKYO, input(points = points, activities = activities)).moves.first()

    // 4:00〜4:01 の 1 分の電車は、4 時の端では記録なしに接していないので徒歩に吸い込む
    assertEquals(listOf(MoveMode.WALK), walk.legs.map { it.mode })
  }

  /** 前の日の [lastHour] 時に別の場所で最後の点があり、それから点がなく、8:58 に南の駅の手前に現れて 2 分歩き、9:00 から電車に乗った日。 */
  private fun rideAfterNight(lastHour: Int): DayMove {
    val railways =
      RailFixture()
        .apply {
          val line = line("見本線", straightLine(0.0 to 0.0, 5000.0 to 0.0))
          station("南", line, 0.0, 0.0)
          station("北", line, 5000.0, 0.0)
        }.build()
    val yesterday = DAY.minusDays(1)
    val points =
      still(at(lastHour - 1, 0, yesterday), at(lastHour, 0, yesterday), northM = -8000.0) +
        listOf(point(at(8, 58), northM = -60.0), point(at(8, 59), northM = 0.0), point(at(9), northM = 0.0)) +
        walk(at(9), at(9, 10), 0.0, 5000.0) +
        still(at(9, 10), at(10), northM = 5000.0)
    val activities =
      listOf(ActivityEvent(at(8, 58), ActivityKind.WALKING), ActivityEvent(at(9), ActivityKind.IN_VEHICLE), ActivityEvent(at(9, 10), ActivityKind.STILL))
    // アプリと同じく、その日の前後 12 時間の点を読む
    val from = DayClock.startOf(DAY, TOKYO) - 12 * 60 * MINUTE
    val inRange = points.filter { it.timeMs >= from }
    return Timeline.build(DAY, TOKYO, input(points = inRange, activities = activities).copy(railways = railways)).moves.single()
  }

  @Test
  fun `記録なしの前の最後の点が読む範囲の外にあっても、記録なしの直後の短い歩きを吸い込まない`() {
    // 前の日の 20:00 の点は読む範囲に入り、14:00 の点は入らない。どちらでも同じ区切りになる
    for (lastHour in listOf(20, 14)) {
      val ride = rideAfterNight(lastHour)
      assertEquals("最後の点 $lastHour 時", listOf(MoveMode.WALK, MoveMode.TRAIN), ride.legs.map { it.mode })
      assertEquals(listOf("見本線"), ride.rail?.lines)
    }
  }

  @Test
  fun `記録の終わりの後に点がなくても、記録なしの直前の短い動きを吸い込まない`() {
    // 9:00〜9:10 に乗り物、9:10〜9:12 に歩いて、そこで点が途切れた
    val points =
      still(at(8), at(9)) + walk(at(9), at(9, 10), 0.0, 5000.0) +
        listOf(point(at(9, 10), northM = 5000.0), point(at(9, 11), northM = 5060.0), point(at(9, 12), northM = 5120.0))
    val activities = listOf(ActivityEvent(at(9), ActivityKind.IN_VEHICLE), ActivityEvent(at(9, 10), ActivityKind.WALKING))
    val move = Timeline.build(DAY, TOKYO, input(points = points, activities = activities)).moves.single()
    assertEquals(listOf(MoveMode.VEHICLE, MoveMode.WALK), move.legs.map { it.mode })
  }

  /** 8:00〜9:00 に家にいて、9:00 から [kind] で北へ動き続け、9:18 から最後の 2 分だけ乗り物とぶれた知らせが入った。いまは 9:21。 */
  private fun ongoing(
    kind: ActivityKind,
    perMinuteM: Double,
  ): List<MoveMode> {
    val points = still(at(8), at(9)) + walk(at(9), at(9, 21), 0.0, perMinuteM * 21)
    val activities = listOf(ActivityEvent(at(9), kind), ActivityEvent(at(9, 18), ActivityKind.IN_VEHICLE))
    return Timeline
      .build(DAY, TOKYO, input(points = points, activities = activities), nowMs = at(9, 21))
      .moves
      .single()
      .legs
      .map { it.mode }
  }

  @Test
  fun `いま続いている移動の尻は記録なしに接していないので、最後の短いぶれを吸い込む`() {
    assertEquals(listOf(MoveMode.WALK), ongoing(ActivityKind.WALKING, 70.0))
    assertEquals(listOf(MoveMode.TRAIN), ongoing(ActivityKind.IN_TRAIN, 600.0))
  }

  @Test
  fun `最後の点からいままで記録なしとみなすほど空いていれば、移動の尻は記録なしに接している`() {
    val points = still(at(8), at(9)) + walk(at(9), at(9, 21), 0.0, 1470.0)
    val activities = listOf(ActivityEvent(at(9), ActivityKind.WALKING), ActivityEvent(at(9, 18), ActivityKind.IN_VEHICLE))
    val legs =
      Timeline
        .build(DAY, TOKYO, input(points = points, activities = activities), nowMs = at(11))
        .moves
        .single()
        .legs
    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE), legs.map { it.mode })
  }

  @Test
  fun `最後の点からいままでがちょうど 60 分なら続いているとみなし、それを超えたら記録なしに接しているとみなす`() {
    // 最後の点は 9:20。9:18 からの 2 分の乗り物のぶれは、記録なしに接していなければ徒歩に吸い込む
    val points = still(at(8), at(9)) + walk(at(9), at(9, 21), 0.0, 1470.0)
    val activities = listOf(ActivityEvent(at(9), ActivityKind.WALKING), ActivityEvent(at(9, 18), ActivityKind.IN_VEHICLE))

    fun legs(nowMs: Long) =
      Timeline
        .build(DAY, TOKYO, input(points = points, activities = activities), nowMs = nowMs)
        .moves
        .single()
        .legs
        .map { it.mode }

    assertEquals(listOf(MoveMode.WALK), legs(at(10, 20)))
    assertEquals(listOf(MoveMode.WALK, MoveMode.VEHICLE), legs(at(10, 20) + 1))
  }
}
