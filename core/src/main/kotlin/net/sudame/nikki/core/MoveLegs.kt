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
   * [move] を区切りに分ける。[events] は動きの知らせ（移動の外のものを含んでよい）、[steps] は歩数の記録。
   * 止まっていた知らせ（STILL）は区切りにせず、同じ動きに挟まれていればその区切りに、違う動きの間なら半分ずつ前後に入れる。
   * 知らせがなければ、移動の全体を 1 つの区切りとし、速さと歩数で手段を決める。
   */
  fun split(
    move: Move,
    events: List<ActivityEvent>,
    steps: List<StepSample>,
  ): List<Leg> {
    if (move.path.isEmpty()) {
      val count = Steps.between(steps, move.startMs, move.endMs)
      return listOf(Leg(move.startMs, move.endMs, MoveModes.fromSpeed(0.0, move.endMs - move.startMs, count), emptyList(), count))
    }
    val runs = absorbShort(runs(move, events), keepFirst = move.afterGap, keepLast = move.beforeGap)
    val ends = listOf(positionAt(move.path, move.startMs), positionAt(move.path, move.endMs))
    if (runs.isEmpty()) return listOf(leg(move, ends[0], ends[1], null, steps))
    val times = runs.zipWithNext { a, b -> (a.endMs + b.startMs) / 2 }
    // 移動の両端も、日の境目で切った移動では点の空きの途中に来る
    val gaps = listOf(gapAt(move.path, move.startMs)) + times.map { gapAt(move.path, it) } + gapAt(move.path, move.endMs)
    val inner =
      times.mapIndexed { i, t ->
        // 同じ点の空きに境目や移動の端が 2 つ以上あれば、寄せると経路が行って戻るので、時刻で割って補う
        val gap = gaps[i + 1]
        val shared = gap != null && (gaps[i] == gap || gaps[i + 2] == gap)
        if (shared) positionAt(move.path, t) else boundary(move.path, t, runs[i].kind, runs[i + 1].kind)
      }
    val bounds = listOf(ends[0]) + inner + ends[1]
    val legs = runs.mapIndexed { i, run -> leg(move, bounds[i], bounds[i + 1], run.kind, steps) }
    // 速さで手段を直した結果、隣と同じ手段になった区切りはまとめる
    val merged =
      legs.fold(mutableListOf<Leg>()) { merged, leg ->
        val last = merged.lastOrNull()
        if (last != null && last.mode == leg.mode) {
          merged[merged.lastIndex] = withSpan(move, last.path.first(), leg.path.last(), leg.mode, steps)
        } else {
          merged += leg
        }
        merged
      }
    // 区切りの歩数の和を、移動の歩数にそろえる
    val counts = Steps.split(steps, merged.map { it.startMs to it.endMs })
    return merged.mapIndexed { i, leg -> leg.copy(steps = counts[i]) }
  }

  /**
   * 点と点の間がこれより空いていたら、その間を同じ速さで進んだとはみなさない。
   * 動いている間は 1 分おきに点を取るが、地下鉄に乗っている間や駅で待つ間は点が取れない。
   */
  private const val GAP_MS = 2 * 60_000L

  /**
   * 点の間がこれ以下の区切りでは、速さの中央値が 1 つか 2 つの間の速さそのものになり、ほかの間で進んだ道のりを見落とす。
   * 3 つ以上あれば、知らせの遅れで端に混じった乗り物の 1〜2 分は中央値に効かない。
   */
  private const val MAX_SPARSE_INTERVALS = 2

  /** 歩きか走りの動き。知らせのない時間もこちらに数える。 */
  private fun onFoot(kind: ActivityKind?): Boolean = kind == null || kind == ActivityKind.MOVING || kind == ActivityKind.WALKING || kind == ActivityKind.RUNNING

  /**
   * [before] の動きから [after] の動きへ変わる時刻 [timeMs] の位置。
   * 点の空いた間に境目があれば、その間に進んだ分は乗り物の方で進んだとみなし、境目を乗り物の側の端に寄せる。
   * 地下鉄の駅へ歩いて入り、地上に出てから点が取れたとき、徒歩の区切りに電車で進んだ道のりを入れないためである。
   */
  private fun boundary(
    path: List<LocationPoint>,
    timeMs: Long,
    before: ActivityKind,
    after: ActivityKind,
  ): LocationPoint {
    val at = positionAt(path, timeMs)
    val next = gapAt(path, timeMs) ?: return at
    val a = path[next - 1]
    val b = path[next]
    return when {
      onFoot(before) && !onFoot(after) -> a.copy(timeMs = timeMs)
      !onFoot(before) && onFoot(after) -> b.copy(timeMs = timeMs)
      else -> at
    }
  }

  /** [timeMs] が [GAP_MS] より空いた 2 点の間にあれば、後ろの点の位置。点の上か、空きの外なら null。 */
  private fun gapAt(
    path: List<LocationPoint>,
    timeMs: Long,
  ): Int? {
    val next = path.indexOfFirst { it.timeMs >= timeMs }
    if (next <= 0 || path[next].timeMs == timeMs) return null
    return next.takeIf { path[next].timeMs - path[next - 1].timeMs > GAP_MS }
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
  private fun absorbShort(
    runs: List<Run>,
    keepFirst: Boolean = false,
    keepLast: Boolean = false,
  ): List<Run> {
    var list = joinSame(runs)
    while (list.size > 1) {
      // 記録なしに接する端の動きは、短くても吸い込まない。記録なしの直後に駅へ歩いた 2 分を乗り物の区切りに入れると、乗る前の点が見えなくなる
      val kept = setOfNotNull(0.takeIf { keepFirst }, list.lastIndex.takeIf { keepLast })
      val i = list.indices.filter { it !in kept && list[it].length < MIN_LEG_MS }.minByOrNull { list[it].length } ?: break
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

  /** [from] の位置から [to] の位置までの区切り。手段は [kind] と速さから決める。 */
  private fun leg(
    move: Move,
    from: LocationPoint,
    to: LocationPoint,
    kind: ActivityKind?,
    steps: List<StepSample>,
  ): Leg {
    val path = pathBetween(move.path, from, to)
    val count = Steps.between(steps, from.timeMs, to.timeMs)
    val distanceM = Geo.pathLengthM(path)
    val durationMs = to.timeMs - from.timeMs
    // 記録なしに接する端の区切りは、記録なしで切られて短く、点もまばらになりやすい。点の間が少なく中央値が意味を持たなければ、
    // 道のりと時間の平均が速すぎても、歩きや走りにしない。点の多い区切りや真ん中の区切りは、知らせの遅れで混じった乗り物の分に引きずられないよう中央値で見る
    val atGap = (move.afterGap && from.timeMs == move.startMs) || (move.beforeGap && to.timeMs == move.endMs)
    val sparse = path.zipWithNext().count { (a, b) -> b.timeMs > a.timeMs } <= MAX_SPARSE_INTERVALS
    val speed =
      if (atGap && sparse && durationMs > 0) max(typicalSpeed(path), distanceM / (durationMs / 1000.0)) else typicalSpeed(path)
    val mode = MoveModes.of(kind, distanceM, durationMs, speed, count)
    return Leg(from.timeMs, to.timeMs, mode, path, count)
  }

  private fun withSpan(
    move: Move,
    from: LocationPoint,
    to: LocationPoint,
    mode: MoveMode,
    steps: List<StepSample>,
  ): Leg = Leg(from.timeMs, to.timeMs, mode, pathBetween(move.path, from, to), Steps.between(steps, from.timeMs, to.timeMs))

  /** 両端の位置 [from] と [to] の間に、その間の時刻の点を並べる。 */
  private fun pathBetween(
    path: List<LocationPoint>,
    from: LocationPoint,
    to: LocationPoint,
  ): List<LocationPoint> = listOf(from) + path.filter { it.timeMs > from.timeMs && it.timeMs < to.timeMs } + to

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
