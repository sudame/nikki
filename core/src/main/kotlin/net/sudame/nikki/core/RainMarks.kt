package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId

enum class RainMarkKind {
  START,
  STOP,
}

/** 雨の降り始めか、雨がやんだ時刻。点のできごと。[snow] は雨でなく雪のとき。 */
data class RainMark(
  override val timeMs: Long,
  val kind: RainMarkKind,
  val snow: Boolean = false,
) : TimeMark

/**
 * 1 日の窓（4 時から翌 4 時）の、雨の降り始めとやんだ時刻を、毎時の天気から求める。
 * 晴れ・くもりの移り変わりは出さない。
 *
 * Open-Meteo の毎時の天気の番号は、降水についてはその時刻までの 1 時間を表す。14 時の雨の番号は 13〜14 時に降った雨である。
 * そのため、雨の番号が最初に付いた時刻の 1 時間前を降り始め、雨の番号が最後に付いた時刻をやみとする。
 * 地点は、その 1 時間の真ん中にいた地点（[Traces.spotAt]）にいちばん近い、天気を引いた地点のものを使う。
 * [MAX_SPOT_M] より近くに天気を引いた地点がなければ、その 1 時間の天気は分からないとする。
 *
 * 短い晴れ間で降り始めとやみが何度も並ばないよう、[MAX_BREAK_HOURS] 時間以下の晴れ間は雨の続きとみなす。
 * 晴れ間に天気の分からない時間が混じっていても、長さが [MAX_BREAK_HOURS] 時間以下ならつなぐ。
 * 降り始めは、その直前の 1 時間に降っていなかったと分かっているときだけ出す。
 * やみは、そのあと晴れが [MAX_BREAK_HOURS] 時間を超えて続いたと分かってから出す。
 * 天気の分からない時間の直後から始まった雨は、いつ降り始めたかもいつから降っていたかも分からないので、降り始めもやみも出さない。
 * 降り始めを出してやみを出せなかった雨のあとは、晴れが [MAX_BREAK_HOURS] 時間を超えて続いたと分かるまで、次の雨の降り始めも出さない。
 * 前の雨がまだ続いていたかもしれず、やみをはさまずに降り始めが 2 回並ぶためである。そう分かれば、前の雨はやんだものとして、あとの雨は普通に出す。
 */
object RainMarks {
  /** これ以下の晴れ間は、雨の続きとみなす。 */
  const val MAX_BREAK_HOURS = 2

  /** その時刻にいた地点から、天気を引いた地点までの距離の上限。 */
  const val MAX_SPOT_M = 5_000.0

  private const val HOUR_MS = 3_600_000L

  private enum class Sky { DRY, RAIN, SNOW, UNKNOWN }

  /** その時刻までの 1 時間の天気。 */
  private class Hour(
    val endMs: Long,
    val sky: Sky,
  ) {
    val wet: Boolean get() = sky == Sky.RAIN || sky == Sky.SNOW
  }

  /**
   * [date] の窓の雨の降り始めとやみを、時刻の順に返す。[traces] は時刻順の足どり、[weathers] の鍵は [WeatherSpot.key]。
   * [nowMs] より後の時刻の天気は予報の値なので使わない。
   */
  fun of(
    date: LocalDate,
    zone: ZoneId,
    traces: List<Trace>,
    weathers: Map<String, SpotWeather>,
    nowMs: Long = Long.MAX_VALUE,
  ): List<RainMark> {
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    val times =
      weathers.values
        .flatMap { weather -> weather.hours.map { it.timeMs } }
        .filter { it in start..end && it <= nowMs }
        .distinct()
        .sorted()
    val hours = fill(times.map { Hour(it, skyAt(it, traces, weathers.values)) })
    return marksOf(hours).filter { it.timeMs in start until end }
  }

  /** 値の抜けた時刻を、天気の分からない 1 時間で埋める。 */
  private fun fill(hours: List<Hour>): List<Hour> {
    val filled = mutableListOf<Hour>()
    for (hour in hours) {
      val last = filled.lastOrNull()
      if (last != null) {
        var at = last.endMs + HOUR_MS
        while (at < hour.endMs) {
          filled += Hour(at, Sky.UNKNOWN)
          at += HOUR_MS
        }
      }
      filled += hour
    }
    return filled
  }

  private fun marksOf(hours: List<Hour>): List<RainMark> {
    val wet = hours.indices.filter { hours[it].wet }
    if (wet.isEmpty()) return emptyList()
    // 雨の 1 時間を、あいだが MAX_BREAK_HOURS 以下ならつないで、ひと続きの雨にする
    val spells = mutableListOf(wet.first()..wet.first())
    for (i in wet.drop(1)) {
      val last = spells.last()
      if (i - last.last - 1 <= MAX_BREAK_HOURS) spells[spells.lastIndex] = last.first..i else spells += i..i
    }
    val marks = mutableListOf<RainMark>()
    // 前の雨の降り始めを出して、やみを出せなかったか。そのあとの雨の降り始めを出すと、やみをはさまずに降り始めが 2 回並ぶ
    var open = false
    var previousLast = -1
    for (spell in spells) {
      // 前の雨のあとに、晴れが MAX_BREAK_HOURS を超えて続いたと分かれば、前の雨はどこかでやんでいる。やみの時刻は分からないので出さない
      if (open && dryLongEnough(hours.subList(previousLast + 1, spell.first))) open = false
      previousLast = spell.last
      val before = hours.getOrNull(spell.first - 1)
      // 直前の 1 時間に降っていなかったと分かれば、降り始めが分かる
      val started = before?.sky == Sky.DRY && !open
      // 窓の頭から降っていたなら、やみだけは出せる。分からない時間の直後から始まった雨は、やみも出さない
      val known = started || spell.first == 0
      val after = hours.subList(spell.last + 1, hours.size)
      val stopped = known && after.size > MAX_BREAK_HOURS && after.take(MAX_BREAK_HOURS + 1).all { it.sky == Sky.DRY }
      if (started) marks += RainMark(hours[spell.first].endMs - HOUR_MS, RainMarkKind.START, hours[spell.first].sky == Sky.SNOW)
      if (stopped) marks += RainMark(hours[spell.last].endMs, RainMarkKind.STOP, hours[spell.last].sky == Sky.SNOW)
      open = (started || open) && !stopped
    }
    return marks
  }

  /** 晴れと分かっている 1 時間が、MAX_BREAK_HOURS を超えて続いたところがあるか。 */
  private fun dryLongEnough(hours: List<Hour>): Boolean {
    var run = 0
    for (hour in hours) {
      run = if (hour.sky == Sky.DRY) run + 1 else 0
      if (run > MAX_BREAK_HOURS) return true
    }
    return false
  }

  /** [endMs] までの 1 時間の天気。地点は、その 1 時間の真ん中にいた地点で決める。 */
  private fun skyAt(
    endMs: Long,
    traces: List<Trace>,
    weathers: Collection<SpotWeather>,
  ): Sky {
    val spot = Traces.spotAt(traces, endMs - HOUR_MS / 2) ?: return Sky.UNKNOWN
    val nearest =
      weathers
        .map { it to Geo.distanceM(spot.latitude, spot.longitude, it.spot.latitude, it.spot.longitude) }
        .filter { it.second <= MAX_SPOT_M }
        .minByOrNull { it.second }
        ?.first ?: return Sky.UNKNOWN
    val hour = Weathers.at(nearest.hours, endMs) ?: return Sky.UNKNOWN
    return skyOf(hour.code)
  }

  /** WMO の天気の番号を、雨・雪・降っていないに分ける。霧雨・にわか雨・雷雨は雨に入れる。 */
  private fun skyOf(code: Int): Sky =
    when (code) {
      in 51..67, in 80..82, in 95..99 -> Sky.RAIN
      in 71..77, 85, 86 -> Sky.SNOW
      else -> Sky.DRY
    }
}
