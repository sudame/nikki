package net.sudame.nikki.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters
import kotlin.math.floor

/**
 * 日本の祝日と休日。「国民の祝日に関する法律」の規則を、施行の日からの移り変わりも含めてコードにした。
 * 春分の日と秋分の日は、毎年の官報の公示に代えて天文の近似式で求める。式が合うのは 2099 年までなので、それより後は出さない。
 */
object Holidays {
  private val LAW_START: LocalDate = LocalDate.of(1948, 7, 20)
  private const val LAST_EQUINOX_YEAR = 2099

  /** 振替休日を定めた改正の施行日。 */
  private val SUBSTITUTE_START: LocalDate = LocalDate.of(1973, 4, 12)

  /** 振替休日が「日曜の祝日のあと、最初の祝日でない日」になった改正の施行日。それまでは翌日が祝日なら振替休日はない。 */
  private val SUBSTITUTE_CHAIN_START: LocalDate = LocalDate.of(2007, 1, 1)

  /** 国民の休日（祝日にはさまれた日）を定めた改正の施行日。 */
  private val SANDWICH_START: LocalDate = LocalDate.of(1985, 12, 27)

  /** 一度きりの休日。 */
  private val SPECIAL: Map<LocalDate, String> =
    mapOf(
      LocalDate.of(1959, 4, 10) to "皇太子明仁親王の結婚の儀",
      LocalDate.of(1989, 2, 24) to "昭和天皇の大喪の礼",
      LocalDate.of(1990, 11, 12) to "即位礼正殿の儀",
      LocalDate.of(1993, 6, 9) to "皇太子徳仁親王の結婚の儀",
      LocalDate.of(2019, 5, 1) to "天皇の即位の日",
      LocalDate.of(2019, 10, 22) to "即位礼正殿の儀",
    )

  /** その日の祝日か休日の名前。平日と土日は null。 */
  fun nameOf(date: LocalDate): String? {
    if (date.isBefore(LAW_START)) return null
    nationalHoliday(date)?.let { return it }
    if (isSubstitute(date)) return "振替休日"
    if (isSandwiched(date)) return "国民の休日"
    return null
  }

  /** 「国民の祝日」そのもの（振替休日と国民の休日を含まない）。 */
  private fun nationalHoliday(date: LocalDate): String? {
    if (date.isBefore(LAW_START)) return null
    SPECIAL[date]?.let { return it }
    val y = date.year
    val m = date.monthValue
    val d = date.dayOfMonth
    return when (m) {
      1 -> january(date, y, d)
      2 -> february(y, d)
      3 -> if (d == springEquinox(y)) "春分の日" else null
      4 -> if (d == 29) aprilTwentyNinth(y) else null
      5 -> may(y, d)
      7 -> july(date, y, d)
      8 -> august(y, d)
      9 -> september(date, y, d)
      10 -> october(date, y, d)
      11 -> november(d)
      12 -> if (d == 23 && y in 1989..2018) "天皇誕生日" else null
      else -> null
    }
  }

  private fun january(
    date: LocalDate,
    y: Int,
    d: Int,
  ): String? =
    when {
      d == 1 -> "元日"
      y in 1949..1999 && d == 15 -> "成人の日"
      y >= 2000 && date == nthMonday(y, Month.JANUARY, 2) -> "成人の日"
      else -> null
    }

  private fun february(
    y: Int,
    d: Int,
  ): String? =
    when {
      d == 11 && y >= 1967 -> "建国記念の日"
      d == 23 && y >= 2020 -> "天皇誕生日"
      else -> null
    }

  private fun aprilTwentyNinth(y: Int): String =
    when {
      y <= 1988 -> "天皇誕生日"
      y <= 2006 -> "みどりの日"
      else -> "昭和の日"
    }

  private fun may(
    y: Int,
    d: Int,
  ): String? =
    when {
      d == 3 -> "憲法記念日"
      d == 4 && y >= 2007 -> "みどりの日"
      d == 5 -> "こどもの日"
      else -> null
    }

  private fun july(
    date: LocalDate,
    y: Int,
    d: Int,
  ): String? =
    when (y) {
      // 東京五輪の年は、海の日とスポーツの日を開会式の前後へ移した
      2020 -> {
        mapOf(23 to "海の日", 24 to "スポーツの日")[d]
      }

      2021 -> {
        mapOf(22 to "海の日", 23 to "スポーツの日")[d]
      }

      in 1996..2002 -> {
        if (d == 20) "海の日" else null
      }

      else -> {
        if (y >= 2003 && date == nthMonday(y, Month.JULY, 3)) "海の日" else null
      }
    }

  private fun august(
    y: Int,
    d: Int,
  ): String? {
    val day =
      when {
        y == 2020 -> 10
        y == 2021 -> 8
        y >= 2016 -> 11
        else -> return null
      }
    return if (d == day) "山の日" else null
  }

  private fun september(
    date: LocalDate,
    y: Int,
    d: Int,
  ): String? =
    when {
      d == autumnEquinox(y) -> "秋分の日"
      y in 1966..2002 && d == 15 -> "敬老の日"
      y >= 2003 && date == nthMonday(y, Month.SEPTEMBER, 3) -> "敬老の日"
      else -> null
    }

  private fun october(
    date: LocalDate,
    y: Int,
    d: Int,
  ): String? =
    when {
      y in 1966..1999 && d == 10 -> "体育の日"
      y in 2000..2019 && date == nthMonday(y, Month.OCTOBER, 2) -> "体育の日"
      y >= 2022 && date == nthMonday(y, Month.OCTOBER, 2) -> "スポーツの日"
      else -> null
    }

  private fun november(d: Int): String? =
    when (d) {
      3 -> "文化の日"
      23 -> "勤労感謝の日"
      else -> null
    }

  /** 日曜の祝日の代わりの休み。2007 年からは、祝日が続いてもその次の祝日でない日が休みになる。 */
  private fun isSubstitute(date: LocalDate): Boolean {
    if (date.isBefore(SUBSTITUTE_START)) return false
    if (date.isBefore(SUBSTITUTE_CHAIN_START)) {
      val prev = date.minusDays(1)
      return prev.dayOfWeek == DayOfWeek.SUNDAY && nationalHoliday(prev) != null
    }
    var prev = date.minusDays(1)
    while (nationalHoliday(prev) != null) {
      if (prev.dayOfWeek == DayOfWeek.SUNDAY) return true
      prev = prev.minusDays(1)
    }
    return false
  }

  /** 前の日と次の日が祝日にはさまれた日。日曜と振替休日は除く。 */
  private fun isSandwiched(date: LocalDate): Boolean {
    if (date.isBefore(SANDWICH_START)) return false
    if (date.dayOfWeek == DayOfWeek.SUNDAY) return false
    return nationalHoliday(date.minusDays(1)) != null && nationalHoliday(date.plusDays(1)) != null
  }

  private fun nthMonday(
    year: Int,
    month: Month,
    n: Int,
  ): LocalDate = LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, DayOfWeek.MONDAY))

  /** 春分の日（3 月の日）。式が合わない年は 0。 */
  private fun springEquinox(year: Int): Int = equinox(year, if (year >= 1980) 20.8431 else 20.8357)

  /** 秋分の日（9 月の日）。式が合わない年は 0。 */
  private fun autumnEquinox(year: Int): Int = equinox(year, if (year >= 1980) 23.2488 else 23.2588)

  private fun equinox(
    year: Int,
    base: Double,
  ): Int {
    if (year > LAST_EQUINOX_YEAR) return 0
    val leapBase = if (year >= 1980) 1980 else 1983
    // 式は 4 で割った商を 0 の方へ切り捨てる（Kotlin の整数の割り算と同じ）
    return floor(base + 0.242194 * (year - 1980) - (year - leapBase) / 4).toInt()
  }
}
