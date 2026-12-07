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
 * 各時刻の天気は、その時刻にいた地点（[Traces.spotAt]）にいちばん近い、天気を引いた地点のものを使う。
 * [MAX_SPOT_M] より近くに天気を引いた地点がなければ、その時刻の天気は分からないとする。
 *
 * 短い晴れ間で降り始めとやみが何度も並ばないよう、[MAX_BREAK_HOURS] 時間以下の晴れ間は雨の続きとみなす。
 * そのため、やみは晴れ間が [MAX_BREAK_HOURS] 時間を超えて続いたと分かってから出す。
 * 降り始めは、その前に降っていなかったと分かっているときだけ出す。
 * 天気の分からない時刻をまたいだ先では、降り始めもやみも出さない。
 */
object RainMarks {
  /** これ以下の晴れ間は、雨の続きとみなす。 */
  const val MAX_BREAK_HOURS = 2

  /** その時刻にいた地点から、天気を引いた地点までの距離の上限。 */
  const val MAX_SPOT_M = 5_000.0

  private const val HOUR_MS = 3_600_000L

  private enum class Sky { DRY, RAIN, SNOW, UNKNOWN }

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
        .filter { it in start until end && it <= nowMs }
        .distinct()
        .sorted()
    val skies = times.map { skyAt(it, traces, weathers.values) }
    return runs(times.zip(skies)).flatMap(::marksOf)
  }

  /** 天気の分かる時刻が 1 時間おきに続いたところ。天気の分からない時刻と、値の抜けた時刻で区切る。 */
  private fun runs(hours: List<Pair<Long, Sky>>): List<List<Pair<Long, Sky>>> {
    val runs = mutableListOf<MutableList<Pair<Long, Sky>>>()
    var current = mutableListOf<Pair<Long, Sky>>()
    for (hour in hours) {
      val skipped = current.isNotEmpty() && hour.first - current.last().first > HOUR_MS
      if (hour.second == Sky.UNKNOWN || skipped) {
        if (current.isNotEmpty()) runs += current
        current = mutableListOf()
      }
      if (hour.second != Sky.UNKNOWN) current += hour
    }
    if (current.isNotEmpty()) runs += current
    return runs
  }

  /** 天気の分かる時刻の続き 1 つの中の、降り始めとやみ。 */
  private fun marksOf(run: List<Pair<Long, Sky>>): List<RainMark> {
    val wet = run.indices.filter { run[it].second != Sky.DRY }
    if (wet.isEmpty()) return emptyList()
    // 雨の時刻を、晴れ間が MAX_BREAK_HOURS 以下ならつないで、ひと続きの雨にする
    val spells = mutableListOf(wet.first()..wet.first())
    for (i in wet.drop(1)) {
      val last = spells.last()
      if (i - last.last - 1 <= MAX_BREAK_HOURS) spells[spells.lastIndex] = last.first..i else spells += i..i
    }
    return spells.flatMap { spell ->
      listOfNotNull(
        // 続きの頭から降っていたら、いつ降り始めたかは分からない
        if (spell.first > 0) RainMark(run[spell.first].first, RainMarkKind.START, run[spell.first].second == Sky.SNOW) else null,
        // 晴れ間が MAX_BREAK_HOURS を超えて続いたと分かるまでは、また降り出すかもしれない
        if (run.size - spell.last - 1 > MAX_BREAK_HOURS) RainMark(run[spell.last + 1].first, RainMarkKind.STOP, run[spell.last].second == Sky.SNOW) else null,
      )
    }
  }

  private fun skyAt(
    timeMs: Long,
    traces: List<Trace>,
    weathers: Collection<SpotWeather>,
  ): Sky {
    val spot = Traces.spotAt(traces, timeMs) ?: return Sky.UNKNOWN
    val nearest =
      weathers
        .map { it to Geo.distanceM(spot.latitude, spot.longitude, it.spot.latitude, it.spot.longitude) }
        .filter { it.second <= MAX_SPOT_M }
        .minByOrNull { it.second }
        ?.first ?: return Sky.UNKNOWN
    val hour = Weathers.at(nearest.hours, timeMs) ?: return Sky.UNKNOWN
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
