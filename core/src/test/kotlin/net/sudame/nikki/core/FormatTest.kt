package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
  @Test
  fun `時刻は時と 2 桁の分で書く`() {
    assertEquals("9:05", Format.clock(at(9, 5), DAY, TOKYO))
  }

  @Test
  fun `日をまたいだ夜中は 24 を足す`() {
    assertEquals("25:30", Format.clock(at(1, 30, DAY.plusDays(1)), DAY, TOKYO))
  }

  @Test
  fun `時間は分で切り捨てた時刻の差にする`() {
    // 8:09:40 から 8:30:20 は 20 分 40 秒たっているが、画面の時刻は 8:09 と 8:30 なので 21 分
    assertEquals(21 * MINUTE, Format.span(at(8, 9) + 40_000, at(8, 30) + 20_000))
    assertEquals(0L, Format.span(at(8, 9) + 10_000, at(8, 9) + 50_000))
  }

  @Test
  fun `長さは時間と分で書く`() {
    assertEquals("1分未満", Format.duration(30_000))
    assertEquals("45分", Format.duration(45 * MINUTE))
    assertEquals("2時間", Format.duration(120 * MINUTE))
    assertEquals("2時間5分", Format.duration(125 * MINUTE))
  }

  @Test
  fun `歩数は 3 桁ごとに区切る`() {
    assertEquals("1,234歩", Format.steps(1234))
  }

  @Test
  fun `距離は 1km 未満なら 10m 単位、10km 未満なら小数 1 桁`() {
    assertEquals("350m", Format.distance(347.0))
    assertEquals("1.5km", Format.distance(1500.0))
    assertEquals("12km", Format.distance(12_400.0))
  }

  @Test
  fun `丸めて桁が上がったら次の書き方にする`() {
    assertEquals("1.0km", Format.distance(995.0))
    assertEquals("10km", Format.distance(9960.0))
  }

  @Test
  fun `日付は曜日つきで書く`() {
    assertEquals("12月6日（日）", Format.date(DAY))
  }
}
