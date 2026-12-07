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
 * 窓を [STEP_MS] おきに区切り、各時刻にいた地点（[Traces.spotAt]）で日が出ているかを判定する。
 * 隣り合う 2 つの時刻がどちらも分かっていて、昼と夜が入れ替わっていれば、その間を二分法で秒まで詰めて、日の出か日の入りとする。
 * どちらかの時刻の地点が分からなければ（経路の点から遠い移動の途中など）出さない。
 */
object SunMarks {
  /** 昼と夜を判定する間隔。 */
  private const val STEP_MS = 2 * 60_000L

  /** 二分法で詰める精度。 */
  private const val PRECISION_MS = 1_000L

  /**
   * 昼と夜の入れ替わりが、地点が飛んだためではなく、その地点で日が出入りしたためかを確かめる幅。
   * 入れ替わりの前後の地点のどちらかで、その時刻のこの幅の中に日の出入りがあれば採る。
   */
  private const val SAME_PLACE_MS = 5 * 60_000L

  /**
   * [date] の窓にある日の出と日の入りを、時刻の順に返す。[traces] は時刻順の足どり。
   * [zone] は、窓の端を決めるのにだけ使う。
   * [nowMs] より後の点は、そのころいる地点がまだ分からないので出さない。
   * 白夜や極夜で日の出か日の入りがない日の分は出さない。地点が分からなければ何も出さない。
   * 滞在も移動もない日（記録のない日）は、前後の日の点から地点が分かっても出さない。画面に添える行がないためである。
   * 夜明けに記録なしの間に東へ移り、西にいた間はまだ日が出ず、東に着いたときにはもう出ていた日は、地点が飛んだだけなので出さない。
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
    val marks = mutableListOf<SunMark>()
    var previous: Pair<Long, Boolean?> = start - STEP_MS to upAt(traces, start - STEP_MS)
    var t = start
    while (t <= end) {
      val up = upAt(traces, t)
      val before = previous.second
      if (before != null && up != null && before != up) {
        crossing(traces, previous.first, t, before)
          ?.let { SunMark(it, if (up) SunMarkKind.SUNRISE else SunMarkKind.SUNSET) }
          ?.takeIf { it.timeMs in start until end && it.timeMs <= nowMs }
          ?.let { marks += it }
      }
      previous = t to up
      t += STEP_MS
    }
    return marks
  }

  /** [timeMs] にいた地点で日が出ているか。地点が分からなければ null。 */
  private fun upAt(
    traces: List<Trace>,
    timeMs: Long,
  ): Boolean? = Traces.spotAt(traces, timeMs)?.let { SunTimes.isUp(timeMs, it.latitude, it.longitude) }

  /**
   * [fromMs] では [fromUp]、[toMs] ではその逆だったときの、入れ替わりの時刻。各時刻にいた地点で判定しながら、二分法で詰める。
   * 途中で地点が分からなくなるか、地点が飛んだだけの入れ替わりなら null。
   */
  private fun crossing(
    traces: List<Trace>,
    fromMs: Long,
    toMs: Long,
    fromUp: Boolean,
  ): Long? {
    var low = fromMs
    var high = toMs
    while (high - low > PRECISION_MS) {
      val mid = low + (high - low) / 2
      val up = upAt(traces, mid) ?: return null
      if (up == fromUp) low = mid else high = mid
    }
    val spots = listOfNotNull(Traces.spotAt(traces, low), Traces.spotAt(traces, high))
    val real =
      spots.any { spot ->
        SunTimes.isUp(high - SAME_PLACE_MS, spot.latitude, spot.longitude) != SunTimes.isUp(high + SAME_PLACE_MS, spot.latitude, spot.longitude)
      }
    return if (real) high else null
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
      val declination: Double,
      val equationOfTime: Double,
    )

    /**
     * [timeMs] に、地点で日が出ているか。太陽の中心が、大気の屈折と太陽の半径の分だけ地平線より下（天頂から [ZENITH_DEG]）より上にあれば出ているとする。
     * 日の出と日の入りの時刻（[of]）と同じ式なので、切り替わりの時刻は [of] の時刻と秒の単位でそろう。極夜・白夜の日もそのまま判定できる。
     */
    fun isUp(
      timeMs: Long,
      latitude: Double,
      longitude: Double,
    ): Boolean {
      val position = position(timeMs, latitude, longitude)
      val utcMinutes = timeMs.mod(DAY_MS) / MINUTE_MS.toDouble()
      val hourAngle = Math.toRadians((utcMinutes + position.equationOfTime + 4 * longitude) / 4 - 180)
      val lat = Math.toRadians(latitude)
      val cosZenith = sin(lat) * sin(position.declination) + cos(lat) * cos(position.declination) * cos(hourAngle)
      return cosZenith > cos(Math.toRadians(ZENITH_DEG))
    }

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
      return Position(solarNoon, halfDay, declination, equationOfTime)
    }
  }
}
