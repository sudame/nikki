package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StayDetectorTest {
  @Test
  fun `点がなければ足どりもない`() {
    assertEquals(emptyList<Trace>(), StayDetector.traces(emptyList()))
  }

  @Test
  fun `同じ場所に 10 分以上いたら滞在になる`() {
    val traces = StayDetector.traces(still(at(9), at(9, 10)))
    val stay = traces.single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(9, 10), stay.endMs)
  }

  @Test
  fun `10 分に満たなければ滞在にならず移動になる`() {
    val traces = StayDetector.traces(still(at(9), at(9, 9)))
    assertTrue(traces.single() is Move)
  }

  @Test
  fun `滞在と滞在の間は移動になり、端がつながる`() {
    val points = still(at(8), at(9)) + walk(at(9), at(9, 20), 0.0, 3000.0) + still(at(9, 20), at(10), northM = 3000.0)
    val traces = StayDetector.traces(points)

    assertEquals(listOf(Stay::class, Move::class, Stay::class), traces.map { it::class })
    val (home, move, office) = traces
    assertEquals(at(9), home.endMs)
    assertEquals(at(9), move.startMs)
    assertEquals(at(9, 20), move.endMs)
    assertEquals(at(9, 20), office.startMs)
    // 経路は前後の滞在の端の点を含むので、道のりは 3000m ほどになる
    assertEquals(3000.0, (move as Move).distanceM, 5.0)
  }

  @Test
  fun `最初の滞在の前と最後の滞在の後の点は移動になる`() {
    val points = walk(at(7, 40), at(8), -3000.0, 0.0) + still(at(8), at(9)) + walk(at(9), at(9, 30), 0.0, 4500.0)
    val traces = StayDetector.traces(points)

    assertEquals(listOf(Move::class, Stay::class, Move::class), traces.map { it::class })
    assertEquals(at(7, 41), traces[0].startMs)
    assertEquals(at(8), traces[0].endMs)
    assertEquals(at(9), traces[2].startMs)
    assertEquals(at(9, 29), traces[2].endMs)
  }

  @Test
  fun `少しだけ外れた点があっても滞在は切れない`() {
    val points = still(at(9), at(9, 10)) + point(at(9, 11), northM = 400.0) + still(at(9, 12), at(9, 30))
    val stay = StayDetector.traces(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(9, 30), stay.endMs)
  }

  @Test
  fun `止まって 10 分おきになっても、1 点だけ外れたなら滞在は切れない`() {
    val points =
      still(at(9), at(9, 50), everyMs = 10 * MINUTE) +
        point(at(10), northM = 300.0, accuracyM = 150f) +
        still(at(10, 10), at(11), everyMs = 10 * MINUTE)
    val stay = StayDetector.traces(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(11), stay.endMs)
  }

  @Test
  fun `1 点だけ外れても、戻るまでが長すぎれば滞在は切れる`() {
    val points = still(at(9), at(9, 30)) + point(at(9, 40), northM = 300.0) + still(at(10, 20), at(10, 40))
    assertEquals(listOf(Stay::class, Move::class, Stay::class), StayDetector.traces(points).map { it::class })
  }

  @Test
  fun `外れたまま戻らなければ滞在は切れる`() {
    val points = still(at(9), at(9, 15)) + still(at(9, 16), at(9, 20), northM = 400.0)
    val traces = StayDetector.traces(points)
    assertEquals(at(9, 15), (traces.first() as Stay).endMs)
    assertTrue(traces.last() is Move)
  }

  @Test
  fun `精度の悪い点は使わない`() {
    val points = still(at(9), at(9, 20)) + point(at(9, 21), northM = 5000.0, accuracyM = 900f)
    val stay = StayDetector.traces(points).single() as Stay
    assertEquals(at(9, 20), stay.endMs)
  }

  @Test
  fun `止まって記録が粗くなっても、同じ場所なら滞在が続く`() {
    val points = still(at(9), at(9, 10)) + still(at(10), at(12), everyMs = 30 * MINUTE)
    val stay = StayDetector.traces(points).single() as Stay
    assertEquals(at(12), stay.endMs)
  }

  @Test
  fun `近くをうろうろしただけなら、同じ場所の滞在を 1 つにまとめる`() {
    // 半径の外へ 6 分出て戻ったので外れ値にはならないが、遠くへは行っていない
    val points = still(at(9), at(9, 20)) + still(at(9, 21), at(9, 26), northM = 150.0) + still(at(9, 27), at(9, 50))
    val stay = StayDetector.traces(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(9, 50), stay.endMs)
  }

  @Test
  fun `遠くへ出かけて同じ場所に戻ったら、滞在は 2 つに分かれる`() {
    val points =
      still(at(9), at(9, 20)) +
        walk(at(9, 20), at(9, 30), 0.0, 800.0) +
        walk(at(9, 29), at(9, 40), 800.0, 0.0) +
        still(at(9, 40), at(10))
    val traces = StayDetector.traces(points)
    assertEquals(listOf(Stay::class, Move::class, Stay::class), traces.map { it::class })
  }

  @Test
  fun `時刻順でなくても並べ直して判定する`() {
    val stay = StayDetector.traces(still(at(9), at(9, 20)).reversed()).single() as Stay
    assertEquals(at(9), stay.startMs)
  }

  @Test
  fun `何時間も点がなくても、前後が同じ場所なら滞在が続く`() {
    val points = still(at(9), at(10)) + still(at(15), at(16))
    val stay = StayDetector.traces(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(16), stay.endMs)
  }

  @Test
  fun `場所が変わる間に 1 時間を超えて点がなければ、その間は記録なしになる`() {
    val points = still(at(9), at(10)) + still(at(11, 1), at(12), northM = 3000.0)
    val traces = StayDetector.traces(points)

    assertEquals(listOf(Stay::class, Gap::class, Stay::class), traces.map { it::class })
    val gap = traces[1] as Gap
    assertEquals(at(10), gap.startMs)
    assertEquals(at(11, 1), gap.endMs)
    assertEquals(at(10), gap.before?.timeMs)
    assertEquals(at(11, 1), gap.after?.timeMs)
  }

  @Test
  fun `1 時間までの点の空きは、地下鉄に乗っていたときのように移動のままにする`() {
    val points = still(at(9), at(10)) + still(at(11), at(12), northM = 3000.0)
    assertEquals(listOf(Stay::class, Move::class, Stay::class), StayDetector.traces(points).map { it::class })
  }

  @Test
  fun `点の空きの間に時速 100km より速く離れていたら、記録なしにせず移動にする`() {
    // 3 時間で 1000km。飛行機に乗っていて点が取れなかった
    val flight = still(at(9), at(10)) + still(at(13), at(14), northM = 1_000_000.0)
    assertEquals(listOf(Stay::class, Move::class, Stay::class), StayDetector.traces(flight).map { it::class })

    // 3 時間で 250km（時速 83km）。乗り物だけでは説明できないので記録なしにする
    val slower = still(at(9), at(10)) + still(at(13), at(14), northM = 250_000.0)
    assertEquals(listOf(Stay::class, Gap::class, Stay::class), StayDetector.traces(slower).map { it::class })
  }

  @Test
  fun `移動の途中で点が抜けたら、移動を記録なしの前と後に分ける`() {
    val points =
      still(at(8), at(9)) +
        walk(at(9), at(9, 20), 0.0, 1500.0) +
        point(at(9, 20), northM = 1500.0) +
        walk(at(11), at(11, 20), 5000.0, 6500.0) +
        still(at(11, 20), at(12), northM = 6500.0)
    val traces = StayDetector.traces(points)

    assertEquals(listOf(Stay::class, Move::class, Gap::class, Move::class, Stay::class), traces.map { it::class })
    assertEquals(at(9, 20), traces[1].endMs)
    assertEquals(at(9, 20), traces[2].startMs)
    assertEquals(at(11, 1), traces[2].endMs)
    assertTrue(traces.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
  }

  @Test
  fun `最初と最後の点のそばで点が抜けても、長さのない移動は作らない`() {
    val points = listOf(point(at(8), northM = -3000.0)) + still(at(10), at(11)) + listOf(point(at(13), northM = 3000.0))
    val traces = StayDetector.traces(points)
    assertEquals(listOf(Gap::class, Stay::class, Gap::class), traces.map { it::class })
    assertEquals(at(8), traces.first().startMs)
    assertEquals(at(13), traces.last().endMs)
  }

  @Test
  fun `動いていたという知らせが空きを覆っていれば、長く空いても移動のままにする`() {
    val points = still(at(9), at(10)) + still(at(11, 30), at(12), northM = 30_000.0)
    val riding = listOf(ActivityEvent(at(10), ActivityKind.IN_VEHICLE), ActivityEvent(at(11, 30), ActivityKind.STILL))
    assertEquals(listOf(Stay::class, Move::class, Stay::class), StayDetector.traces(points, activities = riding).map { it::class })

    // 空きの途中で止まっていた知らせがあれば、どこかに寄っていたかもしれないので記録なし
    val stopped = riding + ActivityEvent(at(10, 40), ActivityKind.STILL)
    assertEquals(listOf(Stay::class, Gap::class, Stay::class), StayDetector.traces(points, activities = stopped).map { it::class })

    // 始まりに効いている知らせが止まっていたなら、証拠にならない
    val still = listOf(ActivityEvent(at(9), ActivityKind.STILL), ActivityEvent(at(11, 20), ActivityKind.WALKING))
    assertEquals(listOf(Stay::class, Gap::class, Stay::class), StayDetector.traces(points, activities = still).map { it::class })

    // 知らせがなければ、証拠にならない
    assertEquals(listOf(Stay::class, Gap::class, Stay::class), StayDetector.traces(points).map { it::class })
  }

  @Test
  fun `記録なしの間に 1 点だけ取れても、記録なしは 1 つにまとめる`() {
    val points = still(at(8), at(9)) + point(at(11), northM = 3000.0) + still(at(13), at(14), northM = 6000.0)
    val traces = StayDetector.traces(points)

    assertEquals(listOf(Stay::class, Gap::class, Stay::class), traces.map { it::class })
    val gap = traces[1] as Gap
    assertEquals(at(9), gap.startMs)
    assertEquals(at(13), gap.endMs)
    assertEquals(at(9), gap.before?.timeMs)
    assertEquals(at(13), gap.after?.timeMs)
  }

  /** 9:00〜10:00 にいて、2 時間点がなく、12:00 から北へ [northM] 離れた所にいた。空きの始まりから [kind] の知らせが効いている。 */
  private fun afterLongHole(
    northM: Double,
    kind: ActivityKind,
  ): List<kotlin.reflect.KClass<out Trace>> {
    val points = still(at(9), at(10)) + still(at(12), at(13), northM = northM)
    val events = listOf(ActivityEvent(at(9, 50), kind), ActivityEvent(at(12), ActivityKind.STILL))
    return StayDetector.traces(points, activities = events).map { it::class }
  }

  private val asMove = listOf(Stay::class, Move::class, Stay::class)
  private val asGap = listOf(Stay::class, Gap::class, Stay::class)

  @Test
  fun `何時間もかけて数百 m しか進んでいない徒歩は、歩き続けていたとは言えないので記録なし`() {
    assertEquals(asGap, afterLongHole(300.0, ActivityKind.WALKING))
    assertEquals(asGap, afterLongHole(300.0, ActivityKind.RUNNING))
  }

  @Test
  fun `動きの知らせは、その手段でもっともらしい速さで離れていたときだけ証拠にする`() {
    // 2 時間で、徒歩は時速 1.5km（3km）、自転車は時速 3km（6km）、乗り物は時速 5km（10km）が境目
    assertEquals(asMove, afterLongHole(3_100.0, ActivityKind.WALKING))
    assertEquals(asGap, afterLongHole(2_900.0, ActivityKind.WALKING))
    assertEquals(asMove, afterLongHole(6_100.0, ActivityKind.ON_BICYCLE))
    assertEquals(asGap, afterLongHole(5_900.0, ActivityKind.ON_BICYCLE))
    for (kind in listOf(ActivityKind.IN_VEHICLE, ActivityKind.IN_TRAIN, ActivityKind.IN_BUS, ActivityKind.IN_CAR)) {
      assertEquals(asMove, afterLongHole(10_100.0, kind))
      assertEquals(asGap, afterLongHole(9_900.0, kind))
    }
  }

  @Test
  fun `電池が切れて位置も知らせも止まったら、最後の乗り物の知らせが夜通し効いても記録なしにする`() {
    // 17:30 に電車に乗り、18:00 に電池が切れた。翌朝 8:00 に 90km 北で点が戻った（14 時間で 80km、時速 5.7km）
    val next = DAY.plusDays(1)
    val points =
      still(at(8), at(17, 30)) +
        walk(at(17, 30), at(18), 0.0, 10_000.0) +
        point(at(18), northM = 10_000.0) +
        still(at(8, 0, next), at(9, 0, next), northM = 90_000.0)
    val events = listOf(ActivityEvent(at(17, 30), ActivityKind.IN_VEHICLE))
    val traces = StayDetector.traces(points, activities = events)

    assertEquals(listOf(Stay::class, Move::class, Gap::class, Stay::class), traces.map { it::class })
    assertEquals(at(18), traces[2].startMs)
  }

  @Test
  fun `自分で記録した動きの知らせは、3 時間までの空きだけの証拠にする`() {
    // 30km 離れた。2:59 なら時速 10km、3:01 でもほぼ同じ速さだが、知らせが古すぎる
    fun traces(hole: Long): List<kotlin.reflect.KClass<out Trace>> {
      val points = still(at(9), at(10)) + still(at(10) + hole, at(10) + hole + 60 * MINUTE, northM = 30_000.0)
      return StayDetector.traces(points, activities = listOf(ActivityEvent(at(9, 50), ActivityKind.IN_VEHICLE))).map { it::class }
    }
    assertEquals(asMove, traces(179 * MINUTE))
    assertEquals(asGap, traces(181 * MINUTE))
  }

  @Test
  fun `取り込んだ移動の区間が空きを覆っていれば、3 時間を超えても証拠にする`() {
    // 4 時間で 60km の取り込んだ乗り物の区間。区間の終わりには、手段の分からない終わりの知らせが入る
    val points = still(at(9), at(10)) + still(at(14), at(15), northM = 60_000.0)
    val covered = listOf(ActivityEvent(at(10), ActivityKind.IN_VEHICLE, imported = true), ActivityEvent(at(14), ActivityKind.STILL, imported = true))
    assertEquals(asMove, StayDetector.traces(points, activities = covered).map { it::class })

    // 区間が 12:00 で終わっていれば、その先は覆っていない
    val ended = listOf(ActivityEvent(at(10), ActivityKind.IN_VEHICLE, imported = true), ActivityEvent(at(12), ActivityKind.STILL, imported = true))
    assertEquals(asGap, StayDetector.traces(points, activities = ended).map { it::class })
  }

  @Test
  fun `記録なしに接する移動では、同じ時刻に並んだ点を前後に近い 1 つにする`() {
    // 記録なしの後、9:32 に 2km ずれた点が同じ時刻にもう 1 つ入っている
    val points =
      still(at(7), at(8)) +
        listOf(
          point(at(9, 30), northM = 5000.0),
          point(at(9, 31), northM = 5150.0),
          point(at(9, 32), northM = 7300.0),
          point(at(9, 32), northM = 5300.0),
          point(at(9, 33), northM = 5450.0),
        ) +
        still(at(9, 40), at(10), northM = 5600.0)
    val traces = StayDetector.traces(points)
    assertEquals(listOf(Stay::class, Gap::class, Move::class, Stay::class), traces.map { it::class })
    val move = traces[2] as Move
    assertTrue(move.afterGap)
    assertEquals(listOf(at(9, 30), at(9, 31), at(9, 32), at(9, 33), at(9, 40)), move.path.map { it.timeMs })
    assertEquals(600.0, move.distanceM, 5.0)
  }

  @Test
  fun `記録なしに接しない移動でも、同じ時刻に並んだ点を前後に近い 1 つにする`() {
    // 8:02 に 2km ずれた点が同じ時刻にもう 1 つ入っている。残すと 4km の回り道になり、徒歩が時速 8km を超える
    val plain =
      still(at(7), at(8)) +
        listOf(point(at(8, 2), northM = 300.0), point(at(8, 2), northM = 2300.0), point(at(8, 4), northM = 600.0)) +
        still(at(8, 6), at(9), northM = 900.0)
    val move = StayDetector.traces(plain).filterIsInstance<Move>().single()
    assertEquals(listOf(at(8), at(8, 2), at(8, 4), at(8, 6)), move.path.map { it.timeMs })
    assertEquals(900.0, move.distanceM, 5.0)
  }

  @Test
  fun `同じ時刻に並んだ点の並び順によらず、同じ点を残す`() {
    // 8:01 と 8:02 に、北へ進む点と、2km 東にずれた点が同じ時刻で入っている。ずれた点どうしは近い
    val a = point(at(8, 1), northM = 300.0)
    val aOff = point(at(8, 1), northM = 300.0, eastM = 2000.0)
    val b = point(at(8, 2), northM = 600.0)
    val bOff = point(at(8, 2), northM = 600.0, eastM = 1800.0)
    val end = point(at(8, 3), northM = 900.0)
    val kept =
      listOf(listOf(a, aOff), listOf(aOff, a)).flatMap { first ->
        listOf(listOf(b, bOff), listOf(bOff, b)).map { second -> StayDetector.oneAtATime(first + second + end) }
      }
    assertEquals(listOf(a, b, end), kept.distinct().single())
  }

  @Test
  fun `同じ時刻に近くに並んだ点は、1 つにせずすべて残す`() {
    // 8:02 に、駅で待った滞在の点と、200m 離れた移動の端の点が並んでいる。前後の点には移動の端の点の方が近い
    val stay = point(at(8, 2), northM = 300.0)
    val edge = point(at(8, 2), northM = 300.0, eastM = 200.0)
    val path = listOf(point(at(8, 1), eastM = 200.0), stay, edge, point(at(8, 3), northM = 800.0, eastM = 200.0))
    assertEquals(path, StayDetector.oneAtATime(path))
  }

  @Test
  fun `残した組の並び順によらず、次の組で同じ点を選ぶ`() {
    // 8:01 の 2 点は 280m しか離れていないので両方残る。8:02 は 560m 離れていて、1 つを選ぶ
    val a = point(at(8, 1), northM = 300.0)
    val a2 = point(at(8, 1), northM = 300.0, eastM = 280.0)
    val b = point(at(8, 2), northM = 600.0)
    val c = point(at(8, 2), northM = 600.0, eastM = 560.0)
    val end = point(at(8, 3), northM = 900.0, eastM = 400.0)
    val chosen =
      listOf(listOf(a, a2), listOf(a2, a)).map { first ->
        StayDetector.oneAtATime(first + listOf(b, c) + end).filter { it.timeMs == at(8, 2) }
      }
    assertEquals(listOf(c), chosen.distinct().single())
  }

  @Test
  fun `滞在の端と同じ時刻に別の位置の点があれば、滞在の点を残す`() {
    // 取り込んだ日は、滞在の終わりの点と移動の始まりの点が同じ時刻に入る。移動の始まりの点が 1km 南にずれている
    val points =
      still(at(8), at(9)) +
        listOf(point(at(9), northM = -1000.0), point(at(9, 5), northM = 400.0)) +
        still(at(9, 10), at(10), northM = 800.0)
    val traces = StayDetector.traces(points)
    assertEquals(listOf(Stay::class, Move::class, Stay::class), traces.map { it::class })
    assertEquals(800.0, (traces[1] as Move).distanceM, 5.0)
  }

  @Test
  fun `隣り合う滞在の境目で同じ時刻に別の位置の点が並んでも、間に移動を作らない`() {
    // 取り込んだ日は、前の滞在の終わりと次の滞在の始まりが同じ時刻になる。間の移動の区間が書き出しにないこともある
    val points = still(at(8), at(9)) + still(at(9), at(10), northM = 50_000.0)
    val traces = StayDetector.traces(points)
    assertEquals(listOf(Stay::class, Stay::class), traces.map { it::class })
    assertEquals(at(9), traces[0].endMs)
    assertEquals(at(9), traces[1].startMs)
  }
}
