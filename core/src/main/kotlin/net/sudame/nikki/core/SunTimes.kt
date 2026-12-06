package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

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

    /** 「日の出 6:41 · 日の入り 16:28」。夜中の 0 時を過ぎた日の入りは「24:05」のように書く。 */
    fun text(
      sun: SunTimes,
      date: LocalDate,
      zone: ZoneId,
    ): String = "日の出 ${Format.clock(sun.sunriseMs, date, zone)} · 日の入り ${Format.clock(sun.sunsetMs, date, zone)}"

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
