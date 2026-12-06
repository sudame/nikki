package net.sudame.nikki.core

/** 滞在か移動の区間。 */
sealed interface Segment {
  val startMs: Long
  val endMs: Long
}

/** 同じ場所にいた区間。中心は区間の点の平均。 */
data class Stay(
  override val startMs: Long,
  override val endMs: Long,
  val latitude: Double,
  val longitude: Double,
  val points: List<LocationPoint>,
) : Segment

/** 滞在と滞在の間の区間。[path] は前後の滞在の端の点も含めた経路。 */
data class Move(
  override val startMs: Long,
  override val endMs: Long,
  val path: List<LocationPoint>,
) : Segment {
  val distanceM: Double get() = Geo.pathLengthM(path)
}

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
)

object StayDetector {
  /**
   * 時刻順に並べた点を、滞在と移動の区間に分ける。
   * 区間は時刻順に並び、隣り合う区間の端はつながっている。
   */
  fun segments(
    points: List<LocationPoint>,
    rules: StayRules = StayRules(),
  ): List<Segment> {
    val usable = points.filter { it.accuracyM <= rules.maxAccuracyM }.sortedBy { it.timeMs }
    if (usable.isEmpty()) return emptyList()
    val stays = mergeNeighbors(findStays(usable, rules), usable, rules)
    return withMoves(stays, usable)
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
  ): List<Segment> {
    val segments = mutableListOf<Segment>()
    var cursor: LocationPoint? = null
    var index = 0
    for (stay in stays) {
      val before = mutableListOf<LocationPoint>()
      cursor?.let { before += it }
      while (index < points.size && points[index].timeMs < stay.startMs) before += points[index++]
      before += stay.points.first()
      val startMs = cursor?.timeMs ?: before.first().timeMs
      if (before.size >= 2 && startMs < stay.startMs) segments += Move(startMs, stay.startMs, before)
      segments += stay
      while (index < points.size && points[index].timeMs <= stay.endMs) index++
      cursor = stay.points.last()
    }
    val after = mutableListOf<LocationPoint>()
    cursor?.let { after += it }
    while (index < points.size) after += points[index++]
    if (after.size >= 2) segments += Move(after.first().timeMs, after.last().timeMs, after)
    return segments
  }
}
