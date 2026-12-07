package net.sudame.nikki.ui

import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.PlaceVisit
import java.time.LocalDate
import java.time.YearMonth

/** 訪れた日の画面に渡す、架空の場所と日。 */
object FakeVisits {
  val place = FakeDays.known("職場")
  val month: YearMonth = YearMonth.of(2030, 4)

  /** 月の最後の日をきょうにする。次の月へは移れない。 */
  val today: LocalDate = month.atEndOfMonth()

  /** [date] の [fromHour] 時 [fromMinute] 分から [toHour] 時 [toMinute] 分まで（4 時より前は 24 を足して書く）いた日。 */
  fun visit(
    date: LocalDate,
    fromHour: Int,
    fromMinute: Int,
    toHour: Int,
    toMinute: Int,
  ): PlaceVisit {
    val start = DayClock.startOf(date, FakeDays.zone)
    val from = start + ((fromHour - 4) * 60L + fromMinute) * 60_000L
    val to = start + ((toHour - 4) * 60L + toMinute) * 60_000L
    return PlaceVisit(date, from, to, to - from)
  }

  /** 平日に通った月。4 月 1 日は月曜。 */
  val days: List<PlaceVisit> =
    listOf(1, 2, 3, 4, 5, 8, 9, 10, 11, 12).mapIndexed { i, day ->
      visit(month.atDay(day), 8 + i % 2, 40 + i, 18, 5 + 3 * i)
    } + visit(month.atDay(15), 9, 0, 25, 30)

  fun state(
    visits: List<PlaceVisit> = days,
    loading: Boolean = false,
    month: YearMonth = FakeVisits.month,
  ) = VisitsState(place.id, month, visits, loading, nowMs = DayClock.endOf(today, FakeDays.zone))
}
