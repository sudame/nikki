package net.sudame.nikki.core

import kotlin.math.abs

/**
 * 足どり。滞在（[Stay]）・移動（[Move]）・記録なし（[Gap]）のどれか。
 * 足どりは時刻順に並び、重ならず、すき間なく続く。この決まりは足どりにだけかけ、できごと（[Happening]）にはかけない。
 * `android.os.Trace` と名前がぶつかるので、同じファイルで両方を使わない。
 */
sealed interface Trace {
  val startMs: Long
  val endMs: Long
}

/** 同じ場所にいた足どり。中心は点の平均。 */
data class Stay(
  override val startMs: Long,
  override val endMs: Long,
  val latitude: Double,
  val longitude: Double,
  val points: List<LocationPoint>,
) : Trace

/**
 * 動いていた足どり。[path] は前後の足どりの端の点も含めた経路。
 * [afterGap] は記録なしのすぐ後に始まる移動、[beforeGap] は記録なしのすぐ前で終わる移動。その端では、短い動きを隣の区切りに吸い込まない（`MoveLegs`）。
 */
data class Move(
  override val startMs: Long,
  override val endMs: Long,
  val path: List<LocationPoint>,
  val afterGap: Boolean = false,
  val beforeGap: Boolean = false,
) : Trace {
  val distanceM: Double get() = Geo.pathLengthM(path)
}

/**
 * 記録なし。位置が分からない足どり。
 * [before] は記録なしに入る前の最後の点、[after] は抜けた後の最初の点。記録の始まる前や終わった後なら null。
 */
data class Gap(
  override val startMs: Long,
  override val endMs: Long,
  val before: LocationPoint? = null,
  val after: LocationPoint? = null,
) : Trace

/** 滞在を判定するときの数値。実際に使いながら調整する。 */
data class StayRules(
  /** この半径に収まっていれば、同じ場所にいるとみなす。 */
  val radiusM: Double = 100.0,
  /** これより長くいたら滞在とする。 */
  val minStayMs: Long = 10 * 60_000L,
  /** これより精度の悪い点は使わない。 */
  val maxAccuracyM: Float = 200f,
  /** 半径から外れても、この時間のうちに戻ってくれば外れた点を無視して滞在を続ける。 */
  val outlierToleranceMs: Long = 5 * 60_000L,
  /**
   * 外れた点が 1 つだけで、すぐ次の点が戻っていれば、この時間までは外れた点を無視する。
   * 止まっている間は 10 分おきにしか点を取らないので、[outlierToleranceMs] だけでは足りない。
   */
  val loneOutlierToleranceMs: Long = 30 * 60_000L,
  /**
   * 移動の途中で点と点がこれより空いたら、その間は記録なし（[Gap]）とする。
   * 止まっている間も 10 分おきに点を取るので、5 回続けて取れなければ記録が抜けたとみなす。
   * 地下鉄に乗っている間は点が取れないが、1 時間を超えて 1 点も取れない乗車はまれなので、それより短い空きは移動のままにする。
   */
  val gapMs: Long = 60 * 60_000L,
  /**
   * 空きの両端を直線でこの速さ（秒速メートル）より速く離れていれば、[gapMs] を超えても記録なしにせず移動とする。
   * 動いていたという知らせが空きを覆っているときも移動とする（[StayDetector.traces]）。
   * 時速 100km を超えて離れるのは飛行機か新幹線で、途中でどこかに寄る暇もないので、乗り物で動き続けていたとみなせる。
   */
  val gapTravelMps: Double = 100 / 3.6,
)

object StayDetector {
  /**
   * 時刻順に並べた点を、足どりに分ける。
   * 足どりは最初の点から最後の点までをすき間なく覆い、隣り合う足どりの端はつながっている。
   *
   * 点が長く空いても、前後が同じ場所なら滞在は切れない（その間も同じ場所にいたとみなす）。
   * 前後で場所が変わっていれば、空きの間は記録なしにする（[StayRules.gapMs]）。何をしていたか分からない空きを、平均の速さから乗り物の移動として出さないためである。
   * ただし、動いていたという証拠がある空きは移動のままにする。空きの始まりに効いている動きの知らせ（[activities]）が止まっていた（STILL）以外で、
   * 空きの間に止まっていた知らせがないときである。取り込んだ Google の移動の区間は、始まりに手段の知らせを持つので、経路の点がなくても移動のまま残る。
   * 動きの知らせは位置の記録が止まっていても届いて残るので、止まっていた知らせがないことは、動き続けていた証拠になる。
   * 記録なしが続いたら 1 つにまとめる。間に 1 点だけ取れた点は、記録なしの中の手がかりとして捨てる。
   */
  fun traces(
    points: List<LocationPoint>,
    rules: StayRules = StayRules(),
    activities: List<ActivityEvent> = emptyList(),
    nowMs: Long = Long.MAX_VALUE,
  ): List<Trace> {
    val usable = points.filter { it.accuracyM <= rules.maxAccuracyM }.sortedBy { it.timeMs }
    if (usable.isEmpty()) return emptyList()
    val stays = mergeNeighbors(findStays(usable, rules), usable, rules)
    return markEdges(Traces.joinGaps(withMoves(stays, usable, rules, activities.sortedBy { it.timeMs })), nowMs - usable.last().timeMs > rules.gapMs)
  }

  private fun findStays(
    points: List<LocationPoint>,
    rules: StayRules,
  ): List<Stay> {
    val stays = mutableListOf<Stay>()
    var i = 0
    while (i < points.size) {
      val (cluster, lastIndex) = grow(points, i, rules)
      if (cluster.last().timeMs - cluster.first().timeMs >= rules.minStayMs) {
        stays += stayOf(cluster)
        i = lastIndex + 1
      } else {
        i++
      }
    }
    return stays
  }

  /** [start] の点から、半径に収まる点を時刻順に足していく。最後に足した点の位置も返す。 */
  private fun grow(
    points: List<LocationPoint>,
    start: Int,
    rules: StayRules,
  ): Pair<List<LocationPoint>, Int> {
    val cluster = mutableListOf(points[start])
    var latSum = points[start].latitude
    var lonSum = points[start].longitude
    var lastIndex = start
    var k = start + 1
    while (k < points.size) {
      val centerLat = latSum / cluster.size
      val centerLon = lonSum / cluster.size
      val inside = { p: LocationPoint -> Geo.distanceM(centerLat, centerLon, p.latitude, p.longitude) <= rules.radiusM }
      if (!inside(points[k])) {
        val lastIn = cluster.last().timeMs
        val next = points.getOrNull(k + 1)
        val loneReturn = next != null && inside(next) && next.timeMs - lastIn <= rules.loneOutlierToleranceMs
        val back = returnIndex(points, k, lastIn + rules.outlierToleranceMs, inside) ?: if (loneReturn) k + 1 else break
        k = back
      }
      cluster += points[k]
      latSum += points[k].latitude
      lonSum += points[k].longitude
      lastIndex = k
      k++
    }
    return cluster to lastIndex
  }

  /** [from] から [untilMs] までに半径の中へ戻ってくる最初の点。戻らなければ null。 */
  private fun returnIndex(
    points: List<LocationPoint>,
    from: Int,
    untilMs: Long,
    inside: (LocationPoint) -> Boolean,
  ): Int? {
    var m = from + 1
    while (m < points.size && points[m].timeMs <= untilMs) {
      if (inside(points[m])) return m
      m++
    }
    return null
  }

  /**
   * 同じ場所の滞在が続いたら 1 つにまとめる。
   * 間の点がどれも半径の 2 倍より近ければ、離れていないとみなす。
   */
  private fun mergeNeighbors(
    stays: List<Stay>,
    points: List<LocationPoint>,
    rules: StayRules,
  ): List<Stay> {
    val merged = mutableListOf<Stay>()
    for (stay in stays) {
      val prev = merged.lastOrNull()
      if (prev != null && sameSpot(prev, stay, points, rules)) {
        merged[merged.lastIndex] = stayOf(prev.points + stay.points)
      } else {
        merged += stay
      }
    }
    return merged
  }

  private fun sameSpot(
    a: Stay,
    b: Stay,
    points: List<LocationPoint>,
    rules: StayRules,
  ): Boolean {
    if (Geo.distanceM(a.latitude, a.longitude, b.latitude, b.longitude) > rules.radiusM) return false
    return points
      .filter { it.timeMs > a.endMs && it.timeMs < b.startMs }
      .all { Geo.distanceM(a.latitude, a.longitude, it.latitude, it.longitude) <= 2 * rules.radiusM }
  }

  private fun stayOf(cluster: List<LocationPoint>): Stay =
    Stay(
      startMs = cluster.first().timeMs,
      endMs = cluster.last().timeMs,
      latitude = cluster.sumOf { it.latitude } / cluster.size,
      longitude = cluster.sumOf { it.longitude } / cluster.size,
      points = cluster,
    )

  private fun withMoves(
    stays: List<Stay>,
    points: List<LocationPoint>,
    rules: StayRules,
    activities: List<ActivityEvent>,
  ): List<Trace> {
    val traces = mutableListOf<Trace>()
    var cursor: LocationPoint? = null
    var index = 0
    for (stay in stays) {
      val before = mutableListOf<LocationPoint>()
      cursor?.let { before += it }
      while (index < points.size && points[index].timeMs < stay.startMs) before += points[index++]
      before += stay.points.first()
      traces += between(before, rules, activities)
      traces += stay
      while (index < points.size && points[index].timeMs <= stay.endMs) index++
      cursor = stay.points.last()
    }
    val after = mutableListOf<LocationPoint>()
    cursor?.let { after += it }
    while (index < points.size) after += points[index++]
    traces += between(after, rules, activities)
    return traces
  }

  /** 滞在と滞在の間の点 [path] を、移動と記録なしに分ける。点の空きが記録なしに当たらなければ、全体で 1 つの移動になる。 */
  private fun between(
    path: List<LocationPoint>,
    rules: StayRules,
    activities: List<ActivityEvent>,
  ): List<Trace> {
    if (path.isEmpty()) return emptyList()
    val traces = mutableListOf<Trace>()
    var from = 0
    for (i in 1 until path.size) {
      val a = path[i - 1]
      val b = path[i]
      if (!lost(a, b, rules, activities)) continue
      traces += touchingGap(path.subList(from, i), afterGap = from > 0, beforeGap = true)
      traces += Gap(a.timeMs, b.timeMs, a, b)
      from = i
    }
    traces += if (from > 0) touchingGap(path.subList(from, path.size), afterGap = true, beforeGap = false) else moveOf(path)
    return traces.filterNot { it is Move && it.endMs <= it.startMs }
  }

  private fun moveOf(path: List<LocationPoint>): Move = Move(path.first().timeMs, path.last().timeMs, path)

  /**
   * 記録なしに接する移動。記録なしで切られて短くなるので、同じ時刻に並んだ点を 1 つにする（[oneAtATime]）。
   * 切られた短い移動では、ずれた点の飛びが道のりと速さを大きく狂わせ、徒歩を乗り物にしたり、乗る前の駅を見失わせたりする。
   */
  private fun touchingGap(
    path: List<LocationPoint>,
    afterGap: Boolean,
    beforeGap: Boolean,
  ): Move = moveOf(oneAtATime(path)).copy(afterGap = afterGap, beforeGap = beforeGap)

  /**
   * 渡された点の頭と尻の外は、位置が分からない（記録なし）。最初の足どりが移動なら記録なしの後に、最後の足どりが移動なら記録なしの前にあるとする。
   * 記録なしの前の最後の点が、読み込んだ範囲（日の窓の前後）の外にあるかどうかで、記録なしの端の扱いが変わらないようにするためである。
   * ただし尻は、最後の点から「いま」までが記録なしとみなすほど空いているとき（[lostAtEnd]）だけにする。いま続いている移動の尻は、まだ記録が続いていて分からないのではない。
   * 日の窓の端で切った側の印は `Timeline` が外す。
   */
  private fun markEdges(
    traces: List<Trace>,
    lostAtEnd: Boolean,
  ): List<Trace> {
    if (traces.isEmpty()) return traces
    val marked = traces.toMutableList()
    (marked.first() as? Move)?.let { marked[0] = touchingGap(it.path, afterGap = true, beforeGap = it.beforeGap) }
    if (lostAtEnd) (marked.last() as? Move)?.let { marked[marked.lastIndex] = touchingGap(it.path, afterGap = it.afterGap, beforeGap = true) }
    return marked
  }

  /**
   * 同じ時刻に別の位置の点が並んでいたら、前後の点にいちばん近い 1 つだけを残す。
   * 取り込んだ Google のタイムラインでは、移動の区間の端の点と経路の点が、同じ時刻に数百 m〜数 km ずれて入ることがある。
   */
  internal fun oneAtATime(path: List<LocationPoint>): List<LocationPoint> {
    val groups =
      path.fold(mutableListOf<MutableList<LocationPoint>>()) { groups, p ->
        if (groups.lastOrNull()?.first()?.timeMs == p.timeMs) groups.last() += p else groups += mutableListOf(p)
        groups
      }
    val kept = mutableListOf<LocationPoint>()
    for ((i, group) in groups.withIndex()) {
      val before = kept.lastOrNull()
      val after = groups.getOrNull(i + 1)?.first()
      kept += group.minBy { p -> listOfNotNull(before, after).sumOf { Geo.distanceM(it, p) } }
    }
    return kept
  }

  /**
   * 2 つの点の間で記録が抜けていたか。長く空き、動いていた証拠もなく、乗り物で動き続けていたとみなせるほど速く離れてもいなければ、抜けていたとする。
   */
  private fun lost(
    a: LocationPoint,
    b: LocationPoint,
    rules: StayRules,
    activities: List<ActivityEvent>,
  ): Boolean {
    val ms = b.timeMs - a.timeMs
    if (ms <= rules.gapMs) return false
    val speedMps = Geo.distanceM(a, b) / (ms / 1000.0)
    if (speedMps >= rules.gapTravelMps) return false
    val effective = movingEvents(a.timeMs, b.timeMs, activities) ?: return true
    // 自分で記録した知らせは、位置と一緒に止まることがある（電池切れ・強制停止）。最後の知らせが古いまま効き続けないよう、長すぎる空きの証拠にはしない
    if (effective.any { !it.imported } && ms > MAX_RECORDED_EVIDENCE_MS) return true
    return speedMps < effective.minOf { minEvidenceMps(it.kind) }
  }

  /**
   * [fromMs] から [toMs] までずっと動いていたと知らせているなら、その間に効いていた知らせ。そう言えなければ null。
   * 始まりに効いている知らせが動きで、間に止まっていた知らせがないときに、動いていたとみなす。
   * 取り込んだ移動の区間は終わりに止まっていた知らせを持つので、区間が空きを覆っているときだけ証拠になる。
   */
  private fun movingEvents(
    fromMs: Long,
    toMs: Long,
    activities: List<ActivityEvent>,
  ): List<ActivityEvent>? {
    val atStart = activities.lastOrNull { it.timeMs <= fromMs } ?: return null
    val effective = listOf(atStart) + activities.filter { it.timeMs > fromMs && it.timeMs < toMs }
    return effective.takeIf { events -> events.none { it.kind == ActivityKind.STILL } }
  }

  /**
   * 自分で記録した動きの知らせを、空きの間ずっと動いていた証拠と認める空きの長さの上限。
   * 位置が取れない乗り物の乗車（地下鉄、長いトンネルの続く線）は、ふつう 3 時間に収まる。それより長い空きは、電池切れや記録の強制停止で
   * 位置と知らせが一緒に止まり、最後の知らせが残っているだけとみなす。飛行機のような速い移動は、速さの規則（[StayRules.gapTravelMps]）で移動になる。
   */
  private const val MAX_RECORDED_EVIDENCE_MS = 3 * 60 * 60_000L

  /**
   * 動きの知らせを、空きの間ずっと動いていた証拠として認める、空きの両端の直線の速さの下限（秒速メートル）。
   * これより遅ければ、その手段で動き続けていたとは言えない（どこかに寄っていた見込みが高い）ので、知らせがあっても記録なしにする。
   * 空きの間に手段が変わっていれば、いちばん低い下限を使う。
   */
  private fun minEvidenceMps(kind: ActivityKind): Double =
    when (kind) {
      ActivityKind.STILL -> Double.MAX_VALUE

      ActivityKind.WALKING, ActivityKind.RUNNING -> MIN_ON_FOOT_KMH / 3.6

      ActivityKind.ON_BICYCLE -> MIN_BICYCLE_KMH / 3.6

      ActivityKind.IN_VEHICLE, ActivityKind.IN_TRAIN, ActivityKind.IN_BUS, ActivityKind.IN_CAR -> MIN_VEHICLE_KMH / 3.6

      // 手段が分からなければ、徒歩と乗り物のうち低い方の下限を使う
      ActivityKind.MOVING -> minOf(MIN_ON_FOOT_KMH, MIN_VEHICLE_KMH) / 3.6
    }

  /**
   * 徒歩の知らせを証拠と認める速さの下限（時速 km）。ふつうに歩けば時速 4km ほどで、店をのぞいたり回り道をしたりして
   * 直線では半分ほどしか進まなくても時速 2km はある。それをさらに下回れば、歩き続けていたとは言えない。
   * 何時間もかけて数百 m しか離れていない徒歩を、記録なしにするためである。
   */
  private const val MIN_ON_FOOT_KMH = 1.5

  /** 自転車の知らせを証拠と認める速さの下限（時速 km）。のんびり歩くより遅ければ、自転車で動き続けていたとは言えない。 */
  private const val MIN_BICYCLE_KMH = 3.0

  /**
   * 乗り物の知らせを証拠と認める速さの下限（時速 km）。渋滞や乗り換えの待ちを含めても、乗り物で動き続けていれば、直線で歩く速さ（時速 5km）は超える。
   * 取り込んだ電車の 90 分・50km（時速 33km）のような区間は、十分に上回るので移動のまま残る。
   */
  private const val MIN_VEHICLE_KMH = 5.0
}

/** [fromMs] から [toMs] まで（両端を含む）、[spot] にいた。 */
data class SpotSpan(
  val fromMs: Long,
  val toMs: Long,
  val spot: Spot,
)

/** 地点。緯度と経度だけを持つ。 */
data class Spot(
  val latitude: Double,
  val longitude: Double,
)

object Traces {
  /**
   * 移動の経路の点から、これより時刻が離れていれば、どこにいたか分からないとする。
   * 経路が出発と到着の 2 点しかない飛行機のような移動で、途中の何時間もを到着地にいたとみなさないためである。
   */
  const val MAX_PATH_GAP_MS = 30 * 60_000L

  /**
   * [timeMs] にいた地点。[traces] は時刻順に並んだ足どり。
   * 滞在ならその中心、移動なら時刻のいちばん近い経路の点にいたとする。
   * 移動の経路の点が、どれも [MAX_PATH_GAP_MS] より時刻が離れていれば、分からないとして null を返す。
   * 記録なしなら、前後の足どりのうち時刻の近い方の、記録なしに接する端の地点を使う。隣の足どりがなければ [Gap.before]・[Gap.after] を使う。
   * 足どりの外の時刻は、いちばん近い端の足どりで決める。手がかりがなければ null。
   */
  fun spotAt(
    traces: List<Trace>,
    timeMs: Long,
  ): Spot? {
    if (traces.isEmpty()) return null
    val index = traces.indexOfFirst { timeMs <= it.endMs }.let { if (it < 0) traces.lastIndex else it }
    val trace = traces[index]
    val at = timeMs.coerceIn(trace.startMs, trace.endMs)
    if (trace !is Gap) return spotIn(trace, at)
    val prev = traces.getOrNull(index - 1)?.let { spotIn(it, trace.startMs) } ?: trace.before?.let(::spotOf)
    val next = traces.getOrNull(index + 1)?.let { spotIn(it, trace.endMs) } ?: trace.after?.let(::spotOf)
    return if (at - trace.startMs <= trace.endMs - at) prev ?: next else next ?: prev
  }

  /** 滞在か移動の、[timeMs] の地点。記録なしと、経路の点から遠い移動の途中は null。 */
  private fun spotIn(
    trace: Trace,
    timeMs: Long,
  ): Spot? =
    when (trace) {
      is Stay -> {
        Spot(trace.latitude, trace.longitude)
      }

      is Move -> {
        trace.path
          .minByOrNull { abs(it.timeMs - timeMs) }
          ?.takeIf { abs(it.timeMs - timeMs) <= MAX_PATH_GAP_MS }
          ?.let(::spotOf)
      }

      is Gap -> {
        null
      }
    }

  private fun spotOf(point: LocationPoint) = Spot(point.latitude, point.longitude)

  /**
   * 地点の分かる時間を、地点ごとに区切ったもの。[spotAt] が null でない時刻は、どれかの区間に入り、その区間の地点は [spotAt] と同じになる。
   * 滞在は 1 つの区間、移動は経路の点ごとの区間（隣の点との真ん中まで、かつ点から [MAX_PATH_GAP_MS] 以内）、記録なしは前半と後半の 2 つの区間になる。
   * 最初の区間は過去へ、最後の区間は未来へ伸ばす。足どりの外の時刻は、いちばん近い端の足どりで決めるためである。隣り合う区間は端の時刻を共有する。
   */
  fun spotSpans(traces: List<Trace>): List<SpotSpan> {
    val spans = mutableListOf<SpotSpan>()
    traces.forEachIndexed { index, trace ->
      when (trace) {
        is Stay -> {
          spans += SpotSpan(trace.startMs, trace.endMs, Spot(trace.latitude, trace.longitude))
        }

        is Move -> {
          val path = trace.path.sortedBy { it.timeMs }
          path.forEachIndexed { k, point ->
            val fromMs = maxOf(trace.startMs, point.timeMs - MAX_PATH_GAP_MS, path.getOrNull(k - 1)?.let { (it.timeMs + point.timeMs) / 2 } ?: Long.MIN_VALUE)
            val toMs = minOf(trace.endMs, point.timeMs + MAX_PATH_GAP_MS, path.getOrNull(k + 1)?.let { (point.timeMs + it.timeMs) / 2 } ?: Long.MAX_VALUE)
            if (fromMs <= toMs) spans += SpotSpan(fromMs, toMs, spotOf(point))
          }
        }

        is Gap -> {
          val prev = traces.getOrNull(index - 1)?.let { spotIn(it, trace.startMs) } ?: trace.before?.let(::spotOf)
          val next = traces.getOrNull(index + 1)?.let { spotIn(it, trace.endMs) } ?: trace.after?.let(::spotOf)
          val mid = trace.startMs + (trace.endMs - trace.startMs) / 2
          (prev ?: next)?.let { spans += SpotSpan(trace.startMs, mid, it) }
          (next ?: prev)?.let { spans += SpotSpan(mid, trace.endMs, it) }
        }
      }
    }
    if (spans.isEmpty()) return spans
    // 足どりの外の時刻は、端の足どりの地点にいたとする。ただし端の足どりが移動で、端に経路の点がなければ伸ばさない
    val first = spans.first()
    if (first.fromMs == traces.first().startMs) spans[0] = first.copy(fromMs = Long.MIN_VALUE)
    val last = spans.last()
    if (last.toMs == traces.last().endMs) spans[spans.lastIndex] = last.copy(toMs = Long.MAX_VALUE)
    return spans
  }

  /** 続いた記録なしを 1 つにまとめる。前の記録なしの [Gap.before] と、後ろの記録なしの [Gap.after] を残す。 */
  fun joinGaps(traces: List<Trace>): List<Trace> =
    traces.fold(mutableListOf()) { joined, trace ->
      val last = joined.lastOrNull()
      if (last is Gap && trace is Gap) joined[joined.lastIndex] = Gap(last.startMs, trace.endMs, last.before, trace.after) else joined += trace
      joined
    }
}
