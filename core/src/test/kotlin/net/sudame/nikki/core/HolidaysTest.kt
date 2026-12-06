package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class HolidaysTest {
  private fun name(
    year: Int,
    month: Int,
    day: Int,
  ): String? = Holidays.nameOf(LocalDate.of(year, month, day))

  /** [year] の祝日と休日を、日付の順に「月/日 名前」で並べる。 */
  private fun list(year: Int): List<String> {
    var date = LocalDate.of(year, 1, 1)
    val out = mutableListOf<String>()
    while (date.year == year) {
      Holidays.nameOf(date)?.let { out += "${date.monthValue}/${date.dayOfMonth} $it" }
      date = date.plusDays(1)
    }
    return out
  }

  @Test
  fun `2025 年の祝日と振替休日がそろう`() {
    assertEquals(
      listOf(
        "1/1 元日",
        "1/13 成人の日",
        "2/11 建国記念の日",
        "2/23 天皇誕生日",
        "2/24 振替休日",
        "3/20 春分の日",
        "4/29 昭和の日",
        "5/3 憲法記念日",
        "5/4 みどりの日",
        "5/5 こどもの日",
        "5/6 振替休日",
        "7/21 海の日",
        "8/11 山の日",
        "9/15 敬老の日",
        "9/23 秋分の日",
        "10/13 スポーツの日",
        "11/3 文化の日",
        "11/23 勤労感謝の日",
        "11/24 振替休日",
      ),
      list(2025),
    )
  }

  @Test
  fun `2026 年は敬老の日と秋分の日にはさまれた日が国民の休日になる`() {
    assertEquals(
      listOf(
        "1/1 元日",
        "1/12 成人の日",
        "2/11 建国記念の日",
        "2/23 天皇誕生日",
        "3/20 春分の日",
        "4/29 昭和の日",
        "5/3 憲法記念日",
        "5/4 みどりの日",
        "5/5 こどもの日",
        "5/6 振替休日",
        "7/20 海の日",
        "8/11 山の日",
        "9/21 敬老の日",
        "9/22 国民の休日",
        "9/23 秋分の日",
        "10/12 スポーツの日",
        "11/3 文化の日",
        "11/23 勤労感謝の日",
      ),
      list(2026),
    )
  }

  @Test
  fun `2019 年の即位の前後は 10 連休になる`() {
    assertEquals("昭和の日", name(2019, 4, 29))
    assertEquals("国民の休日", name(2019, 4, 30))
    assertEquals("天皇の即位の日", name(2019, 5, 1))
    assertEquals("国民の休日", name(2019, 5, 2))
    assertEquals("振替休日", name(2019, 5, 6))
    assertEquals("即位礼正殿の儀", name(2019, 10, 22))
    // 2019 年は天皇誕生日がない
    assertNull(name(2019, 12, 23))
    assertNull(name(2019, 2, 23))
  }

  @Test
  fun `2020 年と 2021 年は五輪のため祝日が動く`() {
    assertEquals("海の日", name(2020, 7, 23))
    assertEquals("スポーツの日", name(2020, 7, 24))
    assertEquals("山の日", name(2020, 8, 10))
    assertNull(name(2020, 7, 20))
    assertNull(name(2020, 10, 12))
    assertEquals("海の日", name(2021, 7, 22))
    assertEquals("スポーツの日", name(2021, 7, 23))
    assertEquals("山の日", name(2021, 8, 8))
    assertEquals("振替休日", name(2021, 8, 9))
    assertNull(name(2021, 7, 19))
    assertNull(name(2021, 8, 11))
    assertNull(name(2021, 10, 11))
  }

  @Test
  fun `2007 年からは、日曜の祝日のあと最初の平日が振替休日になる`() {
    // 2008 年 5 月 4 日は日曜。翌日はこどもの日なので、その次の日が休みになる
    assertEquals("みどりの日", name(2008, 5, 4))
    assertEquals("こどもの日", name(2008, 5, 5))
    assertEquals("振替休日", name(2008, 5, 6))
  }

  @Test
  fun `2006 年までは、日曜の祝日の翌日が祝日なら振替休日はない`() {
    // 2003 年 5 月 4 日は日曜の国民の休日（祝日ではない）。5 月 3 日は土曜
    assertNull(name(2003, 5, 4))
    assertEquals("こどもの日", name(2003, 5, 5))
    assertNull(name(2003, 5, 6))
    // 1997 年 5 月 4 日は日曜で、はさまれていても国民の休日にならない。翌日はこどもの日
    assertNull(name(1997, 5, 4))
    // 2006 年 1 月 1 日は日曜なので、翌日が振替休日
    assertEquals("振替休日", name(2006, 1, 2))
  }

  @Test
  fun `振替休日は 1973 年 4 月 12 日の施行から始まる`() {
    // 1973 年 4 月 29 日（天皇誕生日）は日曜で、翌日が最初の振替休日
    assertEquals("天皇誕生日", name(1973, 4, 29))
    assertEquals("振替休日", name(1973, 4, 30))
    // 1973 年 2 月 11 日も日曜だったが、施行の前なので振替休日はない
    assertNull(name(1973, 2, 12))
  }

  @Test
  fun `国民の休日は 1985 年 12 月 27 日の施行から始まる`() {
    // 1988 年 5 月 4 日は水曜で、憲法記念日とこどもの日にはさまれる
    assertEquals("国民の休日", name(1988, 5, 4))
    // 1985 年 5 月 4 日は土曜で、施行の前
    assertNull(name(1985, 5, 4))
    // 2009 年と 2015 年の 9 月にも、はさまれた日がある
    assertEquals("国民の休日", name(2009, 9, 22))
    assertEquals("国民の休日", name(2015, 9, 22))
  }

  @Test
  fun `祝日の名前と日付の移り変わり`() {
    assertEquals("成人の日", name(1999, 1, 15))
    assertEquals("成人の日", name(2000, 1, 10))
    assertNull(name(2000, 1, 15))
    assertEquals("体育の日", name(1999, 10, 10))
    assertEquals("体育の日", name(2019, 10, 14))
    assertEquals("海の日", name(1996, 7, 20))
    assertEquals("海の日", name(2003, 7, 21))
    assertNull(name(1995, 7, 20))
    assertEquals("敬老の日", name(2002, 9, 15))
    assertEquals("振替休日", name(2002, 9, 16))
    assertEquals("敬老の日", name(2003, 9, 15))
    assertEquals("みどりの日", name(1989, 4, 29))
    assertEquals("みどりの日", name(2006, 4, 29))
    assertEquals("昭和の日", name(2007, 4, 29))
    assertEquals("天皇誕生日", name(1988, 4, 29))
    assertEquals("天皇誕生日", name(1989, 12, 23))
    assertEquals("天皇誕生日", name(2018, 12, 23))
    assertEquals("天皇誕生日", name(2020, 2, 23))
    assertNull(name(2015, 8, 11))
    assertEquals("山の日", name(2016, 8, 11))
    assertNull(name(1966, 2, 11))
    assertEquals("建国記念の日", name(1967, 2, 11))
    assertEquals("敬老の日", name(1966, 9, 15))
    assertEquals("体育の日", name(1966, 10, 10))
    assertNull(name(1965, 9, 15))
  }

  @Test
  fun `一度きりの休日`() {
    assertEquals("皇太子明仁親王の結婚の儀", name(1959, 4, 10))
    assertEquals("昭和天皇の大喪の礼", name(1989, 2, 24))
    assertEquals("即位礼正殿の儀", name(1990, 11, 12))
    assertEquals("皇太子徳仁親王の結婚の儀", name(1993, 6, 9))
  }

  @Test
  fun `春分の日と秋分の日は年によって動く`() {
    assertEquals("春分の日", name(1999, 3, 21))
    assertEquals("秋分の日", name(1999, 9, 23))
    assertEquals("春分の日", name(2012, 3, 20))
    assertEquals("秋分の日", name(2012, 9, 22))
    assertEquals("春分の日", name(2024, 3, 20))
    assertEquals("秋分の日", name(2024, 9, 22))
    assertEquals("振替休日", name(2024, 9, 23))
    assertEquals("春分の日", name(2028, 3, 20))
    assertEquals("秋分の日", name(2028, 9, 22))
    assertEquals("春分の日", name(1960, 3, 20))
    assertEquals("秋分の日", name(1979, 9, 24))
  }

  @Test
  fun `祝日法より前と、春分と秋分を計算できない年は出さない`() {
    assertNull(name(1948, 1, 1))
    // 祝日法は 1948 年 7 月 20 日の施行なので、その年の文化の日から祝日になる
    assertEquals("文化の日", name(1948, 11, 3))
    assertEquals("元日", name(1949, 1, 1))
    assertNull(name(2100, 3, 20))
    assertNull(name(2100, 9, 23))
    // 2100 年でも、日付の決まった祝日は出す
    assertEquals("元日", name(2100, 1, 1))
  }

  @Test
  fun `平日は祝日でない`() {
    assertNull(name(2026, 12, 7))
    assertNull(name(2026, 12, 6))
  }
}
