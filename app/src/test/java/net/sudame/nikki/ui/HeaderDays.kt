package net.sudame.nikki.ui

import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.DayTimeline
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.StayEntry
import net.sudame.nikki.core.SunTimes
import net.sudame.nikki.sources.PlaceName
import java.time.LocalDate

/**
 * 見出しの天気・まとめ・祝日・日の出と日の入りを見るための、架空の日。
 * 天気と気温は作りもので、どこかの実際の観測値ではない。
 */
object HeaderDays {
  private val zone = FakeDays.zone

  /** [FakeDays.normalDay] に、見出しの天気・日の出と日の入り・滞在ごとの天気を足した日。 */
  val weatherDay: DayState by lazy {
    val day = FakeDays.normalDay
    val stays = day.timeline!!.entries.filterIsInstance<StayEntry>()
    val codes = listOf(1, 3, 61, 61)
    val temperatures = listOf(9.4, 11.0, 12.3, 13.8)
    day.copy(
      weather = DayWeather(61, 14.6, 8.2),
      stayWeather = stays.mapIndexed { i, s -> s.startMs to HourWeather(s.startMs, temperatures[i], codes[i]) }.toMap(),
      sun = SunTimes.of(FakeDays.date, 35.0, 139.0, zone),
    )
  }

  /** 振替休日（2030 年 5 月 6 日）。滞在だけの短い日。 */
  val holidayDay: DayState by lazy { simpleDay(LocalDate.of(2030, 5, 6), DayWeather(0, 22.4, 12.9)) }

  /** 名前の長い一度きりの休日（1993 年 6 月 9 日）。見出しの行が折り返しても崩れないかを見る。 */
  val longHolidayDay: DayState by lazy { simpleDay(LocalDate.of(1993, 6, 9), DayWeather(63, 23.1, 18.6)) }

  /** [date] の [hour] 時 [minute] 分。4 時より前は翌日の夜中とする。 */
  private fun at(
    date: LocalDate,
    hour: Int,
    minute: Int = 0,
  ): Long = DayClock.startOf(date, zone) + ((hour - 4) * 60L + minute) * 60_000L

  private fun simpleDay(
    date: LocalDate,
    weather: DayWeather,
  ): DayState {
    val home = StayEntry(Stay(at(date, 4), at(date, 10), 35.0, 139.0, emptyList()), FakeDays.known("自宅"), 0, emptyList(), emptyList())
    val park = StayEntry(Stay(at(date, 11), at(date, 15, 30), 35.04, 139.03, emptyList()), null, 0, emptyList(), emptyList())
    val timeline =
      DayTimeline(
        date = date,
        startMs = DayClock.startOf(date, zone),
        endMs = DayClock.endOf(date, zone),
        totalSteps = 0,
        hourlySteps = List(24) { 0L },
        entries = listOf(home, park),
        loosePhotos = emptyList(),
        looseNotes = emptyList(),
      )
    return DayState(
      date = date,
      timeline = timeline,
      names = mapOf(park.startMs to PlaceName("川沿いの広場", fromGoogle = false)),
      dayNoteLoaded = true,
      weather = weather,
      stayWeather =
        mapOf(
          home.startMs to HourWeather(home.startMs, weather.minC, weather.code),
          park.startMs to HourWeather(park.startMs, weather.maxC, weather.code),
        ),
      sun = SunTimes.of(date, 35.0, 139.0, zone),
    )
  }
}
