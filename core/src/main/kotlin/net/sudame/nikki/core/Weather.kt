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

/**
 * 1 日の天気と、最高・最低気温。Open-Meteo の 1 日の値は暦の 1 日でいちばん荒れた天気なので、見出しでは [Weathers.dayOf] が [code] をその日の主な天気に替える。
 */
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

  /** その時刻にいた地点から、天気を引いた地点までの距離の上限。 */
  const val MAX_SPOT_M = 5_000.0

  /** 見出しの天気を数える昼の始まりと終わりの時。この間の 1 時間ずつを数える。 */
  const val DAY_FROM_HOUR = 6
  const val DAY_UNTIL_HOUR = 22

  /** 時刻の天気を使ってよい、毎時の値の時刻からのずれ。 */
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

  /**
   * 見出しに出す天気。最高・最低気温は、いちばん長くいた滞在の地点の 1 日の値を使う。
   * 天気は、昼（[DAY_FROM_HOUR] 時から [DAY_UNTIL_HOUR] 時）の毎時の値をいた地点で引き（[hourAt]）、いちばん多かった天気にする。
   * 1 時間ずつ数えるので、昼にいた時間の長さで重みを付けた多数決になる。夜を数えると、昼じゅう降った日が夜の晴れに負けるため、夜は数えない。
   * 晴れ・くもり・霧・降水（雨と雪）の種類で数え、多かった種類の中でいちばん多い番号を使う。
   * 種類の数が並べば荒れた方（晴れ、くもり、霧、降水の順に荒れている）にし、種類の中で数が並べば番号の大きい方にする。
   * 短い雨は見出しに出ず、タイムラインの雨の点（[RainMarks]）で分かる。
   * [nowMs] より後の時刻は、引いてある毎時の予報を、いまいる地点の値として数える。きょうの朝に晴れていて、そのあと一日じゅう降る日を、晴れにしないためである。
   * いまいる地点の近くに天気がなければ（電車の中など）、最後の滞在の地点の予報で数える。
   * 毎時の値が 1 つも引けなければ、1 日の値の天気を使う。
   */
  fun dayOf(
    date: LocalDate,
    zone: ZoneId,
    traces: List<Trace>,
    weathers: Map<String, SpotWeather>,
    nowMs: Long,
  ): DayWeather? {
    val main = mainStay(traces.filterIsInstance<Stay>()) ?: return null
    val day = weathers[WeatherSpot.of(main.latitude, main.longitude).key]?.day ?: return null
    val lastStay = traces.lastOrNull { it is Stay }
    val from =
      date
        .atTime(DAY_FROM_HOUR, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    val until =
      date
        .atTime(DAY_UNTIL_HOUR, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    val codes =
      hourTimes(date, zone, weathers.values, Long.MAX_VALUE)
        .filter { it - HOUR_MS >= from && it <= until }
        .mapNotNull { endMs ->
          if (endMs - HOUR_MS / 2 <= nowMs) {
            hourAt(endMs, traces, weathers.values)
          } else {
            // 電車の中などで、いまの地点の近くに天気がなければ、最後の滞在の地点の予報で数える
            hourAt(endMs, traces, weathers.values, spotMs = nowMs)
              ?: lastStay?.let { hourAt(endMs, traces, weathers.values, spotMs = it.endMs) }
          }?.code
        }
    return day.copy(code = mainCode(codes) ?: day.code)
  }

  /** [date] の窓（4 時から翌 4 時）の、毎時の値の時刻。時刻の順に並べる。[nowMs] より後の時刻は入れない。 */
  fun hourTimes(
    date: LocalDate,
    zone: ZoneId,
    weathers: Collection<SpotWeather>,
    nowMs: Long,
  ): List<Long> {
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    return weathers
      .flatMap { weather -> weather.hours.map { it.timeMs } }
      .filter { it in start..end && it <= nowMs }
      .distinct()
      .sorted()
  }

  /**
   * [endMs] までの 1 時間の天気。地点は、その 1 時間の真ん中にいた地点（[Traces.spotAt]）にいちばん近い、天気を引いた地点。
   * [MAX_SPOT_M] より近くに天気を引いた地点がなければ null。[traces] は時刻順の足どり。
   * [spotMs] を渡すと、その時刻にいた地点で引く。
   */
  fun hourAt(
    endMs: Long,
    traces: List<Trace>,
    weathers: Collection<SpotWeather>,
    spotMs: Long = endMs - HOUR_MS / 2,
  ): HourWeather? {
    val spot = Traces.spotAt(traces, spotMs) ?: return null
    val nearest =
      weathers
        .map { it to Geo.distanceM(spot.latitude, spot.longitude, it.spot.latitude, it.spot.longitude) }
        .filter { it.second <= MAX_SPOT_M }
        .minByOrNull { it.second }
        ?.first ?: return null
    return at(nearest.hours, endMs)
  }

  /** 見出しの天気を数える種類。数が並んだときは後ろ（荒れた方）を選ぶ。降水は [RainMarks] と同じく、雨と雪を 1 つに数える。 */
  private enum class Kind { CLEAR, CLOUDY, FOG, PRECIPITATION }

  private fun kindOf(code: Int): Kind? =
    when (code) {
      0, 1, 2 -> Kind.CLEAR
      3 -> Kind.CLOUDY
      45, 48 -> Kind.FOG
      in 51..67, in 71..77, in 80..86, in 95..99 -> Kind.PRECIPITATION
      else -> null
    }

  /** 毎時の番号のうち、いちばん多かった種類の中でいちばん多い番号。種類の中で数が並べば大きい番号。知らない番号は数えない。 */
  private fun mainCode(codes: List<Int>): Int? {
    val known = codes.mapNotNull { code -> kindOf(code)?.let { code to it } }
    val kind =
      known
        .groupingBy { it.second }
        .eachCount()
        .entries
        .maxWithOrNull(compareBy({ it.value }, { it.key }))
        ?.key ?: return null
    return known
      .filter { it.second == kind }
      .groupingBy { it.first }
      .eachCount()
      .entries
      .maxWith(compareBy({ it.value }, { it.key }))
      .key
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
}
