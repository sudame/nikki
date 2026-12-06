package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

class SunTimesTest {
  /** [ms] を東京の時刻にして、[expected]（「6:48」の形）との差が [toleranceMin] 分以内か確かめる。 */
  private fun assertClock(
    expected: String,
    ms: Long?,
    toleranceMin: Int = 2,
  ) {
    assertNotNull(ms)
    val actual = Instant.ofEpochMilli(ms!!).atZone(TOKYO).toLocalTime()
    val want = LocalTime.parse(if (expected.length == 4) "0$expected" else expected)
    val diff = abs(actual.toSecondOfDay() - want.toSecondOfDay()) / 60.0
    assertTrue("$expected のはずが $actual", diff <= toleranceMin)
  }

  // 期待値は、Open-Meteo の日の出・日の入り（同じ地点の格子）を分単位に丸めたもの

  @Test
  fun `冬の日の出と日の入り`() {
    val sun = SunTimes.of(LocalDate.of(2026, 11, 30), 35.0, 135.0, TOKYO)!!
    assertClock("6:48", sun.sunriseMs)
    assertClock("16:48", sun.sunsetMs)
  }

  @Test
  fun `夏至のころの日の出と日の入り`() {
    val sun = SunTimes.of(LocalDate.of(2025, 6, 21), 35.04, 135.0, TOKYO)!!
    assertClock("4:46", sun.sunriseMs)
    assertClock("19:17", sun.sunsetMs)
  }

  @Test
  fun `北と南で日の出の時刻が違う`() {
    val north = SunTimes.of(LocalDate.of(2025, 3, 20), 42.99, 140.95, TOKYO)!!
    assertClock("5:39", north.sunriseMs)
    assertClock("17:48", north.sunsetMs)
    val south = SunTimes.of(LocalDate.of(2025, 3, 20), 25.98, 127.97, TOKYO)!!
    assertClock("6:32", south.sunriseMs)
    assertClock("18:39", south.sunsetMs)
  }

  @Test
  fun `日の出と日の入りはその日のうちにある`() {
    val date = LocalDate.of(2026, 12, 6)
    val sun = SunTimes.of(date, 35.0, 139.0, TOKYO)!!
    val start = date.atStartOfDay(TOKYO).toInstant().toEpochMilli()
    val end =
      date
        .plusDays(1)
        .atStartOfDay(TOKYO)
        .toInstant()
        .toEpochMilli()
    assertTrue(sun.sunriseMs in start until end)
    assertTrue(sun.sunsetMs in start until end)
    assertTrue(sun.sunriseMs < sun.sunsetMs)
  }

  @Test
  fun `白夜と極夜では日の出も日の入りもない`() {
    assertNull(SunTimes.of(LocalDate.of(2026, 12, 21), 80.0, 15.0, TOKYO))
    assertNull(SunTimes.of(LocalDate.of(2026, 6, 21), 80.0, 15.0, TOKYO))
  }

  @Test
  fun `見出しに出す書き方`() {
    val date = LocalDate.of(2026, 11, 30)
    val sun = SunTimes.of(date, 35.0, 135.0, TOKYO)!!
    val text = SunTimes.text(sun, date, TOKYO)
    assertTrue(text, text.matches(Regex("日の出 6:4\\d · 日の入り 16:4\\d")))
  }

  @Test
  fun `日の入りが夜中の 0 時を過ぎる地点でも、その日の日の出より後の日の入りを選ぶ`() {
    // 北緯 66 度の初夏は、日の入りが翌日の 0 時を過ぎる
    val zone = java.time.ZoneId.of("Atlantic/Reykjavik")
    val date = LocalDate.of(2026, 6, 10)
    val sun = SunTimes.of(date, 66.0, -22.0, zone)!!
    assertTrue(sun.sunriseMs < sun.sunsetMs)
    val sunrise = Instant.ofEpochMilli(sun.sunriseMs).atZone(zone)
    val sunset = Instant.ofEpochMilli(sun.sunsetMs).atZone(zone)
    assertEquals(date, sunrise.toLocalDate())
    assertEquals(date.plusDays(1), sunset.toLocalDate())
    // 北極圏の少し南なので、昼の長さは 24 時間に近い
    val hours = (sun.sunsetMs - sun.sunriseMs) / 3_600_000.0
    assertTrue("$hours", hours in 22.0..24.0)
    // 夜中の分は 24 を足して書く
    assertTrue(SunTimes.text(sun, date, zone), SunTimes.text(sun, date, zone).contains(Regex("日の入り 2[4-5]:")))
  }
}
