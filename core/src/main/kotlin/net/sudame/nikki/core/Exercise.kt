package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

/** 運動の種類。よくある種類だけを分け、ほかは [OTHER]（「運動」）にする。[mode] は、同じことを表す移動の手段。 */
enum class ExerciseKind(
  val label: String,
  val mode: MoveMode? = null,
) {
  WALKING("ウォーキング", MoveMode.WALK),
  RUNNING("ランニング", MoveMode.RUN),
  CYCLING("サイクリング", MoveMode.BICYCLE),
  SWIMMING("水泳"),
  HIKING("ハイキング", MoveMode.WALK),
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

object Exercises {
  /**
   * [date]（4 時区切り）にかかる運動を、時刻の順に返す。日をまたぐ運動は、かかるどちらの日にも出す。
   * 複数のアプリが同じ運動を少しずれた時刻で書くことがあるので、種類が同じで、短いほうの半分以上が重なる運動は 1 つにまとめる。
   * まとめた運動は、両方を覆う時間にし、題名は最初に見つかったものを使う。
   */
  fun forDay(
    date: LocalDate,
    zone: ZoneId,
    exercises: List<Exercise>,
  ): List<Exercise> {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val merged = mutableListOf<Exercise>()
    for (exercise in exercises.filter { it.endMs > it.startMs }.sortedWith(compareBy({ it.startMs }, { it.endMs }))) {
      val index = merged.indexOfFirst { it.kind == exercise.kind && same(it, exercise) }
      if (index < 0) {
        merged += exercise
        continue
      }
      val kept = merged[index]
      merged[index] =
        kept.copy(
          title = kept.title?.takeIf { it.isNotBlank() } ?: exercise.title,
          startMs = min(kept.startMs, exercise.startMs),
          endMs = max(kept.endMs, exercise.endMs),
        )
    }
    return merged.filter { overlap(it, dayStart, dayEnd) > 0 }.sortedWith(compareBy({ it.startMs }, { it.endMs }))
  }

  /** 短いほうの半分以上が重なるか。 */
  private fun same(
    a: Exercise,
    b: Exercise,
  ): Boolean {
    val shorter = min(a.endMs - a.startMs, b.endMs - b.startMs)
    return overlap(a, b.startMs, b.endMs) * 2 >= shorter
  }

  /**
   * 運動を画面の行に添える。時刻の重なりがいちばん長い行に添え、同じ長さなら早い行に添える。
   * 重なる行がなければ（行にしなかった記録なしに落ちたら）、写真や一言と同じく時刻のいちばん近い行に添える。
   * [rows] は画面に出す行（`TimelineRows.shown`）で、空でないこと。
   */
  fun attach(
    rows: List<DayTrace>,
    exercises: List<Exercise>,
  ): List<List<Exercise>> {
    val placed = List(rows.size) { mutableListOf<Exercise>() }
    for (exercise in exercises) {
      // maxByOrNull は同じ値なら先のものを返すので、重なりが同じなら早い行になる
      val best = rows.indices.maxByOrNull { overlap(exercise, rows[it].startMs, rows[it].endMs) }!!
      val index =
        if (overlap(exercise, rows[best].startMs, rows[best].endMs) > 0) {
          best
        } else {
          rows.indices.minBy { distance(rows[it], exercise) }
        }
      placed[index] += exercise
    }
    return placed
  }

  private fun distance(
    trace: DayTrace,
    exercise: Exercise,
  ): Long = max(trace.startMs - exercise.endMs, exercise.startMs - trace.endMs).coerceAtLeast(0)

  /**
   * 運動が、添えた移動の同じ手段の区切りで言い尽くされているか。
   * ランの移動に「ランニング」の運動が付くと同じことを 2 回言うので、運動のうちその日に入る分の半分以上を同じ手段の区切りが覆うなら、運動の行は足さない。
   */
  fun covered(
    exercise: Exercise,
    trace: DayTrace,
    date: LocalDate,
    zone: ZoneId,
  ): Boolean {
    val mode = exercise.kind.mode ?: return false
    if (trace !is DayMove) return false
    // 移動は日の窓で切られているので、運動もその日に入る分と比べる。日をまたぐ運動で、日によって判定が食い違わないようにする
    val inDay = overlap(exercise, DayClock.startOf(date, zone), DayClock.endOf(date, zone))
    val shared = trace.legs.filter { it.mode == mode }.sumOf { overlap(exercise, it.startMs, it.endMs).coerceAtLeast(0) }
    return inDay > 0 && shared * 2 >= inDay
  }

  private fun overlap(
    exercise: Exercise,
    from: Long,
    to: Long,
  ): Long = min(exercise.endMs, to) - max(exercise.startMs, from)

  /**
   * 行に添える運動の書き方。予定と同じく時刻を先に書く。「7:00〜7:40 ランニング · 朝の一周」。
   * 種類は画面で運動と分かるよう色を変えるので、時刻・種類・題名に分けて返す。題名は、空でなく種類と同じでないときだけ添える。
   * [trace] の移動で言い尽くされている運動（[covered]）は題名だけを返し、題名もなければ null を返す。
   * 時刻は予定と同じく、前の日から続く運動は始まりを、次の日へ続く運動は終わりを省き、どちらも省くなら「終日」とする。
   */
  fun line(
    exercise: Exercise,
    trace: DayTrace,
    date: LocalDate,
    zone: ZoneId,
  ): ExerciseLine? {
    val title = exercise.title?.trim()?.takeIf { it.isNotEmpty() && it != exercise.kind.label }
    if (covered(exercise, trace, date, zone)) return title?.let { ExerciseLine(null, null, it) }
    val start = exercise.startMs.takeIf { it >= DayClock.startOf(date, zone) }?.let { Format.clock(it, date, zone) }
    val end = exercise.endMs.takeIf { it <= DayClock.endOf(date, zone) }?.let { Format.clock(it, date, zone) }
    val span = if (start == null && end == null) "終日" else "${start.orEmpty()}〜${end.orEmpty()}"
    return ExerciseLine(span, exercise.kind.label, title)
  }
}

/** 画面に出す運動の 1 行。移動で言い尽くされた運動は、[span] と [kind] が null で、題名だけを出す。 */
data class ExerciseLine(
  val span: String?,
  val kind: String?,
  val title: String?,
) {
  val text: String get() = listOfNotNull(listOfNotNull(span, kind).joinToString(" ").ifEmpty { null }, title).joinToString(" · ")
}
