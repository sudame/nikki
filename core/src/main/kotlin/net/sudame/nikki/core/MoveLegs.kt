package net.sudame.nikki.core

import kotlin.math.max
import kotlin.math.min

/**
 * 1 つの移動のうち、同じ手段で進んだひと続きの区切り。
 * [path] は区切りの中の点で、両端には境目の時刻の位置を補ってある。隣り合う区切りの道のりを足すと移動の道のりになる。
 */
data class Leg(
  val startMs: Long,
  val endMs: Long,
  val mode: MoveMode,
  val path: List<LocationPoint>,
  val steps: Long,
  /** 推測した電車の路線。推測できなければ null。 */
  val rail: RailRoute? = null,
) {
  val distanceM: Double get() = Geo.pathLengthM(path)

  /** 「徒歩」「電車（銀座線）」。 */
  val label: String get() = rail?.let { "${mode.label}（${it.label}）" } ?: mode.label
}

/**
 * 移動を、動きの知らせが変わるところで区切りに分ける。
 * 徒歩で駅へ行き、電車に乗り、また歩くような移動を、いちばん長く続いた動きだけでまとめないためである。
 */
object MoveLegs {
  /**
   * これより短く続いた動きは、前後の区切りに吸収する。
   * Activity Recognition は、歩いている間に 1〜2 分だけ乗り物と知らせるような、すぐ戻るぶれを出す。
   * 駅の中で乗り換えに歩いた 2 分ほども、別の区切りにせず電車の乗り継ぎとして路線の推測に任せた方がよい。
   */
  private const val MIN_LEG_MS = 3 * 60_000L

  /**
   * [move] を区切りに分ける。[events] は動きの知らせ（区間の外のものを含んでよい）、[steps] は歩数の記録。
   * 止まっていた知らせ（STILL）は区切りにせず、同じ動きに挟まれていればその区切りに、違う動きの間なら半分ずつ前後に入れる。
   * 知らせがなければ、移動の全体を 1 つの区切りとし、速さと歩数で手段を決める。
   */
  fun split(
    move: Move,
    events: List<ActivityEvent>,
    steps: List<StepSample>,
  ): List<Leg> {
    val runs = absorbShort(runs(move, events))
    if (runs.isEmpty()) return listOf(leg(move, move.startMs, move.endMs, null, steps))
    val bounds =
      listOf(move.startMs) +
        runs.zipWithNext { a, b -> (a.endMs + b.startMs) / 2 } +
        move.endMs
    val legs = runs.mapIndexed { i, run -> leg(move, bounds[i], bounds[i + 1], run.kind, steps) }
    // 速さで手段を直した結果、隣と同じ手段になった区切りはまとめる
    return legs.fold(mutableListOf()) { merged, leg ->
      val last = merged.lastOrNull()
      if (last != null && last.mode == leg.mode) {
        merged[merged.lastIndex] = withSpan(move, last.startMs, leg.endMs, leg.mode, steps)
      } else {
        merged += leg
      }
      merged
    }
  }

  /** [kind] の動きが [startMs] から [endMs] まで続いたこと。 */
  private data class Run(
    val kind: ActivityKind,
    val startMs: Long,
    val endMs: Long,
  ) {
    val length: Long get() = endMs - startMs
  }

  /** 知らせを、移動に重なる時間に直す。知らせは次の知らせまで続いたとみなす。止まっていた知らせは除く。 */
  private fun runs(
    move: Move,
    events: List<ActivityEvent>,
  ): List<Run> {
    val sorted = events.sortedBy { it.timeMs }
    return sorted.mapIndexedNotNull { i, event ->
      val until = sorted.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
      val from = max(event.timeMs, move.startMs)
      val to = min(until, move.endMs)
      if (to > from && event.kind != ActivityKind.STILL) Run(event.kind, from, to) else null
    }
  }

  /** 同じ動きが続いたら、間に止まっていた時間があっても 1 つにまとめる。 */
  private fun joinSame(runs: List<Run>): List<Run> =
    runs.fold(mutableListOf()) { joined, run ->
      val last = joined.lastOrNull()
      if (last != null && last.kind == run.kind) joined[joined.lastIndex] = last.copy(endMs = run.endMs) else joined += run
      joined
    }

  /**
   * 短い動きを、いちばん短いものから順に前後へ吸収する。
   * 前後が同じ動きなら 3 つを 1 つにし、違えば長く続いた方に入れる。
   */
  private fun absorbShort(runs: List<Run>): List<Run> {
    var list = joinSame(runs)
    while (list.size > 1) {
      val i = list.indices.filter { list[it].length < MIN_LEG_MS }.minByOrNull { list[it].length } ?: break
      val prev = list.getOrNull(i - 1)
      val next = list.getOrNull(i + 1)
      val into =
        when {
          prev == null -> next!!
          next == null -> prev
          prev.length >= next.length -> prev
          else -> next
        }
      list = joinSame(list.toMutableList().also { it[i] = it[i].copy(kind = into.kind) })
    }
    return list
  }

  private fun leg(
    move: Move,
    from: Long,
    to: Long,
    kind: ActivityKind?,
    steps: List<StepSample>,
  ): Leg {
    val path = pathBetween(move.path, from, to)
    val count = Steps.between(steps, from, to)
    val mode = MoveModes.of(kind, Geo.pathLengthM(path), to - from, typicalSpeed(path), count)
    return Leg(from, to, mode, path, count)
  }

  private fun withSpan(
    move: Move,
    from: Long,
    to: Long,
    mode: MoveMode,
    steps: List<StepSample>,
  ): Leg = Leg(from, to, mode, pathBetween(move.path, from, to), Steps.between(steps, from, to))

  /** [from] から [to] までの点。両端には、その時刻の位置を前後の点から補って置く。 */
  private fun pathBetween(
    path: List<LocationPoint>,
    from: Long,
    to: Long,
  ): List<LocationPoint> {
    if (path.isEmpty()) return emptyList()
    val inside = path.filter { it.timeMs > from && it.timeMs < to }
    return listOf(positionAt(path, from)) + inside + positionAt(path, to)
  }

  /** [timeMs] の位置。前後の点の間をまっすぐ進んだとみなす。経路の外の時刻なら端の点の位置を使う。 */
  private fun positionAt(
    path: List<LocationPoint>,
    timeMs: Long,
  ): LocationPoint {
    val after = path.indexOfFirst { it.timeMs >= timeMs }
    if (after < 0) return path.last().copy(timeMs = timeMs)
    val b = path[after]
    if (b.timeMs == timeMs || after == 0) return b.copy(timeMs = timeMs)
    val a = path[after - 1]
    val r = (timeMs - a.timeMs).toDouble() / (b.timeMs - a.timeMs)
    return LocationPoint(
      timeMs = timeMs,
      latitude = a.latitude + (b.latitude - a.latitude) * r,
      longitude = a.longitude + (b.longitude - a.longitude) * r,
      accuracyM = max(a.accuracyM, b.accuracyM),
    )
  }

  /**
   * 区切りのふだんの速さ（秒速メートル）。点と点の間の速さを、かかった時間で重み付けした中央値とする。
   * 区切りの端に別の動きが少し混じっても、引きずられないようにするためである。
   */
  private fun typicalSpeed(path: List<LocationPoint>): Double {
    val gaps =
      path
        .zipWithNext { a, b -> (b.timeMs - a.timeMs) to Geo.distanceM(a, b) }
        .filter { (ms, _) -> ms > 0 }
        .map { (ms, m) -> ms to m / (ms / 1000.0) }
        .sortedBy { it.second }
    val half = gaps.sumOf { it.first } / 2.0
    var sum = 0L
    for ((ms, speed) in gaps) {
      sum += ms
      if (sum >= half) return speed
    }
    return 0.0
  }
}
