package net.sudame.nikki.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** カレンダーの 1 日分。 */
data class DaySummary(
  val steps: Long,
  val photos: Int,
)

object Months {
  /** [month] の各日の歩数と写真の枚数。日は 4 時で区切る。 */
  fun summarize(
    month: YearMonth,
    zone: ZoneId,
    steps: List<StepSample>,
    photos: List<Photo>,
  ): Map<LocalDate, DaySummary> {
    val photoCounts = photos.groupingBy { DayClock.dateOf(it.takenMs, zone) }.eachCount()
    return (1..month.lengthOfMonth()).associate { day ->
      val date = month.atDay(day)
      date to
        DaySummary(
          steps = Steps.between(steps, DayClock.startOf(date, zone), DayClock.endOf(date, zone)),
          photos = photoCounts[date] ?: 0,
        )
    }
  }

  /** [month] の範囲を、4 時区切りの日で Unix 時刻にしたもの。 */
  fun range(
    month: YearMonth,
    zone: ZoneId,
  ): LongRange = DayClock.startOf(month.atDay(1), zone) until DayClock.endOf(month.atEndOfMonth(), zone)
}
