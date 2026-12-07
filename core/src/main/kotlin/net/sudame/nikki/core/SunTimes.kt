package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

enum class SunMarkKind {
  SUNRISE,
  SUNSET,
}

/** 日の出か日の入り。点のできごと。 */
data class SunMark(
  override val timeMs: Long,
  val kind: SunMarkKind,
) : TimeMark

/**
 * 1 日の窓（4 時から翌 4 時）にある日の出と日の入りを、その時刻にいた地点で求める。
 * 地点は足どりから決める（[Traces.spotAt]）。時刻の前後で地点が変わる日は、その時刻を含む滞在か移動の地点を使う。
 */
object SunMarks {
  /** 地点を決め直す回数の上限。これまでに落ち着かなければ、その日の出（日の入り）は出さない。 */
  private const val MAX_TRIES = 5

  /** 求め直した時刻のずれがこれ以下なら、落ち着いたとみなす。移動中は経路の隣の点に移るだけで、ずれは数秒になる。 */
  private const val SETTLED_MS = 60_000L

  /** 同じ種類の点がこれより近ければ、同じ日の出（日の入り）を 2 回求めたとみなす。 */
  private const val SAME_EVENT_MS = 12 * 3_600_000L

  /**
   * [date] の窓にある日の出と日の入りを、時刻の順に返す。[traces] は時刻順の足どり。
   * 4 時より前の日の出や、夜中の 0 時を過ぎた日の入りもあるので、前の日・その日・次の日の分を求め、窓の中の時刻だけを残す。
   * [zone] は、窓の端と暦の日を決めるのにだけ使う。
   * [nowMs] より後の点は、そのころいる地点がまだ分からないので出さない。
   * 白夜や極夜で日の出か日の入りがない日の分は出さない。地点が分からなければ何も出さない。
   * 滞在も移動もない日（記録のない日）は、前後の日の点から地点が分かっても出さない。画面に添える行がないためである。
   */
  fun of(
    date: LocalDate,
    zone: ZoneId,
    traces: List<Trace>,
    nowMs: Long = Long.MAX_VALUE,
  ): List<SunMark> {
    if (traces.all { it is Gap }) return emptyList()
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    val found =
      listOf(date.minusDays(1), date, date.plusDays(1))
        .flatMap { day -> SunMarkKind.entries.mapNotNull { kind -> timeOf(day, kind, zone, traces)?.let { SunMark(it, kind) } } }
        .filter { it.timeMs in start until end && it.timeMs <= nowMs }
    return distinct(found)
  }

  /**
   * 時刻の順に並べ、同じ種類の点が [SAME_EVENT_MS] より近ければ先の 1 つだけを残す。
   * 端末の時刻帯と地点の経度が 12 時間ほどずれると、隣り合う 2 日の計算が同じ南中を選び、同じ日の出を 2 回求めることがある。
   */
  internal fun distinct(marks: List<SunMark>): List<SunMark> {
    val kept = mutableListOf<SunMark>()
    for (mark in marks.sortedBy { it.timeMs }) {
      if (kept.none { it.kind == mark.kind && mark.timeMs - it.timeMs < SAME_EVENT_MS }) kept += mark
    }
    return kept
  }

  /**
   * [day] の日の出か日の入りの時刻。いた地点で求め、求めた時刻にいた地点で求め直す。
   * 求め直しても時刻が [SETTLED_MS] より動かなくなったら、その時刻を採る。求めた時刻に、その地点にいたことになるからである。
   * 夜明けに記録なしの間に東へ移ると、西にいた間はまだ日が出ず、東に着いたときにはもう出ていて、2 つの地点の時刻を行き来する。
   * どちらの地点でも、そこにいた間に日の出がないので、落ち着かなければ null にする。
   */
  private fun timeOf(
    day: LocalDate,
    kind: SunMarkKind,
    zone: ZoneId,
    traces: List<Trace>,
  ): Long? {
    var timeMs =
      day
        .atTime(12, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    // 昼の地点が分からない（経路の点から遠い移動の途中など）ときは、時刻のいちばん近い分かる地点から求め始める。
    // 求めた日の出の時刻にいた地点が分からなければ、そこで null にする。移動の途中の日の出は出さず、移動の外の日の出は出す
    var spot = Traces.spotAt(traces, timeMs) ?: Traces.nearestSpot(traces, timeMs) ?: return null
    repeat(MAX_TRIES) { tries ->
      if (tries > 0) spot = Traces.spotAt(traces, timeMs) ?: return null
      val sun = SunTimes.of(day, spot.latitude, spot.longitude, zone) ?: return null
      val next = if (kind == SunMarkKind.SUNRISE) sun.sunriseMs else sun.sunsetMs
      if (abs(next - timeMs) <= SETTLED_MS) return next
      timeMs = next
    }
    return null
  }
}

/** 日の出と日の入りの時刻（Unix 時刻のミリ秒）。日の入りは、夜中の 0 時を過ぎて翌日になることがある。 */
data class SunTimes(
  val sunriseMs: Long,
  val sunsetMs: Long,
) {
  companion object {
    /** 大気の屈折と太陽の半径の分だけ、地平線より下で日の出とみなす（天頂からの角度）。 */
    private const val ZENITH_DEG = 90.833
    private const val MINUTE_MS = 60_000L
    private const val DAY_MS = 86_400_000L

    /**
     * [date]（[zone] の暦の日）の、地点での日の出と日の入り。端末の中だけで計算する。
     * 計算は NOAA の太陽の位置の近似式で、誤差は中緯度で 1 分ほど。
     * その日の南中から前後へ求めるので、日の入りはいつも日の出より後になる。白夜や極夜で日の出か日の入りがない日は null。
     */
    fun of(
      date: LocalDate,
      latitude: Double,
      longitude: Double,
      zone: ZoneId,
    ): SunTimes? {
      val midnightUtcMs = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
      val localNoonMs =
        date
          .atTime(12, 0)
          .atZone(zone)
          .toInstant()
          .toEpochMilli()
      // その地点の暦の日の昼にいちばん近い南中を、その日の南中とする
      val noonMs = nearest(midnightUtcMs + minutes(position(localNoonMs, latitude, longitude).noonMinutes), localNoonMs)
      val sunrise = event(midnightUtcMs, noonMs, latitude, longitude, rising = true) ?: return null
      val sunset = event(midnightUtcMs, noonMs, latitude, longitude, rising = false) ?: return null
      return SunTimes(sunrise, sunset)
    }

    private fun event(
      midnightUtcMs: Long,
      noonMs: Long,
      latitude: Double,
      longitude: Double,
      rising: Boolean,
    ): Long? {
      // 南中で一度求め、求めた時刻で太陽の位置を求め直して精度を上げる
      var guessMs = noonMs
      repeat(2) {
        val position = position(guessMs, latitude, longitude)
        val halfDay = position.halfDayMinutes ?: return null
        val noon = nearest(midnightUtcMs + minutes(position.noonMinutes), noonMs)
        guessMs = if (rising) noon - minutes(halfDay) else noon + minutes(halfDay)
      }
      return guessMs
    }

    private fun minutes(value: Double): Long = (value * MINUTE_MS).roundToLong()

    /** [timeMs] を 1 日ずつずらし、[aroundMs] からいちばん近い時刻にする。 */
    private fun nearest(
      timeMs: Long,
      aroundMs: Long,
    ): Long {
      var at = timeMs
      while (at - aroundMs > DAY_MS / 2) at -= DAY_MS
      while (aroundMs - at > DAY_MS / 2) at += DAY_MS
      return at
    }

    /** 南中の時刻（UTC の 0 時から数えた分）と、南中から日の出・日の入りまでの分。日の出か日の入りがなければ後者は null。 */
    private class Position(
      val noonMinutes: Double,
      val halfDayMinutes: Double?,
    )

    /** [timeMs] の太陽の位置。 */
    private fun position(
      timeMs: Long,
      latitude: Double,
      longitude: Double,
    ): Position {
      val julianDay = timeMs / 86_400_000.0 + 2_440_587.5
      val t = (julianDay - 2_451_545.0) / 36_525.0
      val meanLong = (280.46646 + t * (36_000.76983 + t * 0.0003032)).mod(360.0)
      val meanAnomaly = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
      val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
      val m = Math.toRadians(meanAnomaly)
      val center =
        sin(m) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
          sin(2 * m) * (0.019993 - 0.000101 * t) +
          sin(3 * m) * 0.000289
      val omega = Math.toRadians(125.04 - 1934.136 * t)
      val apparentLong = Math.toRadians(meanLong + center - 0.00569 - 0.00478 * sin(omega))
      val meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
      val obliquity = Math.toRadians(meanObliquity + 0.00256 * cos(omega))
      val declination = asin(sin(obliquity) * sin(apparentLong))
      val y = tan(obliquity / 2) * tan(obliquity / 2)
      val l0 = Math.toRadians(meanLong)
      val equationOfTime =
        4 *
          Math.toDegrees(
            y * sin(2 * l0) - 2 * eccentricity * sin(m) + 4 * eccentricity * y * sin(m) * cos(2 * l0) -
              0.5 * y * y * sin(4 * l0) - 1.25 * eccentricity * eccentricity * sin(2 * m),
          )
      val lat = Math.toRadians(latitude)
      val cosHourAngle = cos(Math.toRadians(ZENITH_DEG)) / (cos(lat) * cos(declination)) - tan(lat) * tan(declination)
      val solarNoon = 720 - 4 * longitude - equationOfTime
      val halfDay = if (cosHourAngle in -1.0..1.0) 4 * Math.toDegrees(acos(cosHourAngle)) else null
      return Position(solarNoon, halfDay)
    }
  }
}
