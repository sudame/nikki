package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.cos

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
  fun `記録のない日は、前後の日の点から地点が分かっても何も出さない`() {
    // 窓をまるごと覆う記録なし。前の日と次の日の点は残っている
    val before = LocationPoint(dayStart - 60 * MINUTE, 35.0, 139.0, 10f)
    val after = LocationPoint(dayEnd + 60 * MINUTE, 35.0, 139.0, 10f)
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(Gap(dayStart, dayEnd, before, after))))
  }

  @Test
  fun `夜明けに記録なしの間に東へ移り、どちらの地点でもそこにいる間に日が出ないなら、日の出を出さない`() {
    // 西（東経 131 度）の日の出は 7 時台、東（東経 139.76 度）は 6 時台半ば。6:50〜6:55 の記録なしの間に東へ移った
    val west = stay(dayStart, at(6, 50), 35.0, 131.0)
    val lost = Gap(at(6, 50), at(6, 55), west.points.last(), LocationPoint(at(6, 55), 35.0, 139.76, 10f))
    val east = stay(at(6, 55), dayEnd, 35.0, 139.76)
    val marks = SunMarks.of(DAY, TOKYO, listOf(west, lost, east))
    assertEquals(listOf(SunMarkKind.SUNSET), kinds(marks))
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

  /** [from] から [to] まで、出発と到着の 2 点しかない移動。 */
  private fun flight(
    from: Long,
    to: Long,
    fromLat: Double,
    fromLon: Double,
    toLat: Double,
    toLon: Double,
  ) = Move(from, to, listOf(LocationPoint(from, fromLat, fromLon, 10f), LocationPoint(to, toLat, toLon, 10f)))

  @Test
  fun `西へ長く移動した日は、出発前の日の出と着いた後の日の入りを出し、移動の途中のものは出さない`() {
    // 東経 139 度から東経 120 度へ、10:30 から 17:30 まで。東経 139 度の日の入り（16 時台）は移動の途中
    val east = stay(dayStart, at(10, 30), 35.0, 139.0)
    val west = stay(at(17, 30), dayEnd, 25.0, 120.0)
    val marks = SunMarks.of(DAY, TOKYO, listOf(east, flight(at(10, 30), at(17, 30), 35.0, 139.0, 25.0, 120.0), west))
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
    assertNear(SunTimes.of(DAY, 25.0, 120.0, TOKYO)!!.sunsetMs, marks[1].timeMs)
    assertTrue(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunsetMs in at(10, 30)..at(17, 30))
  }

  @Test
  fun `東へ長く移動した日は、出発前の日の出と着いた後の日の入りを出す`() {
    // 東経 120 度から東経 139 度へ、8 時から 15 時まで。東経 139 度の日の入りは着いた後
    val west = stay(dayStart, at(8), 25.0, 120.0)
    val east = stay(at(15), dayEnd, 35.0, 139.0)
    val marks = SunMarks.of(DAY, TOKYO, listOf(west, flight(at(8), at(15), 25.0, 120.0, 35.0, 139.0), east))
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 25.0, 120.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
    assertNear(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunsetMs, marks[1].timeMs)
  }

  @Test
  fun `経路の点から遠い移動の途中の日の出は出さず、移動の外の日の入りは出す`() {
    // 5 時から 9 時まで、出発と到着の 2 点しかない移動。日の出はその途中にある
    val east = stay(dayStart, at(5), 35.0, 139.0)
    val west = stay(at(9), dayEnd, 35.0, 131.0)
    val marks = SunMarks.of(DAY, TOKYO, listOf(east, flight(at(5), at(9), 35.0, 139.0, 35.0, 131.0), west))
    assertEquals(listOf(SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 35.0, 131.0, TOKYO)!!.sunsetMs, marks[0].timeMs)
  }

  @Test
  fun `昼が経路の点から遠い移動の途中でも、移動の外の日の出と日の入りは出す`() {
    // 東経 139 度に 11 時まで、11 時と 13 時の 2 点だけで東経 135.5 度へ移り、13 時から先はそこにいる
    val east = stay(dayStart, at(11), 35.0, 139.0)
    val west = stay(at(13), dayEnd, 34.7, 135.5)
    val marks = SunMarks.of(DAY, TOKYO, listOf(east, flight(at(11), at(13), 35.0, 139.0, 34.7, 135.5), west))
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    assertNear(SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!.sunriseMs, marks[0].timeMs)
    assertNear(SunTimes.of(DAY, 34.7, 135.5, TOKYO)!!.sunsetMs, marks[1].timeMs)
  }

  @Test
  fun `1 日じゅう経路の点から遠い移動の途中なら、何も出さない`() {
    // 4 時から 23 時まで、出発と到着の 2 点しかない移動。日の出も日の入りも、経路の点から何時間も離れている
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(flight(at(4), at(23), 35.0, 139.0, 35.0, 131.0))))
  }

  @Test
  fun `端末の時刻帯と地点の経度が大きくずれても、日の出と日の入りを 1 つずつ出す`() {
    // 端末は東京の時刻帯のまま、西経 75 度にいる。東京の暦の日の昼は、その地点の夜にあたる
    val marks = SunMarks.of(DAY, TOKYO, listOf(stay(dayStart, dayEnd, 40.0, -75.0)))
    assertEquals(1, marks.count { it.kind == SunMarkKind.SUNRISE })
    assertEquals(1, marks.count { it.kind == SunMarkKind.SUNSET })
    val days = listOf(DAY.minusDays(1), DAY, DAY.plusDays(1)).mapNotNull { SunTimes.of(it, 40.0, -75.0, TOKYO) }
    for (mark in marks) {
      val expected = days.map { if (mark.kind == SunMarkKind.SUNRISE) it.sunriseMs else it.sunsetMs }
      assertTrue(expected.any { abs(it - mark.timeMs) <= MINUTE })
    }
  }

  /** [startMs] から 3 時間、北緯 35 度を東（[east] が false なら西）へ時速 [kmh] で進み、60 秒おきに点を取る移動の日。 */
  private fun movingDay(
    startMs: Long,
    kmh: Double,
    east: Boolean = true,
  ): List<Trace> {
    val degPerMinute = kmh / 60 / (111.32 * cos(Math.toRadians(35.0))) * (if (east) 1 else -1)
    val path = (0..180).map { LocationPoint(startMs + it * MINUTE, 35.0, 135.0 + it * degPerMinute, 10f) }
    val endMs = startMs + 180 * MINUTE
    return listOf(stay(dayStart, startMs, 35.0, 135.0), Move(startMs, endMs, path), stay(endMs, dayEnd, 35.0, path.last().longitude))
  }

  @Test
  fun `日の出のころに密な経路で東や西へ動いても、日の出と日の入りを 1 つずつ出す`() {
    // 時速 100km（車）、270km（新幹線）、5km（徒歩）。出発を 4 時から 5 分ずつずらし、日の出がどの点の間に落ちても消えないことを確かめる
    for (kmh in listOf(100.0, 270.0, 5.0)) {
      for (east in listOf(true, false)) {
        for (k in 0..24) {
          val traces = movingDay(at(4) + k * 5 * MINUTE, kmh, east)
          val marks = SunMarks.of(DAY, TOKYO, traces)
          val label = "時速 $kmh ${if (east) "東" else "西"} $k"
          assertEquals(label, listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
          val spot = Traces.spotAt(traces, marks[0].timeMs)!!
          assertNear(SunTimes.of(DAY, spot.latitude, spot.longitude, TOKYO)!!.sunriseMs, marks[0].timeMs)
        }
      }
    }
  }

  @Test
  fun `経路に同じ時刻の点が 2 つあっても、日の出を 1 つ出す`() {
    val start = at(6)
    val path =
      (0..60).flatMap { i ->
        val p = LocationPoint(start + i * MINUTE, 35.0, 139.0 + i * 0.01, 10f)
        if (i % 10 == 0) listOf(p, p.copy(longitude = p.longitude + 0.005)) else listOf(p)
      }
    val traces = listOf(stay(dayStart, start, 35.0, 139.0), Move(start, start + 60 * MINUTE, path), stay(start + 60 * MINUTE, dayEnd, 35.0, 139.6))
    val marks = SunMarks.of(DAY, TOKYO, traces)
    assertEquals(listOf(SunMarkKind.SUNRISE, SunMarkKind.SUNSET), kinds(marks))
    val spot = Traces.spotAt(traces, marks[0].timeMs)!!
    assertNear(SunTimes.of(DAY, spot.latitude, spot.longitude, TOKYO)!!.sunriseMs, marks[0].timeMs)
  }

  @Test
  fun `日が出ているかは、日の出と日の入りの時刻の間かとそろう`() {
    val sun = SunTimes.of(DAY, 35.0, 139.0, TOKYO)!!
    assertTrue(SunTimes.isUp(sun.sunriseMs + MINUTE, 35.0, 139.0))
    assertTrue(!SunTimes.isUp(sun.sunriseMs - MINUTE, 35.0, 139.0))
    assertTrue(SunTimes.isUp(sun.sunsetMs - MINUTE, 35.0, 139.0))
    assertTrue(!SunTimes.isUp(sun.sunsetMs + MINUTE, 35.0, 139.0))
    // 極夜と白夜
    assertTrue(!SunTimes.isUp(at(12, 0, LocalDate.of(2026, 12, 21)), 80.0, 15.0))
    assertTrue(SunTimes.isUp(at(0, 0, LocalDate.of(2026, 6, 21)), 80.0, 15.0))
  }

  @Test
  fun `位置の分からない日は何も出さない`() {
    assertEquals(emptyList<SunMark>(), SunMarks.of(DAY, TOKYO, listOf(Gap(dayStart, dayEnd))))
  }
}
