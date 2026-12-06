package net.sudame.nikki.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 1 日の区切りは 4 時。夜ふかしした分は前の日に入れる。 */
object DayClock {
  const val BOUNDARY_HOUR = 4

  fun dateOf(
    timeMs: Long,
    zone: ZoneId,
  ): LocalDate =
    // 夏時間の日でも壁時計の 4 時で区切るよう、時刻帯を外してから 4 時間戻す
    Instant
      .ofEpochMilli(timeMs)
      .atZone(zone)
      .toLocalDateTime()
      .minusHours(BOUNDARY_HOUR.toLong())
      .toLocalDate()

  fun startOf(
    date: LocalDate,
    zone: ZoneId,
  ): Long =
    date
      .atTime(BOUNDARY_HOUR, 0)
      .atZone(zone)
      .toInstant()
      .toEpochMilli()

  fun endOf(
    date: LocalDate,
    zone: ZoneId,
  ): Long = startOf(date.plusDays(1), zone)
}
