package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RainMarksTest {
  private val dayStart = DayClock.startOf(DAY, TOKYO)
  private val dayEnd = DayClock.endOf(DAY, TOKYO)

  private val home = WeatherSpot.of(35.0, 139.0)
  private val far = WeatherSpot.of(35.0, 139.5)

  private fun stay(
    from: Long,
    to: Long,
    spot: WeatherSpot,
  ) = Stay(from, to, spot.latitude, spot.longitude, emptyList())

  /** その日の [hour] 時。夜中は 24 を足して書く。 */
  private fun late(hour: Int) = dayStart + (hour - 4) * 60 * MINUTE

  private val allDayHome = listOf(stay(dayStart, dayEnd, home))

  /**
   * 1 時間ごとの天気の番号を、[codes] の順に並べた天気。null の時刻は値がない。
   * 番号はその時刻までの 1 時間の天気なので、i 番目の番号（4 時から i 時間目の 1 時間）は 5+i 時に置く。
   */
  private fun weather(
    spot: WeatherSpot,
    codes: List<Int?>,
  ): Map<String, SpotWeather> {
    val hours = codes.mapIndexedNotNull { i, code -> code?.let { HourWeather(late(5 + i), 10.0, it) } }
    return mapOf(spot.key to SpotWeather(spot, null, hours))
  }

  /** 24 時間分の番号。[wet] に入る 1 時間（4 時から何時間目か）は [code]、ほかは晴れ。 */
  private fun day(
    vararg wet: IntRange,
    code: Int = RAIN,
  ): List<Int?> = List(24) { i -> if (wet.any { i in it }) code else SUNNY }

  /** [from] に降り出し、[until] にやんだ短い雨。 */
  private fun span(
    from: Long,
    until: Long,
    snow: Boolean = false,
  ) = RainMark(from, RainMarkKind.SPAN, snow, until)

  /** [from] から [until] までは降っていたと分かるが、降り始めかやみを言い切れない雨。 */
  private fun seen(
    from: Long,
    until: Long,
  ) = RainMark(from, RainMarkKind.SEEN, untilMs = until)

  private fun marks(
    codes: List<Int?>,
    traces: List<Trace> = allDayHome,
    nowMs: Long = Long.MAX_VALUE,
  ) = RainMarks.of(DAY, TOKYO, traces, weather(home, codes), nowMs)

  @Test
  fun `降り始めとやんだ時刻を 1 つずつ出す`() {
    // 10 時から 13 時まで雨、14 時に晴れ
    assertEquals(
      listOf(RainMark(at(10), RainMarkKind.START), RainMark(at(14), RainMarkKind.STOP)),
      marks(day(6..9)),
    )
  }

  @Test
  fun `番号はその時刻までの 1 時間の天気なので、1 時間前を降り始めにする`() {
    // 17 時の番号だけが雨。16 時から 17 時に降った
    val hours = (5..27).map { h -> HourWeather(late(h), 10.0, if (h == 17) RAIN else SUNNY) }
    assertEquals(
      listOf(span(at(16), at(17))),
      RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours))),
    )
  }

  @Test
  fun `地点は、その 1 時間の真ん中にいた地点で決める`() {
    // 12 時 40 分に東の地点へ移った。12 時台の真ん中にはまだ自宅にいたので、13 時の番号は自宅のものを使う
    val traces = listOf(stay(dayStart, at(12, 40), home), stay(at(12, 40), dayEnd, far))
    val weathers = weather(home, day(8..8)) + weather(far, day())
    assertEquals(
      listOf(span(at(12), at(13))),
      RainMarks.of(DAY, TOKYO, traces, weathers),
    )
  }

  @Test
  fun `晴れとくもりの移り変わりは出さない`() {
    val codes = List(24) { i -> if (i % 3 == 0) 3 else SUNNY }
    assertEquals(emptyList<RainMark>(), marks(codes))
  }

  @Test
  fun `2 時間以下の晴れ間は、雨の続きとみなしてまとめる`() {
    // 10 時から雨、12 時と 13 時だけやんで、14 時から 15 時までまた雨
    assertEquals(
      listOf(RainMark(at(10), RainMarkKind.START), RainMark(at(16), RainMarkKind.STOP)),
      marks(day(6..7, 10..11)),
    )
  }

  @Test
  fun `3 時間の晴れ間があれば、別の雨に分ける`() {
    assertEquals(
      listOf(
        RainMark(at(9), RainMarkKind.START),
        RainMark(at(12), RainMarkKind.STOP),
        span(at(15), at(16)),
      ),
      marks(day(5..7, 11..11)),
    )
  }

  @Test
  fun `1 時間おきの通り雨が続いても、降り始めとやみは 1 つずつにする`() {
    assertEquals(
      listOf(RainMark(at(9), RainMarkKind.START), RainMark(at(18), RainMarkKind.STOP)),
      marks(day(5..5, 7..7, 9..9, 11..11, 13..13)),
    )
  }

  @Test
  fun `2 時間以下の短い雨は、降り始めの行に降っていた時間として 1 つで出す`() {
    assertEquals(listOf(span(at(15), at(16))), marks(day(11..11)))
    assertEquals(listOf(span(at(15), at(17))), marks(day(11..12)))
    // 3 時間なら降り始めとやみに分ける
    assertEquals(listOf(RainMark(at(15), RainMarkKind.START), RainMark(at(18), RainMarkKind.STOP)), marks(day(11..13)))
    assertEquals("15時ごろ 雪（16時ごろまで）", markLines(marks(day(11..11, code = SNOW))))
  }

  @Test
  fun `霧雨・にわか雨・雷雨も雨とみなす`() {
    for (code in listOf(51, 57, 61, 67, 80, 82, 95, 99)) {
      assertEquals("番号 $code", listOf(RainMarkKind.SPAN), marks(day(6..7, code = code)).map { it.kind })
    }
    for (code in listOf(0, 1, 2, 3, 45, 48)) {
      assertEquals("番号 $code", emptyList<RainMark>(), marks(day(6..7, code = code)))
    }
  }

  @Test
  fun `雪は雪として出し、雨と雪が入れ替わってもやみと降り始めに割らない`() {
    assertEquals(
      listOf(RainMark(at(10), RainMarkKind.START, snow = true), RainMark(at(14), RainMarkKind.STOP, snow = true)),
      marks(day(6..9, code = SNOW)),
    )
    // 雨から雪に変わってやんだ
    val codes =
      day(6..9).toMutableList().also {
        it[8] = SNOW
        it[9] = 85
      }
    assertEquals(
      listOf(RainMark(at(10), RainMarkKind.START), RainMark(at(14), RainMarkKind.STOP, snow = true)),
      marks(codes),
    )
  }

  @Test
  fun `窓の始まりからもう降っていたら、降り始めは出さない`() {
    // 4 時の値（3〜4 時）から 7 時の値（6〜7 時）まで雨、8 時からは晴れ
    fun hours(missing: Int? = null) = (4..27).filter { it != missing }.map { h -> HourWeather(late(h), 10.0, if (h in 4..7) RAIN else SUNNY) }

    fun marksOf(hours: List<HourWeather>) = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours)))
    assertEquals(listOf(RainMark(at(7), RainMarkKind.STOP)), marksOf(hours()))
    // やみも分からなければ、降っていた時間を出す
    assertEquals(listOf(seen(at(4), at(7))), marksOf(hours(missing = 8)))
    assertEquals("4時ごろ 雨が降っていた（7時ごろまでは）", markLines(marksOf(hours(missing = 8))))
  }

  @Test
  fun `4 時の値がどの地点にもなければ、先頭の雨は窓の頭から降っていたとせず、降っていた時間を出す`() {
    // 値は 5 時（4〜5 時）から。4〜7 時は雨、そのあとは晴れ。3〜4 時に降っていたかは分からないので、やみも言い切らない
    val weathers = weather(home, day(0..2)) + weather(far, day())
    assertEquals(listOf(seen(at(4), at(7))), RainMarks.of(DAY, TOKYO, allDayHome, weathers))
    assertEquals("4時ごろ 雨が降っていた（7時ごろまでは）", markLines(RainMarks.of(DAY, TOKYO, allDayHome, weathers)))
  }

  @Test
  fun `窓の終わりまで降っていたら、やみは出さない`() {
    assertEquals(listOf(RainMark(late(25), RainMarkKind.START)), marks(day(21..23)))
  }

  @Test
  fun `やんだあとの晴れ間が 3 時間に満たないうちは、やみを出さない`() {
    // 26 時にやんだが、窓は 28 時で終わる。2 時間では、また降り出すかもしれない
    assertEquals(listOf(RainMark(late(24), RainMarkKind.START)), marks(day(20..21)))
  }

  @Test
  fun `天気の値がない時刻をまたいだら、またいだ先の雨は降っていた時間として出す`() {
    // 10 時と 11 時の値がなく、12 時台は雨。13 時の値がなく、14 時からは晴れ
    val codes =
      day(8..8).toMutableList<Int?>().also {
        it[6] = null
        it[7] = null
        it[9] = null
      }
    assertEquals(listOf(seen(at(12), at(13))), marks(codes))
  }

  @Test
  fun `天気の分からない時間の直後から降っていたら、降り始めとやみを言い切らず、降っていた時間を出す`() {
    // 9 時から 12 時に降ってやみ、15 時台は分からず、16 時から 19 時は雨、その後は晴れ
    val codes = day(5..7, 12..14).toMutableList<Int?>().also { it[11] = null }
    assertEquals(
      listOf(RainMark(at(9), RainMarkKind.START), RainMark(at(12), RainMarkKind.STOP), seen(at(16), at(19))),
      marks(codes),
    )
    assertEquals("9時ごろ 雨（12時ごろまで） · 16時ごろ 雨が降っていた（19時ごろまでは）", markLines(marks(codes)))
  }

  @Test
  fun `旅行の日、朝の雨と移動先の雨を、どちらも降っていた時間として出す`() {
    // 窓の頭から 7 時まで雨、7 時台から 12 時台は分からない（移動中）、13 時から 19 時は雨、その後は晴れ
    val codes = day(0..2, 9..14).toMutableList<Int?>().also { for (i in 3..8) it[i] = null }
    assertEquals(listOf(seen(at(4), at(7)), seen(at(13), at(19))), marks(codes))
    // 朝の雨は、移動に入ってからやんだかが分からない。少なくとも 7 時ごろまでは降っていたと書き、やんだとは書かない
    assertEquals("4時ごろ 雨が降っていた（7時ごろまでは） · 13時ごろ 雨が降っていた（19時ごろまでは）", markLines(marks(codes)))
  }

  @Test
  fun `長い雨のあとに天気の分からない時間が来ても、降っていた時間の終わりは捨てない`() {
    // 8 時台は分からず（通勤の移動中）、9 時から 17 時は雨、17 時台はまた分からず、その後は晴れ
    val codes =
      day(5..12).toMutableList<Int?>().also {
        it[4] = null
        it[13] = null
      }
    assertEquals(listOf(seen(at(9), at(17))), marks(codes))
    assertEquals("9時ごろ 雨が降っていた（17時ごろまでは）", markLines(marks(codes)))
  }

  @Test
  fun `晴れ間に天気の分からない時間が混じっても、2 時間以下ならつなぐ`() {
    // 10 時から 12 時に雨、12 時台は分からず、13 時台は晴れ、14 時台はまた雨
    val codes = day(6..7, 10..10).toMutableList<Int?>().also { it[8] = null }
    assertEquals(
      listOf(RainMark(at(10), RainMarkKind.START), RainMark(at(15), RainMarkKind.STOP)),
      marks(codes),
    )
  }

  @Test
  fun `やみの分からない雨のあと、晴れが 2 時間しか分からなければ、次の雨は降っていた時間として出す`() {
    // 6 時から 8 時に雨、8 時台は分からず（移動中など）、9 時から 11 時は晴れ、11 時台はまた雨
    val codes = day(2..3, 7..7).toMutableList<Int?>().also { it[4] = null }
    assertEquals(listOf(RainMark(at(6), RainMarkKind.START), seen(at(11), at(12))), marks(codes))
  }

  @Test
  fun `やみの分からない雨のあとでも、晴れが 3 時間続いたと分かれば、あとの雨は普通に出す`() {
    // 自宅で雨、8 時台はどの地点からも遠い電車の中、9 時からは仕事場で、夕方に通り雨
    val work = WeatherSpot.of(35.0, 139.2)
    val middle = 139.1
    val train = Move(at(8, 10), at(9), listOf(LocationPoint(at(8, 10), 35.0, middle, 10f), LocationPoint(at(9), 35.0, middle, 10f)))
    val traces = listOf(stay(dayStart, at(8, 10), home), train, stay(at(9), dayEnd, work))

    fun hours(vararg wet: Int) = (4..27).map { h -> HourWeather(late(h), 10.0, if (h in wet) RAIN else SUNNY) }
    val weathers = mapOf(home.key to SpotWeather(home, null, hours(7, 8)), work.key to SpotWeather(work, null, hours(18)))
    assertEquals(
      listOf(RainMark(at(6), RainMarkKind.START), span(at(17), at(18))),
      RainMarks.of(DAY, TOKYO, traces, weathers),
    )
    assertEquals("6時ごろ 雨が降り出す · 17時ごろ 雨（18時ごろまで）", markLines(RainMarks.of(DAY, TOKYO, traces, weathers)))
  }

  @Test
  fun `実際に取れる形（4 時から翌 3 時の値）で、窓の頭の雨の降り始めを出す`() {
    // 4 時の値は 3〜4 時の天気。晴れていて、5 時の値（4〜5 時）が雨なら、4 時に降り始めた
    fun hours(vararg wet: Int) = (4..27).map { h -> HourWeather(late(h), 10.0, if (h in wet) RAIN else SUNNY) }
    val start = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours(5, 6, 7))))
    assertEquals(listOf(RainMark(at(4), RainMarkKind.START), RainMark(at(7), RainMarkKind.STOP)), start)
    // 3〜4 時から降っていたら、降り始めは出さない
    val already = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours(4, 5))))
    assertEquals(listOf(RainMark(at(5), RainMarkKind.STOP)), already)
    // 最後の値は翌 3 時（2〜3 時）まで。翌 1 時にやんでも、晴れが 3 時間続いたとは分からないので、やみは出さない
    // 3〜4 時だけ降っていて、そのあとが分からなければ、4 時までは降っていた
    val first = (4..27).map { h -> HourWeather(late(h), 10.0, if (h == 4) RAIN else SUNNY) }.filter { it.timeMs != late(5) }
    val head = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, first)))
    assertEquals(listOf(seen(at(4), at(4))), head)
    assertEquals("4時ごろ 雨が降っていた", markLines(head))
    // きょうの 4 時半。3〜4 時に降っていて、4〜5 時の値はまだない。いまも降っているかもしれないので、4 時に降っているとして書く。降り出したとは書かない
    val now = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours(4))), nowMs = at(4, 30))
    assertEquals(listOf(RainMark(at(4), RainMarkKind.ONGOING)), now)
    assertEquals("4時ごろ 雨が降っている", markLines(now))
    // 7 時半まで降り続いていても同じ
    val later = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours(4, 5, 6, 7))), nowMs = at(7, 30))
    assertEquals(listOf(RainMark(at(4), RainMarkKind.ONGOING)), later)
    val night = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to SpotWeather(home, null, hours(24, 25))))
    assertEquals(listOf(RainMark(late(23), RainMarkKind.START)), night)
  }

  @Test
  fun `まだ来ていない時刻の天気は使わない`() {
    // いまは 15 時半。16 時からの雨は予報の値なので出さない
    assertEquals(emptyList<RainMark>(), marks(day(12..14), nowMs = at(15, 30)))
    // 14 時に降り始めたのは出す。15 時にやんだかは、まだ分からない
    assertEquals(listOf(RainMark(at(14), RainMarkKind.START)), marks(day(10..10), nowMs = at(15, 30)))
  }

  @Test
  fun `天気の分からない時間の直後から降っていて、いまも降っているかもしれない雨は、降っているとして書く`() {
    // いまは 15 時半。12 時台は分からず、13 時から 15 時は雨。降り始めもやみも分からない
    val codes = day(9..10).toMutableList<Int?>().also { it[8] = null }
    val now = marks(codes, nowMs = at(15, 30))
    assertEquals(listOf(RainMark(at(13), RainMarkKind.ONGOING)), now)
    assertEquals("13時ごろ 雨が降っている", markLines(now))
  }

  @Test
  fun `天気が取れない日は何も出さない`() {
    assertEquals(emptyList<RainMark>(), RainMarks.of(DAY, TOKYO, allDayHome, emptyMap()))
    assertEquals(emptyList<RainMark>(), marks(day(6..9), traces = listOf(Gap(dayStart, dayEnd))))
  }

  @Test
  fun `その時刻にいた地点の天気を使い、遠い地点の天気は使わない`() {
    // 朝は自宅、12 時からは 45km ほど東。雨が降ったのは東の地点だけ
    val traces = listOf(stay(dayStart, at(12), home), stay(at(12), dayEnd, far))
    val weathers = weather(home, day()) + weather(far, day(10..12))
    assertEquals(
      listOf(RainMark(at(14), RainMarkKind.START), RainMark(at(17), RainMarkKind.STOP)),
      RainMarks.of(DAY, TOKYO, traces, weathers),
    )
    // 東の地点の天気が取れていなければ、そこにいた間は何も出さない。自宅の天気で代わりにしない
    assertEquals(emptyList<RainMark>(), RainMarks.of(DAY, TOKYO, traces, weather(home, day(10..12))))
  }

  @Test
  fun `移動の途中は、近くの地点の天気を使う`() {
    // 移動の経路の点は、天気を問うた滞在の地点から 2km ほどしか離れていない
    val near = Spot(35.018, 139.0)
    val move = Move(at(9), at(11), listOf(LocationPoint(at(9), near.latitude, near.longitude, 10f), LocationPoint(at(11), near.latitude, near.longitude, 10f)))
    val traces = listOf(stay(dayStart, at(9), far), move, stay(at(11), dayEnd, far))
    // 10 時に雨だったのは、移動の近くの地点だけ
    val weathers = weather(home, day(6..6)) + weather(far, day())
    assertEquals(listOf(span(at(10), at(11))), RainMarks.of(DAY, TOKYO, traces, weathers))
  }

  @Test
  fun `降り始めのすぐ後にやみが続けば、1 つにまとめて書く`() {
    val night = DAY.plusDays(1)
    val marks =
      listOf(
        RainMark(at(14), RainMarkKind.START),
        RainMark(at(16), RainMarkKind.STOP),
        RainMark(at(1, date = night), RainMarkKind.START, snow = true),
        RainMark(at(3, date = night), RainMarkKind.STOP, snow = true),
      )
    assertEquals("14時ごろ 雨（16時ごろまで） · 25時ごろ 雪（27時ごろまで）", markLines(marks))
    val mixed = listOf(RainMark(at(14), RainMarkKind.START), RainMark(at(16), RainMarkKind.STOP, snow = true))
    assertEquals("14時ごろ 雨と雪（16時ごろまで）", markLines(mixed))
    assertEquals("14時ごろ 雨と雪（16時ごろまで）", markLines(listOf(RainMark(at(14), RainMarkKind.SPAN, untilMs = at(16), untilSnow = true))))
  }

  @Test
  fun `間にほかの点が入るか、片方しかなければ、降り出す・やむで書く`() {
    val marks =
      listOf(
        RainMark(at(6), RainMarkKind.START),
        SleepMark(at(7, 10), SleepMarkKind.WAKE),
        RainMark(at(10), RainMarkKind.STOP, snow = true),
      )
    assertEquals("6時ごろ 雨が降り出す · 7:10 起床 · 10時ごろ 雪がやむ", markLines(marks))
  }

  @Test
  fun `夏時間の戻りで同じ時が 2 回来ても、1 時間の雨を「〜時ごろまで」にしない`() {
    // ニューヨークの 2026 年 11 月 1 日は、1 時台が 2 回来る。1 回目の 1 時台は値がなく、2 回目の 1 時の値（1 回目の 1 時台の天気）が雨
    val zone = java.time.ZoneId.of("America/New_York")
    val date = java.time.LocalDate.of(2026, 10, 31)
    val firstOne =
      java.time.ZonedDateTime
        .of(2026, 11, 1, 1, 0, 0, 0, zone)
        .toInstant()
        .toEpochMilli()
    val secondOne = firstOne + 3_600_000L
    val spot = WeatherSpot.of(40.7, -74.0)
    val traces = listOf(Stay(DayClock.startOf(date, zone), DayClock.endOf(date, zone), spot.latitude, spot.longitude, emptyList()))
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    val hours =
      (start until end step 3_600_000L)
        .filter { it != firstOne }
        .map { HourWeather(it, 10.0, if (it == secondOne) RAIN else SUNNY) }
    val marks = RainMarks.of(date, zone, traces, mapOf(spot.key to SpotWeather(spot, null, hours)))
    assertEquals(listOf(RainMark(firstOne, RainMarkKind.SEEN, untilMs = secondOne)), marks)
    assertEquals("25時ごろ 雨が降っていた", markLines(marks, date, zone))
  }

  private companion object {
    const val SUNNY = 1
    const val RAIN = 61
    const val SNOW = 71
  }
}
