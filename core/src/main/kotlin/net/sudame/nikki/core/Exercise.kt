package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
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
  /**
   * 記録の元の種類（Health Connect の種類の番号）。[kind] はよくある種類にしか分けないので、テニスとダンスがどちらも [ExerciseKind.OTHER] になる。
   * 同じ運動かを見分けるときは、こちらで見る。分からなければ null。
   */
  val type: Int? = null,
) : Happening

/** 行に添えた運動。[covered] は、同じ手段の移動で言い尽くされていて、題名だけを出すか（[Exercises.covered]）。 */
data class PlacedExercise(
  val exercise: Exercise,
  val covered: Boolean = false,
)

object Exercises {
  /**
   * [date]（4 時区切り）にかかる運動を、時刻の順に返す。日をまたぐ運動は、かかるどちらの日にも出す。
   * 複数のアプリが同じ運動を少しずれた時刻で書くことがあるので、同じ運動（[same]）は 1 つにまとめる。
   * まとめるかどうかは、すでにまとめた記録のどれか 1 つと同じ運動かで見る。題名のない長い運動に、題名つきの短い記録が
   * いくつ入っても、どれも長い運動にまとまり、中に二重に出ない。
   * まとめた運動は、まとめた記録をすべて覆う時間にし、題名はいちばん早い記録のもの 1 つを使う。
   */
  fun forDay(
    date: LocalDate,
    zone: ZoneId,
    exercises: List<Exercise>,
  ): List<Exercise> {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val groups = mutableListOf<MutableList<Exercise>>()
    for (exercise in exercises.filter { it.endMs > it.startMs }.sortedWith(compareBy({ it.startMs }, { it.endMs }))) {
      val group = groups.firstOrNull { members -> members.any { same(it, exercise) } }
      if (group == null) groups += mutableListOf(exercise) else group += exercise
    }
    return groups
      .map { members ->
        members.first().copy(
          title = members.firstNotNullOfOrNull { titleOf(it) },
          startMs = members.minOf { it.startMs },
          endMs = members.maxOf { it.endMs },
        )
      }.filter { overlap(it, dayStart, dayEnd) > 0 }
      .sortedWith(compareBy({ it.startMs }, { it.endMs }))
  }

  /**
   * 同じ運動か。種類が同じで、題名がぶつからず、短いほうの半分以上が重なる。
   * 一覧にない種類（[ExerciseKind.OTHER]）は、テニスとダンスのように別の運動が同じ「運動」になるので、元の種類（[Exercise.type]）も同じときだけにする。
   * 一覧にある種類は、ウォッチとスマホが別の元の種類（筋トレとウエイトなど）で同じ運動を書くことがあるので、元の種類は見ない。
   * 題名は、種類の名前と同じものを題名なしとみなす（[titleOf]）。どちらにも題名があって違えば、別の運動とする。
   */
  private fun same(
    a: Exercise,
    b: Exercise,
  ): Boolean {
    if (a.kind != b.kind) return false
    if (a.kind == ExerciseKind.OTHER && a.type != b.type) return false
    val titles = listOfNotNull(titleOf(a), titleOf(b))
    if (titles.size == 2 && titles[0] != titles[1]) return false
    val shorter = min(a.endMs - a.startMs, b.endMs - b.startMs)
    return overlap(a, b.startMs, b.endMs) * 2 >= shorter
  }

  /** 画面に出す題名。空のものと、種類の名前と同じものは題名なしとする。 */
  private fun titleOf(exercise: Exercise): String? = exercise.title?.trim()?.takeIf { it.isNotEmpty() && it != exercise.kind.label }

  /**
   * 運動を画面の行に添える。
   * 移動の行では、運動と同じ手段の区切りが重なる時間だけを重なりとして数える。電車を含む長い移動にウォーキングが付くと、読んで不自然なためである。
   * 手段を持たない運動（筋トレや水泳）は、移動の行には添えない。滞在と記録なしの行は、時刻の重なりをそのまま数える。
   * その重なりがいちばん長い行に添え、同じ長さなら早い行に添える。
   * 重なる行がなければ、写真や一言と同じく時刻のいちばん近い行に添える。そのときも、移動より滞在と記録なしの行を選ぶ。
   * 同じ手段の移動で言い尽くされている運動（[covered]）は、題名だけを出すので、同じ手段の区切りがいちばん長く重なる移動の行に添える。
   * [rows] は画面に出す行（`TimelineRows.shown`）で、空でないこと。[dayStartMs] と [dayEndMs] は日の窓。
   */
  fun attach(
    rows: List<DayTrace>,
    exercises: List<Exercise>,
    dayStartMs: Long,
    dayEndMs: Long,
  ): List<List<PlacedExercise>> {
    val placed = List(rows.size) { mutableListOf<PlacedExercise>() }
    for (exercise in exercises) {
      val covered = covered(exercise, rows, dayStartMs, dayEndMs)
      // maxBy は同じ値なら先のものを返すので、重なりが同じなら早い行になる
      val index =
        if (covered) {
          rows.indices.maxBy { shared(exercise, rows[it]) }
        } else {
          val best = rows.indices.maxBy { fit(exercise, rows[it]) }
          if (fit(exercise, rows[best]) > 0) best else nearest(rows, exercise)
        }
      placed[index] += PlacedExercise(exercise, covered)
    }
    return placed
  }

  /** 行に添えるときに数える重なり。移動は同じ手段の区切りの分だけ、ほかの行は時刻の重なり。 */
  private fun fit(
    exercise: Exercise,
    trace: DayTrace,
  ): Long = if (trace is DayMove) shared(exercise, trace) else overlap(exercise, trace.startMs, trace.endMs).coerceAtLeast(0)

  /** 時刻のいちばん近い行。移動でない行があれば、その中から選ぶ。 */
  private fun nearest(
    rows: List<DayTrace>,
    exercise: Exercise,
  ): Int {
    val still = rows.indices.filter { rows[it] !is DayMove }
    return still.ifEmpty { rows.indices.toList() }.minBy { distance(rows[it], exercise) }
  }

  private fun distance(
    trace: DayTrace,
    exercise: Exercise,
  ): Long = max(trace.startMs - exercise.endMs, exercise.startMs - trace.endMs).coerceAtLeast(0)

  /**
   * 運動が、同じ手段の移動で言い尽くされているか。ランの移動に「ランニング」の運動が付くと同じことを 2 回言うためである。
   * 次のどちらかなら言い尽くされているとする。
   * - 運動の間に入る同じ手段の区切りを [traces] のすべての移動から足した時間が、運動のうち日の窓（[dayStartMs]〜[dayEndMs]）に入る分の半分以上。
   *   途中で休んで滞在ができ、移動が 2 つに割れても同じに扱う。移動は日の窓で切られているので、日をまたぐ運動では日の窓に入る分と比べる。
   * - 運動に重なる同じ手段の区切りと、始まりか終わりが [EDGE_MS] 以内でそろう。運動の記録は、移動を終えて滞在に入ってからも続いたり、
   *   移動より少し早く始まったりするので、時間の半分に届かなくても同じ歩きとみなす。
   */
  fun covered(
    exercise: Exercise,
    traces: List<DayTrace>,
    dayStartMs: Long,
    dayEndMs: Long,
  ): Boolean {
    val mode = exercise.kind.mode ?: return false
    val inDay = overlap(exercise, dayStartMs, dayEndMs)
    if (inDay <= 0) return false
    if (traces.sumOf { shared(exercise, it) } * 2 >= inDay) return true
    return traces
      .filterIsInstance<DayMove>()
      .flatMap { it.legs }
      .filter { it.mode == mode && overlap(exercise, it.startMs, it.endMs) > 0 }
      .any { abs(it.startMs - exercise.startMs) <= EDGE_MS || abs(it.endMs - exercise.endMs) <= EDGE_MS }
  }

  /** 運動と移動の区切りの端が、この時間以内のずれなら、そろっているとみなす。 */
  const val EDGE_MS = 5 * 60_000L

  /** [trace] が移動なら、その中で運動と同じ手段の区切りが運動に重なる時間。 */
  private fun shared(
    exercise: Exercise,
    trace: DayTrace,
  ): Long {
    val mode = exercise.kind.mode ?: return 0
    if (trace !is DayMove) return 0
    return trace.legs.filter { it.mode == mode }.sumOf { overlap(exercise, it.startMs, it.endMs).coerceAtLeast(0) }
  }

  private fun overlap(
    exercise: Exercise,
    from: Long,
    to: Long,
  ): Long = min(exercise.endMs, to) - max(exercise.startMs, from)

  /**
   * 行に添える運動の書き方。予定と同じく時刻を先に書く。「7:00〜7:40 ランニング · 朝の一周」。
   * 種類は画面で運動と分かるよう色を変えるので、時刻・種類・題名に分けて返す。題名は、空でなく種類と同じでないときだけ添える。
   * 同じ手段の移動で言い尽くされている運動（[PlacedExercise.covered]）は題名だけを返し、題名もなければ null を返す。
   * 時刻は予定と同じく、前の日から続く運動は始まりを、次の日へ続く運動は終わりを省き、どちらも省くなら「終日」とする。
   */
  fun line(
    placed: PlacedExercise,
    date: LocalDate,
    zone: ZoneId,
  ): ExerciseLine? {
    val exercise = placed.exercise
    val title = titleOf(exercise)
    if (placed.covered) return title?.let { ExerciseLine(null, null, it) }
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
