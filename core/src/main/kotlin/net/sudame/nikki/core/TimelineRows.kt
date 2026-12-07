package net.sudame.nikki.core

import kotlin.math.abs
import kotlin.math.min

/**
 * 画面のタイムラインの 1 行。足どりに、その行に添えて見せるできごとと、行の上下に並べる点のできごとを付けたもの。
 * 点のできごと（就寝・起床、日の出・日の入り、雨の降り始めとやみ）は行の中に入れず、行のすぐ上か下に、時刻の細い行として 1 つずつ並べる。
 */
data class TraceRow(
  val trace: DayTrace,
  val photos: List<Photo> = emptyList(),
  val notes: List<Note> = emptyList(),
  /** この行のすぐ上に並べる点のできごと。日の頭の記録より前のものだけで、最初の行にしか入らない。時刻の順。 */
  val marksAbove: List<TimeMark> = emptyList(),
  /** この行のすぐ下、次の行の前に並べる点のできごと。時刻の順。 */
  val marksBelow: List<TimeMark> = emptyList(),
  /**
   * 乗り換えのある移動の途中の点のできごと。i 番目は、i 番目の区切りのすぐ後、次の区切りの前に並べる。時刻の順。
   * 最後の区切りより後のものは [marksBelow] に入る。乗り換えのない移動と、移動でない行では空。
   */
  val marksBetweenLegs: List<List<TimeMark>> = emptyList(),
  /** 時刻の重なる運動。時刻の順。 */
  val exercises: List<PlacedExercise> = emptyList(),
) {
  val startMs: Long get() = trace.startMs
  val endMs: Long get() = trace.endMs

  /**
   * この行の足どりの始まりを指す一言。行のシートで書き換えるのはこれだけにする。
   * 行には、行にしなかった記録なしを指す一言なども添えるので、最初の一言がこの行の一言とは限らない。
   */
  val ownNote: Note? get() = notes.firstOrNull { it.atMs == startMs }
}

/**
 * 画面に並べる行と、どの行にも添えられなかったできごと。行が 1 つもない日だけ、できごとが残る。
 * 運動は残さない。行がなければ時刻を重ねる足どりがなく、見出しの下に並べると 1 日のまとめの一部に見えるためである。
 */
data class DayRows(
  val rows: List<TraceRow>,
  val loosePhotos: List<Photo> = emptyList(),
  val looseNotes: List<Note> = emptyList(),
  val looseMarks: List<TimeMark> = emptyList(),
)

/**
 * 足どりとできごとを、画面の行に並べる。ここは画面の側の決まりで、足どりの決まり（すき間なく埋める）とは別に決める。
 *
 * 記録なしは控えめにする。滞在と移動の間に挟まった、[MIN_GAP_SHOWN_MS] 以上の記録なしだけを行にする。
 * 日の始まりや終わりの記録なしは、記録がそこで始まった・終わったというだけなので、行にしない（前後の行の時刻で分かる）。
 * 滞在も移動もない日は、行を 1 つも作らない。
 */
object TimelineRows {
  /** これより短い記録なしは行にしない。 */
  const val MIN_GAP_SHOWN_MS = 30 * 60_000L

  /** 行にする足どり。 */
  fun shown(traces: List<DayTrace>): List<DayTrace> {
    val first = traces.indexOfFirst { it !is DayGap }
    if (first < 0) return emptyList()
    val last = traces.indexOfLast { it !is DayGap }
    return traces.subList(first, last + 1).filter { it !is DayGap || it.endMs - it.startMs >= MIN_GAP_SHOWN_MS }
  }

  /**
   * その日の行。写真と一言は、時刻を含む行に添える（[attach]）。
   * 時刻の点（就寝と起床、日の出と日の入り、雨の降り始めとやみ）は、行の上下に時刻の順に並べる（[arrange]）。滞在の途中にあっても滞在を 2 行に割らない。
   * 運動は、時刻の重なりがいちばん長い行に添える（[Exercises.attach]）。
   */
  fun of(
    timeline: DayTimeline,
    marks: List<TimeMark>,
    exercises: List<Exercise> = emptyList(),
  ): DayRows {
    val sorted = marks.sortedBy { it.timeMs }
    val shown = shown(timeline.traces)
    if (shown.isEmpty()) return DayRows(emptyList(), timeline.photos, timeline.notes, sorted)
    val photos = attach(shown, timeline.photos)
    val notes = attach(shown, timeline.notes)
    val (above, below) = arrange(shown, sorted)
    val moving = Exercises.attach(shown, exercises.sortedBy { it.startMs }, timeline.startMs, timeline.endMs)
    return DayRows(
      shown.indices.map {
        val (between, rest) = betweenLegs(shown[it], below[it])
        TraceRow(shown[it], photos[it], notes[it], if (it == 0) above else emptyList(), rest, between, moving[it])
      },
    )
  }

  /**
   * 乗り換えのある移動の下に並ぶ点を、区切りの間とその後に分ける。
   * 移動の行は区切りごとに始まりの時刻を出すので、点を移動の下にまとめると、区切りの時刻より前の点が後ろに来て、時刻が逆戻りして読める。
   * 点は、その時刻以前に始まる最後の区切りの後に置く。境目ちょうどのものは、その時刻に始まる区切りの後に置く。
   */
  private fun betweenLegs(
    trace: DayTrace,
    marks: List<TimeMark>,
  ): Pair<List<List<TimeMark>>, List<TimeMark>> {
    if (trace !is DayMove || trace.legs.size < 2) return emptyList<List<TimeMark>>() to marks
    val legs = trace.legs
    val between = List(legs.size - 1) { mutableListOf<TimeMark>() }
    val rest = mutableListOf<TimeMark>()
    for (mark in marks) {
      val index = legs.indexOfLast { it.startMs <= mark.timeMs }.coerceAtLeast(0)
      if (index < between.size) between[index] += mark else rest += mark
    }
    return between to rest
  }

  /**
   * 時刻の点を、時刻の順が崩れないように行の間へ並べる。
   * その時刻以前に始まる最後の行の下に置く。そのため、行の途中のものも、境目ちょうどのもの（その時刻に始まる行）も、
   * 行にしなかった記録なしに落ちたもの（前の行）も、その行の下、次の行の前に並ぶ。
   * どの行よりも前のもの（日の頭の記録より前）は、最初の行の上に置く。[rows] は空でないこと。[marks] は時刻の順。
   */
  private fun arrange(
    rows: List<DayTrace>,
    marks: List<TimeMark>,
  ): Pair<List<TimeMark>, List<List<TimeMark>>> {
    val above = mutableListOf<TimeMark>()
    val below = List(rows.size) { mutableListOf<TimeMark>() }
    for (mark in marks) {
      val index = rows.indexOfLast { it.startMs <= mark.timeMs }
      if (index < 0) above += mark else below[index] += mark
    }
    return above to below
  }

  /**
   * 点のできごとを、時刻を含む行に添える。境目ちょうどの時刻は、その時刻に始まる行に添える。
   * 一言は指す時刻で添えるので、足どりの区切り方が変わっても、その時刻を含む足どりに付いていく。
   * 行と行のすき間（行にしなかった記録なし）に落ちたものは、時刻のいちばん近い行に添える。[rows] は空でないこと。
   */
  fun <T : Happening> attach(
    rows: List<DayTrace>,
    items: List<T>,
  ): List<List<T>> {
    val placed = List(rows.size) { mutableListOf<T>() }
    for (item in items) {
      val t = item.startMs
      val inside = rows.indexOfLast { t >= it.startMs && t <= it.endMs }
      val index = if (inside >= 0) inside else rows.indices.minBy { distance(rows[it], t) }
      placed[index] += item
    }
    return placed
  }

  private fun distance(
    trace: DayTrace,
    t: Long,
  ): Long = min(abs(trace.startMs - t), abs(trace.endMs - t))
}
