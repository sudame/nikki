package net.sudame.nikki.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Health Connect の睡眠の記録（SleepSessionRecord）1 件。 */
data class SleepSpan(
  val startMs: Long,
  val endMs: Long,
)

/** Sleep API の判定の結果。 */
enum class SleepStatus {
  SUCCESSFUL,

  /** 眠りは見つけたが、前後のデータが欠けていて時刻があやしい。 */
  MISSING_DATA,

  /** 眠りを見つけられなかった。 */
  NOT_DETECTED,
}

/** Sleep API が知らせた眠りの区間（SleepSegmentEvent）1 件。 */
data class SleepSegment(
  val startMs: Long,
  val endMs: Long,
  val status: SleepStatus,
)

enum class SleepMarkKind {
  BED,
  WAKE,
}

/** タイムラインに置く、就寝か起床の時刻の点。[sleptMs] は起床の点だけに入る、その眠りで眠っていた長さ。 */
data class SleepMark(
  val timeMs: Long,
  val kind: SleepMarkKind,
  val sleptMs: Long? = null,
)

/** 就寝と起床の点を、タイムラインの区間に割り当てた結果。[placed] は区間と同じ順に並ぶ。 */
data class SleepSlots(
  val placed: List<List<SleepMark>>,
  val loose: List<SleepMark>,
)

/**
 * 睡眠の記録から、就寝と起床の点を作る。
 *
 * Health Connect には複数のアプリが同じ夜を書くことがあるので、重なる記録は 1 つの眠りにまとめる。
 * Sleep API の眠りは、Health Connect の眠り（30 分以上のもの）と重ならず、つなぐほど近くもないものだけ使う。
 * Health Connect に 30 分に満たない記録しかない夜は、短い記録で一晩分を消さないよう Sleep API の眠りを使う。
 * 点はその時刻を含む日にだけ出すので、4 時をまたいでも切り分けない。
 */
object Sleep {
  /** 眠りと眠りのすき間がこれ以下なら、夜中に少し起きただけとみなして 1 つの眠りにする。 */
  const val JOIN_GAP_MS = 60 * 60_000L

  /** これより短い眠りは、うたた寝とみなして出さない。昼寝はこれ以上なら出す。 */
  const val MIN_SLEEP_MS = 30 * 60_000L

  /** 日の範囲の外の記録も読んで眠りをまとめる幅。日の境目でまとめ方が変わらないようにする。 */
  const val MARGIN_MS = 24 * 3_600_000L

  private class Session(
    val startMs: Long,
    val endMs: Long,
    val sleptMs: Long,
  ) {
    /** 重なるか、すき間が [JOIN_GAP_MS] 以下で、同じ眠りの続きとみなせるか。 */
    fun near(other: Session) = startMs <= other.endMs + JOIN_GAP_MS && endMs >= other.startMs - JOIN_GAP_MS
  }

  /** [fromMs] から [toMs] まで（終わりは含まない）の就寝と起床の点を、時刻の順に返す。 */
  fun marks(
    health: List<SleepSpan>,
    device: List<SleepSegment>,
    fromMs: Long,
    toMs: Long,
  ): List<SleepMark> {
    val fromHealth = sessions(health)
    val fromDevice =
      sessions(device.filter { it.status == SleepStatus.SUCCESSFUL }.map { SleepSpan(it.startMs, it.endMs) })
        .filter { d -> fromHealth.none { it.near(d) } }
    return (fromHealth + fromDevice)
      .flatMap { listOf(SleepMark(it.startMs, SleepMarkKind.BED), SleepMark(it.endMs, SleepMarkKind.WAKE, it.sleptMs)) }
      .filter { it.timeMs in fromMs until toMs }
      .sortedBy { it.timeMs }
  }

  /** 重なる記録と、すき間の短い記録を 1 つの眠りにまとめる。眠っていた長さには、重なりもすき間も数えない。 */
  private fun sessions(spans: List<SleepSpan>): List<Session> {
    val result = mutableListOf<Session>()
    var start = 0L
    var end = 0L
    var slept = 0L
    var open = false
    for (span in spans.filter { it.endMs > it.startMs }.sortedBy { it.startMs }) {
      if (open && span.startMs <= end + JOIN_GAP_MS) {
        slept += span.endMs - max(span.startMs, end).coerceAtMost(span.endMs)
        end = max(end, span.endMs)
        continue
      }
      if (open) result += Session(start, end, slept)
      start = span.startMs
      end = span.endMs
      slept = span.endMs - span.startMs
      open = true
    }
    if (open) result += Session(start, end, slept)
    return result.filter { it.sleptMs >= MIN_SLEEP_MS }
  }

  /**
   * 点を、時刻を含む区間に入れる（写真や一言と同じ規則）。境目ちょうどの時刻は、その時刻に始まる区間に入れる。
   * 区間と区間のすき間に落ちた点は、時刻のいちばん近い区間に入れる。区間が 1 つもなければ [SleepSlots.loose] に残す。
   */
  fun assign(
    entries: List<Entry>,
    marks: List<SleepMark>,
  ): SleepSlots {
    if (entries.isEmpty()) return SleepSlots(emptyList(), marks)
    val placed = List(entries.size) { mutableListOf<SleepMark>() }
    for (mark in marks) {
      val t = mark.timeMs
      val inside = entries.indexOfLast { t >= it.startMs && t <= it.endMs }
      val index = if (inside >= 0) inside else entries.indices.minBy { min(abs(entries[it].startMs - t), abs(entries[it].endMs - t)) }
      placed[index] += mark
    }
    return SleepSlots(placed, emptyList())
  }
}
