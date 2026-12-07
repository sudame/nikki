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
  fun `折り返さない文字列は字の間に WORD JOINER を挟み、空白を NO-BREAK SPACE にする`() {
    assertEquals("日\u2060の\u2060入\u2060り\u2060\u00A0\u20601\u20607\u2060:\u20603\u20600", Format.unbreakable("日の入り 17:30"))
    assertEquals("", Format.unbreakable(""))
  }

  @Test
  fun `サロゲートペアや絵文字のつながりの間には WORD JOINER を挟まない`() {
    // サロゲートペアの漢字、ZWJ でつないだ家族、ZWJ の後ろが BMP の字の黒猫、異体字セレクタ付きの晴れ、国旗、肌の色を変えた手
    listOf(
      "\uD867\uDE3D",
      "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67",
      "\uD83D\uDC08\u200D\u2B1B",
      "\u2600\uFE0F",
      "\uD83C\uDDEF\uD83C\uDDF5",
      "\uD83D\uDC4D\uD83C\uDFFD",
    ).forEach { emoji ->
      assertEquals(emoji, Format.unbreakable(emoji))
      assertEquals("a\u2060$emoji\u2060b", Format.unbreakable("a${emoji}b"))
    }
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
