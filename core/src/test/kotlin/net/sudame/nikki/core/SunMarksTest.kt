package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

class SunMarksTest {
  private val dayStart = DayClock.startOf(DAY, TOKYO)
  private val dayEnd = DayClock.endOf(DAY, TOKYO)

  private fun stay(
    from: Long,
    to: Long,
    latitude: Double,
    longitude: Double,
  ) = Stay(from, to, latitude, longitude, listOf(LocationPoint(from, latitude, longitude, 10f), LocationPoint(to, latitude, longitude, 10f)))

  private fun kinds(marks: List<SunMark>) = marks.map { it.kind }

  /** 2 つの時刻の差が 1 分以内か。 */
  private fun assertNear(
    expected: Long,
    actual: Long,
  ) = assertTrue("${Instant.ofEpochMilli(expected)} のはずが ${Instant.ofEpochMilli(actual)}", abs(expected - actual) <= MINUTE)

  @Test
  fun `1 日同じ場所にいたら、その場所の日の出と日の入りを 1 つずつ出す`() {
    val traces = listOf(stay(dayStart, dayEnd, 35.0, 139.0))
    val marks = SunMarks.of(DAY, TOKYO, traces)
    val sun = SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(sun.sunriseMs, marks[0].timeMs)
    assertNear(sun.sunsetMs, marks[1].timeMs)
  }

  @Test
  fun `昼に遠くへ移ったら、日の出は朝の場所、日の入りは夕方の場所で求める`() {
    // 東経 139 度から 131 度へ。西にいるほど日の入りは遅い
    val east = stay(dayStart, at(10), 35.0, 139.0)
    val trip = Move(at(10), at(12), listOf(LocationPoint(at(10), 35.0, 139.0, 10f), LocationPoint(at(12), 35.0, 131.0, 10f)))
    val west = stay(at(12), dayEnd, 35.0, 131.0)
    val marks = SunMarks.of(DAY, TOKYO, listOf(east, trip, west))
    assertNear(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
    assertNear(SunTimes.of(DAY, 35.0, 131.0, TOKYO)!!.sunsetMs, marks[1].timeMs)
  }

  @Test
  fun `記録なしの間の日の出は、前後の足どりのうち時刻の近い方の場所で求める`() {
    // 5 時から 12 時まで記録なし。日の出（6 時半ごろ）は 5 時の方が近いので、前の滞在の場所を使う
    val night = stay(dayStart, at(5), 35.0, 139.0)
    val lost = Gap(at(5), at(12), night.points.last(), LocationPoint(at(12), 35.0, 131.0, 10f))
    val noon = stay(at(12), dayEnd, 35.0, 131.0)
    val marks = SunMarks.of(DAY, TOKYO, listOf(night, lost, noon))
    assertNear(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
  }

  @Test
  fun `白夜や極夜で日の出も日の入りもない日は何も出さない`() {
    val oslo = ZoneId.of("Europe/Oslo")
    for (date in listOf(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 6, 21))) {
      val traces = listOf(stay(DayClock.startOf(date, oslo), DayClock.endOf(date, oslo), 80.0, 15.0))
      assertEquals(emptyList<SunMark>(), SunMarks.of(date, oslo, traces))
    }
  }

  @Test
  fun `4 時より前の日の出は前の日の窓に入り、窓の外の時刻は出さない`() {
    // 北緯 60 度の夏至のころは、日の出が 4 時より前になる
    val zone = ZoneId.of("Europe/Helsinki")
    val date = LocalDate.of(2026, 6, 21)
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    val traces = listOf(stay(start - 12 * 60 * MINUTE, end + 12 * 60 * MINUTE, 60.0, 25.0))
    val marks = SunMarks.of(date, zone, traces)
    // その日の日の出は 4 時より前なので前の日に入る。窓にあるのは、その日の日の入りと、翌日の夜中（27 時台）の日の出
    assertEquals(listOf(SunMarkKind.SUNSET, SunMarkKind.SUNRISE), kinds(marks))
    assertTrue(marks.all { it.timeMs in start until end })
    assertNear(SunTimes.of(date, 60.0, 25.0, zone)!!.sunsetMs, marks[0].timeMs)
    assertNear(SunTimes.of(date.plusDays(1), 60.0, 25.0, zone)!!.sunriseMs, marks[1].timeMs)
  }

  @Test
  fun `まだ来ていない時刻の点は出さない`() {
    val traces = listOf(stay(dayStart, at(12), 35.0, 139.0))
    val marks = SunMarks.of(DAY, TOKYO, traces, nowMs = at(12))
    assertEquals(listOf(SunMarkKind.SUNRISE), kinds(marks))
  }

  @Test
  fun `いまちょうどの点は出す`() {
    val traces = listOf(stay(dayStart, at(12), 35.0, 139.0))
    val sunrise = SunMarks.of(DAY, TOKYO, traces).first()
    assertEquals(listOf(sunrise), SunMarks.of(DAY, TOKYO, traces, nowMs = sunrise.timeMs))
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, traces, nowMs = sunrise.timeMs - 1))
  }

  @Test
  fun `同じ日の出を 2 回求めたら 1 つにし、別の日の日の出や別の種類は残す`() {
    val sunrise = SunMark(at(6), SunMarkKind.SUNRISE)
    val again = SunMark(at(6, 1), SunMarkKind.SUNRISE)
    val sunset = SunMark(at(16), SunMarkKind.SUNSET)
    val nextSunrise = SunMark(at(6) + 24 * 60 * MINUTE, SunMarkKind.SUNRISE)
    assertEquals(listOf(sunrise, sunset, nextSunrise), SunMarks.distinct(listOf(sunset, again, nextSunrise, sunrise)))
  }

  @Test
  fun `記録のない日は、前後の日の点から地点が分かっても何も出さない`() {
    // 窓をまるごと覆う記録なし。前の日と次の日の点は残っている
    val before = LocationPoint(dayStart - 60 * MINUTE, 35.0, 139.0, 10f)
    val after = LocationPoint(dayEnd + 60 * MINUTE, 35.0, 139.0, 10f)
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(Gap(dayStart, dayEnd, before, after))))
  }

  @Test
  fun `日の出の時刻にいた地点で 1 回だけ求め直す。その地点にいる間に日が出なくても、ずれを受け入れて出す`() {
    // 西（東経 131 度）の日の出は 7 時台、東（東経 139.76 度）は 6 時台半ば。6:50〜6:55 の記録なしの間に東へ移った
    // いちばん長くいた東で求めた 6 時台半ばには西にいたので、西で求め直した 7 時台を出す。実際には西にいる間に日は出ていないが、このずれは受け入れる
    val west = stay(dayStart, at(6, 50), 35.0, 131.0)
    val lost = Gap(at(6, 50), at(6, 55), west.points.last(), LocationPoint(at(6, 55), 35.0, 139.76, 10f))
    val east = stay(at(6, 55), dayEnd, 35.0, 139.76)
    val marks = SunMarks.of(DAY, TOKYO, listOf(west, lost, east))
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 35.0, 131.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
    assertNear(SunTimes.of(DAY, 35.0, 139.76, TOKYO)!!.sunsetMs, marks[1].timeMs)
  }

  @Test
  fun `滞在のない日は、昼にいた地点で求める`() {
    val path = (0..24).map { LocationPoint(dayStart + it * 60 * MINUTE, 35.0, 139.0, 10f) }
    val marks = SunMarks.of(DAY, TOKYO, listOf(Move(dayStart, dayEnd, path)))
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
    // 昼の地点も分からなければ出さない
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(Move(dayStart, dayEnd, emptyList()))))
  }

  @Test
  fun `求めた時刻にいた地点が分からなければ、いちばん長くいた滞在の地点の時刻を出す`() {
    // 5 時から 9 時まで、出発と到着の 2 点しかない移動。日の出はその途中にある
    val east = stay(dayStart, at(5), 35.0, 139.0)
    val trip = Move(at(5), at(9), listOf(LocationPoint(at(5), 35.0, 139.0, 10f), LocationPoint(at(9), 35.0, 131.0, 10f)))
    val west = stay(at(9), dayEnd, 35.0, 131.0)
    val marks = SunMarks.of(DAY, TOKYO, listOf(east, trip, west))
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 35.0, 131.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
  }

  @Test
  fun `移動中の日の出も、その時刻にいた点で落ち着いて求まる`() {
    // 日の出のころに 1 分おきの点で東へ進む移動
    val start = at(6)
    val path = (0..60).map { LocationPoint(start + it * MINUTE, 35.0, 138.5 + it * 0.01, 10f) }
    val traces = listOf(stay(dayStart, start, 35.0, 138.5), Move(start, start + 60 * MINUTE, path), stay(start + 60 * MINUTE, dayEnd, 35.0, 139.1))
    val sunrise = SunMarks.of(DAY, TOKYO, traces).first { it.kind == SunMarkKind.SUNRISE }
    val spot = Traces.spotAt(traces, sunrise.timeMs)!!
    assertNear(SunTimes.of(DAY, spot.latitude, spot.longitude, TOKYO)!!.sunriseMs, sunrise.timeMs)
  }

  @Test
  fun `位置の分からない日は何も出さない`() {
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(Gap(dayStart, dayEnd))))
  }
}
