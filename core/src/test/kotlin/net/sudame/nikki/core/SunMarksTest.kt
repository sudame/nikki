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
  fun `位置の分からない日は何も出さない`() {
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(Gap(dayStart, dayEnd))))
  }
}
