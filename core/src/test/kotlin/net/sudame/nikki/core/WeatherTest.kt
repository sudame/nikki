package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {
  @Test
  fun `座標を小数 2 桁に丸める`() {
    val spot = WeatherSpot.of(35.12345, 139.98765)
    assertEquals(35.12, spot.latitude, 0.0)
    assertEquals(139.99, spot.longitude, 0.0)
    assertEquals("35.12,139.99", spot.key)
    // 0.005 ちょうどは切り上げる。浮動小数の誤差で切り捨てない
    assertEquals("35.13,139.01", WeatherSpot.of(35.125, 139.005).key)
    assertEquals("-33.87,-151.21", WeatherSpot.of(-33.8650, -151.2094).key)
    assertEquals("35.00,139.00", WeatherSpot.of(35.0, 139.0).key)
  }

  @Test
  fun `天気の番号を日本語にする`() {
    assertEquals("快晴", Weathers.label(0))
    assertEquals("晴れ", Weathers.label(1))
    assertEquals("晴れ", Weathers.label(2))
    assertEquals("くもり", Weathers.label(3))
    assertEquals("霧", Weathers.label(45))
    assertEquals("霧", Weathers.label(48))
    assertEquals("霧雨", Weathers.label(51))
    assertEquals("霧雨", Weathers.label(57))
    assertEquals("小雨", Weathers.label(61))
    assertEquals("雨", Weathers.label(63))
    assertEquals("大雨", Weathers.label(65))
    assertEquals("着氷性の雨", Weathers.label(66))
    assertEquals("小雪", Weathers.label(71))
    assertEquals("雪", Weathers.label(73))
    assertEquals("大雪", Weathers.label(75))
    assertEquals("霧雪", Weathers.label(77))
    assertEquals("にわか雨", Weathers.label(80))
    assertEquals("にわか雨", Weathers.label(81))
    assertEquals("激しいにわか雨", Weathers.label(82))
    assertEquals("にわか雪", Weathers.label(85))
    assertEquals("激しいにわか雪", Weathers.label(86))
    assertEquals("雷雨", Weathers.label(95))
    assertEquals("ひょうを伴う雷雨", Weathers.label(96))
    assertEquals("激しい雷雨", Weathers.label(97))
    assertEquals("ひょうを伴う雷雨", Weathers.label(99))
    assertNull(Weathers.label(4))
    assertNull(Weathers.label(-1))
  }

  @Test
  fun `気温は整数に丸め、マイナスのゼロは書かない`() {
    assertEquals("18℃", Weathers.temperature(17.5))
    assertEquals("-3℃", Weathers.temperature(-2.6))
    assertEquals("0℃", Weathers.temperature(-0.4))
  }

  @Test
  fun `見出しに出す書き方`() {
    assertEquals("晴れ 最高18℃ 最低9℃", Weathers.dayText(DayWeather(1, 17.8, 9.2)))
    // 知らない番号なら、気温だけを出す
    assertEquals("最高18℃ 最低9℃", Weathers.dayText(DayWeather(4, 17.8, 9.2)))
  }

  @Test
  fun `いちばん近い時刻の天気を使う`() {
    val hours = listOf(HourWeather(at(9), 10.0, 1), HourWeather(at(10), 12.0, 3), HourWeather(at(11), 13.0, 61))
    assertEquals(12.0, Weathers.at(hours, at(10, 20))!!.temperatureC, 0.0)
    assertEquals(13.0, Weathers.at(hours, at(10, 31))!!.temperatureC, 0.0)
    // 30 分より離れた時刻しかなければ出さない
    assertNull(Weathers.at(hours, at(12, 31)))
    assertNull(Weathers.at(emptyList(), at(10)))
  }

  @Test
  fun `最近の日は予報の API、それより前は過去の API に問う`() {
    assertEquals(WeatherApi.FORECAST, Weathers.apiFor(DAY, DAY))
    assertEquals(WeatherApi.FORECAST, Weathers.apiFor(DAY.minusDays(7), DAY))
    assertEquals(WeatherApi.ARCHIVE, Weathers.apiFor(DAY.minusDays(8), DAY))
    assertEquals(WeatherApi.ARCHIVE, Weathers.apiFor(DAY.minusYears(5), DAY))
    assertNull(Weathers.apiFor(DAY.plusDays(1), DAY))
    // Open-Meteo の過去の記録は 1940 年から
    assertNull(Weathers.apiFor(java.time.LocalDate.of(1939, 12, 31), DAY))
  }

  @Test
  fun `過去の天気の API から取った、そろった天気だけを保存する`() {
    val full = SpotWeather(WeatherSpot.of(35.0, 139.0), DayWeather(1, 10.0, 2.0), (0 until 24).map { HourWeather(at(4) + it * 3_600_000L, 5.0, 1) })
    val old = DAY.minusDays(8)
    assertTrue(Weathers.storable(old, DAY, TOKYO, full, WeatherApi.ARCHIVE))
    assertTrue(Weathers.storable(DAY.minusYears(5), DAY, TOKYO, full, WeatherApi.ARCHIVE))
    assertFalse(Weathers.storable(old, DAY, TOKYO, full.copy(day = null), WeatherApi.ARCHIVE))
    assertFalse(Weathers.storable(old, DAY, TOKYO, full.copy(hours = full.hours.drop(1)), WeatherApi.ARCHIVE))
  }

  @Test
  fun `予報の API から取った天気は、過ぎた日でも保存しない`() {
    val full = SpotWeather(WeatherSpot.of(35.0, 139.0), DayWeather(1, 10.0, 2.0), (0 until 24).map { HourWeather(at(4) + it * 3_600_000L, 5.0, 1) })
    // 予報の API の過去の値は、あとで過去の天気の API の再解析の値と食い違う
    for (daysAgo in 0L..7L) {
      assertFalse(Weathers.storable(DAY.minusDays(daysAgo), DAY, TOKYO, full, WeatherApi.FORECAST))
    }
    assertFalse(Weathers.storable(DAY.minusDays(30), DAY, TOKYO, full, WeatherApi.FORECAST))
    // 過去の天気の API の値でも、再解析がまだ入っていない最近の日は保存しない
    for (daysAgo in 0L..7L) {
      assertFalse(Weathers.storable(DAY.minusDays(daysAgo), DAY, TOKYO, full, WeatherApi.ARCHIVE))
    }
  }

  @Test
  fun `夏時間に入る日は 23 時間分でそろったとみなす`() {
    val zone = java.time.ZoneId.of("Europe/Berlin")
    // 2026 年 3 月 29 日の 2 時に夏時間に入るので、4 時区切りでは 28 日が 23 時間になる
    val date = java.time.LocalDate.of(2026, 3, 28)
    val start = DayClock.startOf(date, zone)
    val hours = (0 until 23).map { HourWeather(start + it * 3_600_000L, 5.0, 1) }
    val weather = SpotWeather(WeatherSpot.of(52.0, 13.0), DayWeather(1, 10.0, 2.0), hours)
    assertTrue(Weathers.storable(date, date.plusDays(10), zone, weather, WeatherApi.ARCHIVE))
    assertFalse(Weathers.storable(date, date.plusDays(10), zone, weather.copy(hours = hours.drop(1)), WeatherApi.ARCHIVE))
  }

  @Test
  fun `滞在の地点を、いた時間の長い順に重ねずに並べる`() {
    val stays =
      listOf(
        Stay(at(7), at(8), 35.001, 139.001, emptyList()),
        Stay(at(9), at(17), 35.201, 139.201, emptyList()),
        Stay(at(18), at(23), 35.002, 139.002, emptyList()),
      )
    val spots = Weathers.spots(stays)
    assertEquals(listOf("35.20,139.20", "35.00,139.00"), spots.map { it.key })
    assertTrue(Weathers.spots(emptyList()).isEmpty())
    val many = (0 until 20).map { Stay(at(5) + it * MINUTE * 30, at(5) + it * MINUTE * 30 + MINUTE * 20, 35.0 + it * 0.1, 139.0, emptyList()) }
    assertEquals(Weathers.MAX_SPOTS, Weathers.spots(many).size)
  }

  @Test
  fun `見出しに使う地点は、合計の時間が短くても先頭に置く`() {
    // 自宅に 2 回で合わせて 12 時間、職場に 1 回で 9 時間。見出しは 1 回でいちばん長い職場の天気を出す
    val home = 35.001 to 139.001
    val office = 35.201 to 139.201
    val stays =
      listOf(
        Stay(at(4), at(8), home.first, home.second, emptyList()),
        Stay(at(9), at(18), office.first, office.second, emptyList()),
        Stay(at(20), at(4, date = DAY.plusDays(1)), home.first, home.second, emptyList()),
      )
    assertEquals(listOf("35.20,139.20", "35.00,139.00"), Weathers.spots(stays).map { it.key })
    // 地点が多くても、見出しの地点は落とさない
    val short = (0 until 20).map { Stay(at(5) + it * MINUTE * 30, at(5) + it * MINUTE * 30 + MINUTE * 20, 36.0 + it * 0.1, 139.0, emptyList()) }
    val long = Stay(at(16), at(23), 34.0, 135.0, emptyList())
    assertEquals("34.00,135.00", Weathers.spots(short + long).first().key)
  }

  @Test
  fun `いちばん長くいた滞在`() {
    val stays = listOf(Stay(at(7), at(8), 35.0, 139.0, emptyList()), Stay(at(9), at(17), 35.2, 139.2, emptyList()))
    assertEquals(35.2, Weathers.mainStay(stays)!!.latitude, 0.0)
    assertNull(Weathers.mainStay(emptyList()))
  }

  private val dayStart = DayClock.startOf(DAY, TOKYO)
  private val dayEnd = DayClock.endOf(DAY, TOKYO)
  private val home = WeatherSpot.of(35.0, 139.0)
  private val office = WeatherSpot.of(35.2, 139.2)

  /** 4 時から i 時間目の 1 時間の天気は、その終わりの時刻に置く。 */
  private fun hourEnd(i: Int) = dayStart + (i + 1) * 60 * MINUTE

  /** 1 時間ごとの番号を [codes] の順に並べた天気。1 日の値は小雨で、最高 15℃・最低 5℃。 */
  private fun spotWeather(
    spot: WeatherSpot,
    codes: List<Int>,
    day: DayWeather? = DayWeather(61, 15.0, 5.0),
  ) = SpotWeather(spot, day, codes.mapIndexed { i, code -> HourWeather(hourEnd(i), 10.0, code) })

  private fun stay(
    from: Long,
    to: Long,
    spot: WeatherSpot,
  ) = Stay(from, to, spot.latitude, spot.longitude, emptyList())

  private fun headline(
    traces: List<Trace>,
    vararg weathers: SpotWeather,
    nowMs: Long = Long.MAX_VALUE,
  ) = Weathers.dayOf(DAY, TOKYO, traces, weathers.associateBy { it.spot.key }, nowMs)

  private val allDayHome = listOf(stay(dayStart, dayEnd, home))

  /** 4 時から翌 4 時までの 24 時間分の番号。[spans] の時に始まる 1 時間はその番号、ほかは [other]。 */
  private fun codes(
    other: Int,
    vararg spans: Pair<IntRange, Int>,
  ): List<Int> = List(24) { i -> spans.firstOrNull { (hours, _) -> 4 + i in hours }?.second ?: other }

  @Test
  fun `朝だけ降った日は、見出しを晴れにして、雨はタイムラインの点に任せる`() {
    // 5〜8 時に小雨、あとは晴れ。1 日の値は、いちばん荒れた小雨
    val weather = spotWeather(home, codes(1, 5..7 to 61))
    assertEquals(DayWeather(1, 15.0, 5.0), headline(allDayHome, weather))
    assertEquals("晴れ 最高15℃ 最低5℃", Weathers.dayText(headline(allDayHome, weather)!!))
    val rain = RainMarks.of(DAY, TOKYO, allDayHome, mapOf(home.key to weather))
    assertEquals("5時ごろ 雨（8時ごろまで）", markLines(rain))
  }

  @Test
  fun `職場にいる昼じゅう降った日は、夜が晴れでも見出しを雨にする`() {
    // 職場にいる 9〜17 時はずっと雨。通勤の移動は経路の点がなく、天気が分からない。自宅は 1 日じゅう晴れ
    val traces =
      listOf(
        stay(dayStart, at(8), home),
        Move(at(8), at(9), emptyList()),
        stay(at(9), at(17), office),
        Move(at(17), at(18), emptyList()),
        stay(at(18), dayEnd, home),
      )
    val atHome = spotWeather(home, codes(1), DayWeather(1, 18.0, 9.0))
    val atOffice = spotWeather(office, codes(63), DayWeather(63, 14.0, 8.0))
    // 昼の 6〜22 時で、雨は 8 時間、晴れは 6 時間。夜も数えると晴れが 14 時間になり、晴れに負ける
    // 気温は、1 回でいちばん長くいた滞在（自宅の夜）の地点の 1 日の値
    assertEquals(DayWeather(63, 18.0, 9.0), headline(traces, atHome, atOffice))
  }

  @Test
  fun `いなかった地点の雨は数えない`() {
    val atHome = spotWeather(home, codes(1), DayWeather(1, 18.0, 9.0))
    val atOffice = spotWeather(office, codes(63), DayWeather(63, 14.0, 8.0))
    assertEquals(DayWeather(1, 18.0, 9.0), headline(allDayHome, atHome, atOffice))
    assertEquals(DayWeather(63, 14.0, 8.0), headline(listOf(stay(dayStart, dayEnd, office)), atHome, atOffice))
  }

  @Test
  fun `雨の長い日は、見出しも雨にする`() {
    // 昼の 16 時間のうち、小雨 6 時間と雨 4 時間で、晴れの 6 時間より多い。雨の中では小雨がいちばん多い
    val weather = spotWeather(home, codes(1, 6..11 to 61, 12..15 to 63), DayWeather(65, 12.0, 7.0))
    assertEquals(61, headline(allDayHome, weather)!!.code)
  }

  @Test
  fun `快晴と晴れはまとめて数え、くもりより多ければ晴れの側にする`() {
    // 昼は快晴 5 時間、晴れ 4 時間、くもり 7 時間。晴れの側の 9 時間の中では快晴がいちばん多い。夜のくもりは数えない
    val weather = spotWeather(home, codes(3, 6..10 to 0, 11..14 to 1))
    assertEquals(0, headline(allDayHome, weather)!!.code)
  }

  /** 昼の 6〜14 時が [first]、14〜22 時が [second] で、8 時間ずつ並ぶ。夜は [first] だが数えない。 */
  private fun tie(
    first: Int,
    second: Int,
  ) = headline(allDayHome, spotWeather(home, codes(first, 14..21 to second)))!!.code

  @Test
  fun `数が並べば荒れた方にする`() {
    // 晴れ・くもり・霧・降水の順に荒れている
    assertEquals(63, tie(1, 63))
    assertEquals(3, tie(1, 3))
    assertEquals(45, tie(3, 45))
    assertEquals(61, tie(45, 61))
    // 同じ種類の中で並べば、大きい番号にする
    assertEquals(2, tie(0, 2))
  }

  @Test
  fun `雨と雪は、降った時間としてまとめて数える`() {
    // 昼は小雨 5 時間と小雪 4 時間で、晴れの 7 時間より長く降っている
    val weather = spotWeather(home, codes(1, 6..10 to 61, 11..14 to 71))
    assertEquals(61, headline(allDayHome, weather)!!.code)
  }

  @Test
  fun `きょうのいまより後の時刻は、引いてある予報をいまいる地点の値として数える`() {
    // いまは 10 時 30 分。9 時までは自宅で晴れ、9 時から職場で、職場は 9 時からずっと雨の予報
    val traces = listOf(stay(dayStart, at(9), home), stay(at(9), at(10, 30), office))
    val atHome = spotWeather(home, codes(1), DayWeather(1, 18.0, 9.0))
    val atOffice = spotWeather(office, codes(1, 9..27 to 63), DayWeather(63, 14.0, 8.0))
    // 過ぎた時刻だけなら、晴れ 3 時間と雨 1 時間で晴れになる
    assertEquals(63, headline(traces, atHome, atOffice, nowMs = at(10, 30))!!.code)
  }

  @Test
  fun `電車の中で開いても、きょうの残りを最後の滞在の地点の予報で数える`() {
    // 自宅に 4〜7 時 30 分、そのあと電車。いまは 8 時 30 分で、最後の点（8 時 20 分）は自宅からも職場からも 5km より遠い
    val onTrain =
      listOf(7 to 40, 8 to 0, 8 to 20).mapIndexed { i, (hour, minute) ->
        LocationPoint(at(hour, minute), 35.05 + i * 0.03, 139.05 + i * 0.03, 10f)
      }
    val traces =
      listOf(
        stay(dayStart, at(7, 30), home),
        Move(at(7, 30), at(8, 20), onTrain),
        Gap(at(8, 20), at(8, 30), before = onTrain.last()),
      )
    // 自宅は 9 時から雨の予報。職場は 1 日じゅう晴れ
    val atHome = spotWeather(home, codes(1, 9..27 to 63), DayWeather(63, 14.0, 8.0))
    val atOffice = spotWeather(office, codes(1), DayWeather(1, 18.0, 9.0))
    // いまの地点だけで引くと、自宅にいた朝の 2 時間の晴れで決まってしまう
    assertEquals(63, headline(traces, atHome, atOffice, nowMs = at(8, 30))!!.code)
  }

  @Test
  fun `毎時の値が引けなければ、1 日の値の天気を使う`() {
    assertEquals(DayWeather(61, 15.0, 5.0), headline(allDayHome, spotWeather(home, emptyList())))
    // 知らない番号は数えない
    assertEquals(61, headline(allDayHome, spotWeather(home, List(24) { 4 }))!!.code)
    // 毎時の値のある地点から遠くにいた時刻も数えない
    val far = WeatherSpot.of(36.0, 140.0)
    val traces = listOf(stay(dayStart, dayEnd, far))
    assertEquals(61, headline(traces, spotWeather(home, List(24) { 1 }), spotWeather(far, emptyList()))!!.code)
  }

  @Test
  fun `1 日の値がなければ、見出しの天気を出さない`() {
    assertNull(headline(emptyList(), spotWeather(home, List(24) { 1 })))
    assertNull(headline(allDayHome, spotWeather(home, List(24) { 1 }, day = null)))
    assertNull(headline(allDayHome, spotWeather(office, List(24) { 1 })))
  }
}
