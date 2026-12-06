package net.sudame.nikki.core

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

/** 動いていた足どり。[path] は前後の足どりの端の点も含めた経路。 */
data class Move(
  override val startMs: Long,
  override val endMs: Long,
  val path: List<LocationPoint>,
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
   * 前後で場所が変わっていれば、空きの間は移動にせず記録なしにする（[StayRules.gapMs]）。
   * 何時間も点が取れなかった間を、平均の速さから乗り物の移動として出さないためである。
   */
  fun traces(
    points: List<LocationPoint>,
    rules: StayRules = StayRules(),
  ): List<Trace> {
    val usable = points.filter { it.accuracyM <= rules.maxAccuracyM }.sortedBy { it.timeMs }
    if (usable.isEmpty()) return emptyList()
    val stays = mergeNeighbors(findStays(usable, rules), usable, rules)
    return withMoves(stays, usable, rules)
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
  ): List<Trace> {
    val traces = mutableListOf<Trace>()
    var cursor: LocationPoint? = null
    var index = 0
    for (stay in stays) {
      val before = mutableListOf<LocationPoint>()
      cursor?.let { before += it }
      while (index < points.size && points[index].timeMs < stay.startMs) before += points[index++]
      before += stay.points.first()
      traces += between(before, rules)
      traces += stay
      while (index < points.size && points[index].timeMs <= stay.endMs) index++
      cursor = stay.points.last()
    }
    val after = mutableListOf<LocationPoint>()
    cursor?.let { after += it }
    while (index < points.size) after += points[index++]
    traces += between(after, rules)
    return traces
  }

  /** 滞在と滞在の間の点 [path] を、移動と記録なしに分ける。点の空きが記録なしに当たらなければ、全体で 1 つの移動になる。 */
  private fun between(
    path: List<LocationPoint>,
    rules: StayRules,
  ): List<Trace> {
    if (path.isEmpty()) return emptyList()
    val traces = mutableListOf<Trace>()
    var from = 0
    for (i in 1 until path.size) {
      val a = path[i - 1]
      val b = path[i]
      if (!lost(a, b, rules)) continue
      traces += moveOf(path.subList(from, i))
      traces += Gap(a.timeMs, b.timeMs, a, b)
      from = i
    }
    traces += moveOf(path.subList(from, path.size))
    return traces.filterNot { it is Move && it.endMs <= it.startMs }
  }

  private fun moveOf(path: List<LocationPoint>): Move = Move(path.first().timeMs, path.last().timeMs, path)

  /** 2 つの点の間で記録が抜けていたか。長く空き、乗り物で動き続けていたとみなせるほど速く離れていなければ、抜けていたとする。 */
  private fun lost(
    a: LocationPoint,
    b: LocationPoint,
    rules: StayRules,
  ): Boolean {
    val ms = b.timeMs - a.timeMs
    if (ms <= rules.gapMs) return false
    return Geo.distanceM(a, b) / (ms / 1000.0) < rules.gapTravelMps
  }
}
