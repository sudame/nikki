package net.sudame.nikki.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** 天気を問う地点。座標を小数 2 桁（約 1km）に丸め、細かい位置を外へ送らない。 */
data class WeatherSpot(
  val latitude: Double,
  val longitude: Double,
) {
  /** 「35.68,139.76」。保存の鍵と、問い合わせに送る値に使う。 */
  val key: String get() = "${text(latitude)},${text(longitude)}"

  companion object {
    fun of(
      latitude: Double,
      longitude: Double,
    ): WeatherSpot = WeatherSpot(round(latitude), round(longitude))

    // 浮動小数のまま丸めると 35.125 が 35.12 になることがあるので、10 進で丸める
    private fun round(value: Double): Double = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun text(value: Double): String = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()
  }
}

/** ある時刻の天気。[code] は WMO の天気の番号。 */
data class HourWeather(
  val timeMs: Long,
  val temperatureC: Double,
  val code: Int,
)

/** 暦の 1 日の天気（その日でいちばん荒れた天気）と、最高・最低気温。 */
data class DayWeather(
  val code: Int,
  val maxC: Double,
  val minC: Double,
)

/** 1 地点の 1 日分の天気。[hours] は 4 時区切りの日の範囲のもの。 */
data class SpotWeather(
  val spot: WeatherSpot,
  val day: DayWeather?,
  val hours: List<HourWeather>,
)

/** 天気を問う先。 */
enum class WeatherApi {
  /** 予報の API の、過ぎた日の値。最近の日に使う。 */
  FORECAST,

  /** 過去の天気の API。再解析の値は数日遅れて入るので、最近の日には使わない。 */
  ARCHIVE,
}

object Weathers {
  /** 1 日に天気を問う地点の数の上限。1 回の問い合わせにまとめて送る。 */
  const val MAX_SPOTS = 8

  /** この日数より最近の日は予報の API に問う。過去の天気の API の再解析は 5 日ほど遅れて入る。 */
  private const val RECENT_DAYS = 7L

  /** Open-Meteo の過去の天気が始まる年。 */
  private const val FIRST_YEAR = 1940

  /** 時刻の天気を使ってよい、滞在の始まりからのずれ。 */
  private const val NEAREST_MS = 30 * 60_000L

  private const val HOUR_MS = 3_600_000L

  /** どの API に問うか。まだ来ていない日と、記録のない昔の日は null で、問わない。 */
  fun apiFor(
    date: LocalDate,
    today: LocalDate,
  ): WeatherApi? =
    when {
      date.isAfter(today) || date.year < FIRST_YEAR -> null
      date.isBefore(today.minusDays(RECENT_DAYS)) -> WeatherApi.ARCHIVE
      else -> WeatherApi.FORECAST
    }

  /**
   * 端末に保存してよいか。保存した日は、もう問い合わせない。
   * 保存するのは、過去の天気の API（[api]）から取った確定した値で、1 日分がそろったものだけ。
   * 予報の API の過ぎた日の値は、あとで過去の天気の API の再解析の値と食い違うので、過ぎた日でも保存しない。
   */
  fun storable(
    date: LocalDate,
    today: LocalDate,
    zone: ZoneId,
    weather: SpotWeather,
    api: WeatherApi,
  ): Boolean {
    if (api != WeatherApi.ARCHIVE || apiFor(date, today) != WeatherApi.ARCHIVE) return false
    // 4 時から翌 4 時までの時刻の数。夏時間の変わる日は 23 か 25 になる
    val hoursOfDay = (DayClock.endOf(date, zone) - DayClock.startOf(date, zone)) / HOUR_MS
    return weather.day != null && weather.hours.size >= hoursOfDay
  }

  /**
   * 天気を問う地点。滞在の中心を丸め、同じ地点はまとめて、いた時間の合計の長い順に並べる。
   * 見出しの天気に使う地点（[mainStay] の地点）は、数を絞っても落ちないよう先頭に置く。
   */
  fun spots(stays: List<Stay>): List<WeatherSpot> {
    val main = mainStay(stays)?.let { WeatherSpot.of(it.latitude, it.longitude) } ?: return emptyList()
    val byTime =
      stays
        .groupBy { WeatherSpot.of(it.latitude, it.longitude) }
        .entries
        .sortedByDescending { (_, group) -> group.sumOf { it.endMs - it.startMs } }
        .map { it.key }
    return (listOf(main) + (byTime - main)).take(MAX_SPOTS)
  }

  /** いちばん長くいた滞在。見出しの天気と日の出・日の入りの地点に使う。 */
  fun mainStay(stays: List<Stay>): Stay? = stays.maxByOrNull { it.endMs - it.startMs }

  /** 滞在ごとの、始まりの時刻の天気。鍵は滞在の始まりの時刻。[weathers] の鍵は [WeatherSpot.key]。 */
  fun forStays(
    stays: List<Stay>,
    weathers: Map<String, SpotWeather>,
  ): Map<Long, HourWeather> =
    stays
      .mapNotNull { stay ->
        val hours = weathers[WeatherSpot.of(stay.latitude, stay.longitude).key]?.hours ?: return@mapNotNull null
        at(hours, stay.startMs)?.let { stay.startMs to it }
      }.toMap()

  /** 見出しに出す天気。いちばん長くいた滞在の地点のもの。 */
  fun dayOf(
    stays: List<Stay>,
    weathers: Map<String, SpotWeather>,
  ): DayWeather? {
    val main = mainStay(stays) ?: return null
    return weathers[WeatherSpot.of(main.latitude, main.longitude).key]?.day
  }

  /** [timeMs] にいちばん近い時刻の天気。30 分より離れていれば null。 */
  fun at(
    hours: List<HourWeather>,
    timeMs: Long,
  ): HourWeather? = hours.minByOrNull { abs(it.timeMs - timeMs) }?.takeIf { abs(it.timeMs - timeMs) <= NEAREST_MS }

  /** WMO の天気の番号を、短い日本語にする。知らない番号は null。 */
  fun label(code: Int): String? =
    when (code) {
      0 -> "快晴"
      1, 2 -> "晴れ"
      3 -> "くもり"
      45, 48 -> "霧"
      51, 53, 55, 56, 57 -> "霧雨"
      61 -> "小雨"
      63 -> "雨"
      65 -> "大雨"
      66, 67 -> "着氷性の雨"
      71 -> "小雪"
      73 -> "雪"
      75 -> "大雪"
      77 -> "霧雪"
      80, 81 -> "にわか雨"
      82 -> "激しいにわか雨"
      85 -> "にわか雪"
      86 -> "激しいにわか雪"
      95 -> "雷雨"
      96, 99 -> "ひょうを伴う雷雨"
      97 -> "激しい雷雨"
      else -> null
    }

  /** 「18℃」。整数に丸め、「-0℃」とは書かない。 */
  fun temperature(celsius: Double): String {
    val rounded = celsius.roundToInt()
    return "${if (rounded == 0) 0 else rounded}℃"
  }

  /** 見出しに出す「晴れ 最高18℃ 最低9℃」。 */
  fun dayText(day: DayWeather): String = listOfNotNull(label(day.code), "最高${temperature(day.maxC)}", "最低${temperature(day.minC)}").joinToString(" ")

  /** 滞在の行に出す「雨 12℃」。 */
  fun hourText(hour: HourWeather): String = listOfNotNull(label(hour.code), temperature(hour.temperatureC)).joinToString(" ")
}
