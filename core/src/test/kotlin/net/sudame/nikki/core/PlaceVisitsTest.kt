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
  fun `同じ日の 2 つの滞在は長さを足して 1 日と数え、最初に着いた時刻と最後に出た時刻を出す`() {
    val result = visits(stay(at(9), at(9, 20)), stay(at(17), at(17, 20)))

    assertEquals(listOf(PlaceVisit(DAY, at(9), at(17, 20), 40 * MINUTE)), result)
  }

  @Test
  fun `4 時を少し過ぎただけの滞在は、次の日に数えない`() {
    val result = visits(stay(at(20), at(4, 20, DAY.plusDays(1))))

    assertEquals(listOf(DAY), result.map { it.date })
    // 出た時刻は窓の終わりで切る。開いた日のタイムラインの終わりと合う
    assertEquals(DayClock.endOf(DAY, TOKYO), result.single().leaveMs)
  }

  @Test
  fun `夜を越して次の日も 30 分以上いたら、両方の日に 1 回ずつ数える`() {
    val next = DAY.plusDays(1)
    val result = visits(stay(at(20), at(9, 0, next)))

    assertEquals(listOf(DAY, next), result.map { it.date })
    assertEquals(PlaceVisit(next, DayClock.startOf(next, TOKYO), at(9, 0, next), 5 * 60 * MINUTE), result[1])
  }

  @Test
  fun `点が 12 時間より空いたところは、いた長さに数えない`() {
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
  fun `12 時間までの点の空きは、いた長さに数える`() {
    // 夜の 10 時間の空きは、タイムラインでも滞在のまま
    val next = DAY.plusDays(1)
    val points = still(at(18), at(22)) + still(at(8, 0, next), at(9, 0, next))
    val stay = Stay(points.first().timeMs, points.last().timeMs, points.first().latitude, points.first().longitude, points)

    assertEquals(PlaceVisit(DAY, at(18), DayClock.endOf(DAY, TOKYO), 10 * 60 * MINUTE), visits(stay).first())
    assertEquals(listOf(DAY, next), visits(stay).map { it.date })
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
