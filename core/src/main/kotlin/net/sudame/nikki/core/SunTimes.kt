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

/** 日の出と日の入りの時刻（Unix 時刻のミリ秒）。白夜や極夜でその日に起きなければ null。 */
data class SunTimes(
  val sunriseMs: Long?,
  val sunsetMs: Long?,
) {
  companion object {
    /** 大気の屈折と太陽の半径の分だけ、地平線より下で日の出とみなす（天頂からの角度）。 */
    private const val ZENITH_DEG = 90.833
    private const val MINUTE_MS = 60_000L
    private const val DAY_MINUTES = 1440.0

    /**
     * [date]（[zone] の暦の日）の、地点での日の出と日の入り。端末の中だけで計算する。
     * 計算は NOAA の太陽の位置の近似式で、誤差は中緯度で 1 分ほど。どちらも起きない日は null。
     */
    fun of(
      date: LocalDate,
      latitude: Double,
      longitude: Double,
      zone: ZoneId,
    ): SunTimes? {
      val midnightUtcMs = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
      // 時差のある地点でも、その暦の日の昼に近い方の日の出と日の入りを選ぶ
      val localNoonMs =
        date
          .atTime(12, 0)
          .atZone(zone)
          .toInstant()
          .toEpochMilli()
      val sunrise = event(midnightUtcMs, localNoonMs, latitude, longitude, rising = true)
      val sunset = event(midnightUtcMs, localNoonMs, latitude, longitude, rising = false)
      if (sunrise == null && sunset == null) return null
      return SunTimes(sunrise, sunset)
    }

    /** 「日の出 6:41 · 日の入り 16:28」。どちらもなければ空。 */
    fun text(
      sun: SunTimes,
      date: LocalDate,
      zone: ZoneId,
    ): String =
      listOfNotNull(
        sun.sunriseMs?.let { "日の出 ${Format.clock(it, date, zone)}" },
        sun.sunsetMs?.let { "日の入り ${Format.clock(it, date, zone)}" },
      ).joinToString(" · ")

    private fun event(
      midnightUtcMs: Long,
      localNoonMs: Long,
      latitude: Double,
      longitude: Double,
      rising: Boolean,
    ): Long? {
      // 昼の近くで一度求め、その時刻で太陽の位置を求め直して精度を上げる
      var guessMs = localNoonMs
      repeat(2) {
        val minutes = eventMinutes(guessMs, latitude, longitude, rising) ?: return null
        // 求めた分は UTC の 0 時から数えたもの。その地点の暦の日の昼に近い日へ寄せる
        var at = midnightUtcMs + (minutes * MINUTE_MS).roundToLong()
        val dayMs = (DAY_MINUTES * MINUTE_MS).toLong()
        while (at - localNoonMs > dayMs / 2) at -= dayMs
        while (localNoonMs - at > dayMs / 2) at += dayMs
        guessMs = at
      }
      return guessMs
    }

    /** [timeMs] の太陽の位置での、UTC の 0 時から数えた日の出か日の入りの分。起きなければ null。 */
    private fun eventMinutes(
      timeMs: Long,
      latitude: Double,
      longitude: Double,
      rising: Boolean,
    ): Double? {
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
      if (cosHourAngle !in -1.0..1.0) return null
      val hourAngle = Math.toDegrees(acos(cosHourAngle))
      val solarNoon = 720 - 4 * longitude - equationOfTime
      return if (rising) solarNoon - 4 * hourAngle else solarNoon + 4 * hourAngle
    }
  }
}
