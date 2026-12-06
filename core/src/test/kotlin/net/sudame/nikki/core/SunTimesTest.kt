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
    assertTrue(sun.sunriseMs!! in start until end)
    assertTrue(sun.sunsetMs!! in start until end)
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
    assertEquals("", SunTimes.text(SunTimes(null, null), date, TOKYO))
  }
}
