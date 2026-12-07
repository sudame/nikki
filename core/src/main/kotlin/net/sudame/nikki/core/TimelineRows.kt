package net.sudame.nikki.core

import kotlin.math.abs
import kotlin.math.min

/** 画面のタイムラインの 1 行。足どりに、その行に添えて見せるできごとを付けたもの。 */
data class TraceRow(
  val trace: DayTrace,
  val photos: List<Photo> = emptyList(),
  val notes: List<Note> = emptyList(),
  /** 就寝・起床、日の出・日の入り、雨の降り始めとやみ。時刻の順。 */
  val marks: List<TimeMark> = emptyList(),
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
   * その日の行。写真・一言・時刻の点（就寝と起床、日の出と日の入り、雨の降り始めとやみ）を、時刻を含む行に添える（[attach]）。
   * 点のできごとは行の中に添えるだけで、滞在の途中にあっても滞在を 2 行に割らない。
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
    val placed = attach(shown, sorted)
    val moving = Exercises.attach(shown, exercises.sortedBy { it.startMs }, timeline.startMs, timeline.endMs)
    return DayRows(shown.indices.map { TraceRow(shown[it], photos[it], notes[it], placed[it], moving[it]) })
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
