package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

/** 運動の種類。よくある種類だけを分け、ほかは [OTHER]（「運動」）にする。 */
enum class ExerciseKind(
  val label: String,
) {
  WALKING("ウォーキング"),
  RUNNING("ランニング"),
  CYCLING("サイクリング"),
  SWIMMING("水泳"),
  HIKING("ハイキング"),
  STRENGTH("筋トレ"),
  YOGA("ヨガ"),
  STRETCHING("ストレッチ"),
  OTHER("運動"),
}

/** Health Connect の運動の記録（ExerciseSessionRecord）1 件。長さのあるできごと。経路や心拍は持たない。 */
data class Exercise(
  val kind: ExerciseKind,
  /** 運動を記録したアプリが付けた題名。なければ null。 */
  val title: String?,
  override val startMs: Long,
  override val endMs: Long,
) : Happening

/** 1 日に出す運動。どれも時刻の順に並べる。 */
data class DayExercises(
  /** 行の始まりの時刻ごとの、その行に添える運動。 */
  val byRow: Map<Long, List<Exercise>> = emptyMap(),
  /** 時刻の重なる行がない運動。日の見出しの下に出す。 */
  val unmatched: List<Exercise> = emptyList(),
)

object Exercises {
  /**
   * [date]（4 時区切り）にかかる運動を、時刻の重なりがいちばん長い行に添える。同じ長さなら早い行に添える。
   * [rows] は画面に出す行（`TimelineRows.shown`）で、滞在・移動・記録なしのどれにも添える。ランはたいてい移動に重なるためである。
   * 重なる行がなければ見出しに回す。日をまたぐ運動は、かかるどちらの日にも出す。
   * 複数のアプリが同じ運動を書くことがあるので、種類と時刻が同じものは 1 つにまとめ、題名のあるものを残す。
   */
  fun arrange(
    date: LocalDate,
    zone: ZoneId,
    exercises: List<Exercise>,
    rows: List<DayTrace>,
  ): DayExercises {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val shown =
      exercises
        .filter { it.endMs > it.startMs && overlap(it, dayStart, dayEnd) > 0 }
        .sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.title.isNullOrBlank() }))
        .distinctBy { Triple(it.kind, it.startMs, it.endMs) }

    val byRow = mutableMapOf<Long, MutableList<Exercise>>()
    val unmatched = mutableListOf<Exercise>()
    for (exercise in shown) {
      // maxByOrNull は同じ値なら先のものを返すので、重なりが同じなら早い行になる
      val row =
        rows
          .map { it to overlap(exercise, it.startMs, it.endMs) }
          .filter { it.second > 0 }
          .maxByOrNull { it.second }
          ?.first
      if (row == null) unmatched += exercise else byRow.getOrPut(row.startMs) { mutableListOf() } += exercise
    }
    return DayExercises(byRow, unmatched)
  }

  private fun overlap(
    exercise: Exercise,
    from: Long,
    to: Long,
  ): Long = min(exercise.endMs, to) - max(exercise.startMs, from)

  /**
   * 運動 1 件の書き方。「7:00〜7:40 ランニング · 朝の一周」。題名は、空でなく種類と違うときだけ添える。
   * 時刻は予定と同じく、前の日から続く運動は始まりを、次の日へ続く運動は終わりを省き、どちらも省くなら「終日」とする。
   */
  fun text(
    exercise: Exercise,
    date: LocalDate,
    zone: ZoneId,
  ): String {
    val start = exercise.startMs.takeIf { it >= DayClock.startOf(date, zone) }?.let { Format.clock(it, date, zone) }
    val end = exercise.endMs.takeIf { it <= DayClock.endOf(date, zone) }?.let { Format.clock(it, date, zone) }
    val span = if (start == null && end == null) "終日" else "${start.orEmpty()}〜${end.orEmpty()}"
    val title = exercise.title?.trim()?.takeIf { it.isNotEmpty() && it != exercise.kind.label }
    return listOfNotNull("$span ${exercise.kind.label}", title).joinToString(" · ")
  }
}
