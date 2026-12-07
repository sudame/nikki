package net.sudame.nikki.core

import kotlin.math.abs
import kotlin.math.min

/** 画面のタイムラインの 1 行。足どりに、その行に添えて見せるできごとを付けたもの。 */
data class TraceRow(
  val trace: DayTrace,
  val photos: List<Photo> = emptyList(),
  val notes: List<Note> = emptyList(),
  val sleep: List<SleepMark> = emptyList(),
) {
  val startMs: Long get() = trace.startMs
  val endMs: Long get() = trace.endMs

  /**
   * この行の足どりの始まりを指す一言。行のシートで書き換えるのはこれだけにする。
   * 行には、行にしなかった記録なしを指す一言なども添えるので、最初の一言がこの行の一言とは限らない。
   */
  val ownNote: Note? get() = notes.firstOrNull { it.atMs == startMs }
}

/** 画面に並べる行と、どの行にも添えられなかったできごと。行が 1 つもない日だけ、できごとが残る。 */
data class DayRows(
  val rows: List<TraceRow>,
  val loosePhotos: List<Photo> = emptyList(),
  val looseNotes: List<Note> = emptyList(),
  val looseSleep: List<SleepMark> = emptyList(),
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

  /** その日の行。写真・一言・就寝と起床を、時刻を含む行に添える（[attach]）。 */
  fun of(
    timeline: DayTimeline,
    sleep: List<SleepMark>,
  ): DayRows {
    val shown = shown(timeline.traces)
    if (shown.isEmpty()) return DayRows(emptyList(), timeline.photos, timeline.notes, sleep)
    val photos = attach(shown, timeline.photos)
    val notes = attach(shown, timeline.notes)
    val marks = attach(shown, sleep)
    return DayRows(shown.indices.map { TraceRow(shown[it], photos[it], notes[it], marks[it]) })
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
