package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class PlaceVisitsTest {
  private val month = YearMonth.of(2026, 12)

  /** 基準の地点にある場所と、北へ 40m の隣の場所。 */
  private val office = KnownPlace(1, "職場", point(0).latitude, point(0).longitude)
  private val shop = KnownPlace(2, "店", point(0, northM = 40.0).latitude, point(0, northM = 40.0).longitude)
  private val places = listOf(office, shop)

  /** [fromMs] から [toMs] まで、北へ [northM] の地点に 10 分おきの点がある滞在。 */
  private fun stay(
    fromMs: Long,
    toMs: Long,
    northM: Double = 0.0,
  ): Stay {
    val points = still(fromMs, toMs, northM = northM, everyMs = 10 * MINUTE) + point(toMs, northM)
    return Stay(fromMs, toMs, points.first().latitude, points.first().longitude, points.distinctBy { it.timeMs })
  }

  private fun visits(
    vararg stays: Stay,
    of: YearMonth = month,
  ) = PlaceVisits.of(of, TOKYO, office, places, stays.toList())

  @Test
  fun `30 分いた日は数え、29 分の日は数えない`() {
    val result = visits(stay(at(9), at(9, 30)), stay(at(9, 0, DAY.plusDays(1)), at(9, 29, DAY.plusDays(1))))

    assertEquals(listOf(PlaceVisit(DAY, at(9), at(9, 30), 30 * MINUTE)), result)
  }

  @Test
  fun `1 時間に満たない外出をはさむ滞在は、つないで 1 つの訪れにする`() {
    val result = visits(stay(at(9), at(9, 20)), stay(at(10), at(10, 20)))

    assertEquals(listOf(PlaceVisit(DAY, at(9), at(10, 20), 80 * MINUTE)), result)
  }

  @Test
  fun `1 時間以上離れた短い滞在は、足しても訪れた日にしない`() {
    // 30 分に満たない立ち寄りが 1 日に 2 回あっても、行った日とは言えない
    assertEquals(emptyList<PlaceVisit>(), visits(stay(at(9), at(9, 20)), stay(at(17), at(17, 20))))
  }

  @Test
  fun `同じ日の 2 つの訪れは 1 日と数え、最初に着いた時刻と最後に出た時刻を出す`() {
    val result = visits(stay(at(9), at(12)), stay(at(17), at(18)))

    assertEquals(listOf(PlaceVisit(DAY, at(9), at(18), 4 * 60 * MINUTE)), result)
  }

  @Test
  fun `深夜に 4 時をはさんで外へ出て戻った残業も、次の日に数えない`() {
    val next = DAY.plusDays(1)
    // 9:00 から 27:45 まで職場、28:05 までコンビニ、28:10 から 29:30 まで職場
    val result = visits(stay(at(9), at(3, 45, next)), stay(at(4, 10, next), at(5, 30, next)))

    assertEquals(listOf(DAY), result.map { it.date })
    assertEquals(at(5, 30, next), result.single().leaveMs)
  }

  @Test
  fun `深夜まで残って 4 時を過ぎた滞在は、始まった日にだけ数える`() {
    val next = DAY.plusDays(1)
    val result = visits(stay(at(9), at(7, 30, next)))

    // 4 時から 3 時間半いても、次の日に出社したことにはしない。出た時刻は実際の 7:30（31:30）
    assertEquals(listOf(PlaceVisit(DAY, at(9), at(7, 30, next), (22 * 60 + 30) * MINUTE)), result)
  }

  @Test
  fun `4 時を過ぎて始まった日の分が短くても、始まった日に数える`() {
    val next = DAY.plusDays(1)
    val result = visits(stay(at(3, 20, next), at(6, 0, next)))

    // 3:20 に着いた滞在は前の日（27:20）に始まったので、前の日に数える
    assertEquals(listOf(DAY), result.map { it.date })
  }

  @Test
  fun `夜を越して 4 時から 4 時間以上いたら、次の日にも 1 回ずつ数える`() {
    val next = DAY.plusDays(1)
    val result = visits(stay(at(20), at(8, 0, next)))

    assertEquals(listOf(DAY, next), result.map { it.date })
    assertEquals(PlaceVisit(next, DayClock.startOf(next, TOKYO), at(8, 0, next), 4 * 60 * MINUTE), result[1])
  }

  @Test
  fun `何日も続けていた滞在は、間の日にも数える`() {
    val friday = LocalDate.of(2026, 12, 4)
    val monday = LocalDate.of(2026, 12, 7)
    val result = visits(stay(at(19, 0, friday), at(6, 0, monday)))

    // 月曜は 4 時から 2 時間で出たので、日曜の続きにする
    assertEquals(listOf(friday, friday.plusDays(1), friday.plusDays(2)), result.map { it.date })
    assertEquals(at(6, 0, monday), result.last().leaveMs)
  }

  @Test
  fun `点が長く空いたところは、いた長さに数えない`() {
    // 金曜の夕方で記録が止まり、月曜の朝に同じ場所で戻ると、1 つの滞在になる
    val friday = LocalDate.of(2026, 12, 4)
    val monday = LocalDate.of(2026, 12, 7)
    val points = still(at(9, 0, friday), at(18, 0, friday), everyMs = 10 * MINUTE) + still(at(9, 0, monday), at(18, 0, monday), everyMs = 10 * MINUTE)
    val gapped = Stay(points.first().timeMs, points.last().timeMs, points.first().latitude, points.first().longitude, points)

    val result = visits(gapped)

    assertEquals(
      listOf(
        PlaceVisit(friday, at(9, 0, friday), at(18, 0, friday), 9 * 60 * MINUTE),
        PlaceVisit(monday, at(9, 0, monday), at(18, 0, monday), 9 * 60 * MINUTE),
      ),
      result,
    )
  }

  @Test
  fun `記録が止まる前の 1 点だけの夜は数えない`() {
    val friday = LocalDate.of(2026, 12, 4)
    val monday = LocalDate.of(2026, 12, 7)
    val points = listOf(point(at(23, 50, friday))) + still(at(9, 0, monday), at(18, 0, monday), everyMs = 10 * MINUTE)
    val gapped = Stay(points.first().timeMs, points.last().timeMs, points.first().latitude, points.first().longitude, points)

    assertEquals(listOf(monday), visits(gapped).map { it.date })
  }

  @Test
  fun `夕方に記録が止まり翌朝同じ場所で戻っても、夜通しいたことにしない`() {
    val next = DAY.plusDays(1)
    val points = still(at(9), at(18)) + still(at(8, 30, next), at(18, 0, next))
    val stay = Stay(points.first().timeMs, points.last().timeMs, points.first().latitude, points.first().longitude, points)

    assertEquals(
      listOf(
        PlaceVisit(DAY, at(9), at(18), 9 * 60 * MINUTE),
        PlaceVisit(next, at(8, 30, next), at(18, 0, next), (9 * 60 + 30) * MINUTE),
      ),
      visits(stay),
    )
  }

  @Test
  fun `6 時間までの点の空きは、いた長さに数える`() {
    val points = still(at(9), at(10)) + still(at(16), at(17))
    val stay = Stay(points.first().timeMs, points.last().timeMs, points.first().latitude, points.first().longitude, points)

    assertEquals(listOf(PlaceVisit(DAY, at(9), at(17), 8 * 60 * MINUTE)), visits(stay))
  }

  @Test
  fun `机に置いた端末で 2 時間ずつ点が空いても、出社した日を落とさない`() {
    val times = listOf(at(9), at(9, 10), at(11, 20), at(13, 30), at(15, 40), at(17, 50), at(18))
    val points = times.map { point(it) }
    val stay = Stay(times.first(), times.last(), points.first().latitude, points.first().longitude, points)

    assertEquals(listOf(PlaceVisit(DAY, at(9), at(18), 9 * 60 * MINUTE)), visits(stay))
  }

  @Test
  fun `隣の場所の方が近い滞在と、場所の範囲の外の滞在は数えない`() {
    val result =
      visits(
        stay(at(9), at(12), northM = 25.0),
        stay(at(9, 0, DAY.plusDays(1)), at(12, 0, DAY.plusDays(1)), northM = -35.0),
      )

    assertEquals(emptyList<PlaceVisit>(), result)
    assertEquals(listOf(DAY), PlaceVisits.of(month, TOKYO, shop, places, listOf(stay(at(9), at(12), northM = 25.0))).map { it.date })
  }

  @Test
  fun `月をまたぐ滞在は、それぞれの月にその月の日だけを出す`() {
    val last = LocalDate.of(2026, 11, 30)
    val first = LocalDate.of(2026, 12, 1)
    val stays = arrayOf(stay(at(20, 0, last), at(10, 0, first)))

    assertEquals(listOf(last), visits(*stays, of = YearMonth.of(2026, 11)).map { it.date })
    assertEquals(listOf(first), visits(*stays, of = month).map { it.date })
  }

  @Test
  fun `点から判定した滞在で数える`() {
    val next = DAY.plusDays(1)
    val points =
      still(at(8), at(8, 50), northM = 2_000.0) + walk(at(8, 50), at(9), 2_000.0, 0.0) + still(at(9), at(18)) +
        walk(at(18), at(18, 10), 0.0, 2_000.0) + still(at(18, 10), at(23), northM = 2_000.0) +
        still(at(9, 0, next), at(9, 20, next))
    val stays = StayDetector.traces(points).filterIsInstance<Stay>()

    val result = visits(*stays.toTypedArray())

    assertEquals(listOf(DAY), result.map { it.date })
    assertEquals(at(9), result.single().arriveMs)
    assertEquals(at(18), result.single().leaveMs)
  }

  @Test
  fun `月の前後 1 日分の点を読む`() {
    val (from, to) = PlaceVisits.pointRange(month, TOKYO)

    assertEquals(at(4, 0, LocalDate.of(2026, 11, 30)), from)
    assertEquals(at(4, 0, LocalDate.of(2027, 1, 2)), to)
  }

  @Test
  fun `貼り付ける文字は、月と名前と日数の下に日を並べる`() {
    val days =
      listOf(
        PlaceVisit(DAY, at(9), at(18), 9 * 60 * MINUTE),
        PlaceVisit(
          DAY.plusDays(1),
          at(9, 0, DAY.plusDays(1)),
          at(18, 0, DAY.plusDays(1)),
          9 * 60 * MINUTE,
        ),
      )

    assertEquals("2026年12月 職場 2日\n6日（日）、7日（月）", PlaceVisits.text(month, "職場", days))
    assertEquals("2026年12月 2日\n6日（日）、7日（月）", PlaceVisits.text(month, null, days))
    assertEquals("2026年12月 職場 0日", PlaceVisits.text(month, "職場", emptyList()))
  }
}
