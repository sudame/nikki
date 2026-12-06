package net.sudame.nikki.core

/**
 * 過去の記録に一度もない場所に来た滞在（はじめて来た場所）を見分ける。判定は端末の中の点だけで行う。
 *
 * 滞在の中心から [NEAR_M] 以内に、滞在に入る [APPROACH_MS] より前の点が 1 つでもあれば、前に来たことがある。
 * 滞在した点だけでなく、移動中に前を通った点も数える。取り込んだ Google のタイムラインの点も数える。
 * 名前付きの場所に当たった滞在は、滞在の中心ではなくその場所の中心で決める。同じ場所の滞在でも、中心は毎回少しずれるためである。
 */
object FirstVisit {
  /**
   * 同じ場所とみなす、中心からの距離。名前付きの場所の範囲（30m）に、街なかの位置の誤差（20m ほど）を足した。
   * Jev に送る過去の滞在の日数（`PastStays.RADIUS_M`）と同じ広さにそろえる。
   */
  const val NEAR_M = 50.0

  /** これより精度の悪い点は数えない。滞在の判定の半径（100m）より大きくずれた点では、そこにいたと言えない。 */
  const val MAX_ACCURACY_M = 100f

  /**
   * 滞在に入る直前のこの間の点は数えない。歩いて近づいたときの点は、同じ訪れの一部だからである。
   * 動いている間は 1 分おきに点を取るので、10 分あれば近づく道のりは収まる。
   */
  const val APPROACH_MS = 10 * 60_000L

  /**
   * 記録の最初の点からこの間の滞在には、印を付けない。
   * 記録を始めたばかりの頃は、自宅も職場も「はじめて」になってしまうためである。
   * 月に 1 度ほど行く場所までが一度は記録に入るよう、30 日とした。
   */
  const val SETTLING_MS = 30L * 24 * 3_600_000L

  /** 前に来たかを確かめる問い。[bounds] の中の、[beforeMs] より前の点を読んで [matches] で確かめる。 */
  data class Probe(
    val latitude: Double,
    val longitude: Double,
    val radiusM: Double,
    val beforeMs: Long,
  ) {
    val bounds: Bounds get() = Bounds.around(latitude, longitude, radiusM)

    fun matches(point: LocationPoint): Boolean =
      point.timeMs < beforeMs &&
        point.accuracyM <= MAX_ACCURACY_M &&
        Geo.distanceM(latitude, longitude, point.latitude, point.longitude) <= radiusM
  }

  /**
   * [stay] がはじめての場所かを確かめる問い。[firstRecordMs] は記録（取り込んだ分を含む）のいちばん古い点の時刻。
   * 記録の最初の [SETTLING_MS] の間の滞在なら、判定しないので null。
   * [dayStartMs] はタイムラインの日の始まり。日をまたぐ滞在は始まりがここに切り詰められて渡るので、その前の点はすべて同じ滞在か前の訪れとして数える。
   * 4 時の直前に始まった滞在が、次の日でも「はじめて」にならないためである。
   */
  fun probe(
    stay: Stay,
    place: KnownPlace?,
    firstRecordMs: Long?,
    dayStartMs: Long? = null,
  ): Probe? {
    if (firstRecordMs == null || stay.startMs < firstRecordMs + SETTLING_MS) return null
    val clipped = dayStartMs != null && stay.startMs <= dayStartMs
    val beforeMs = if (clipped) stay.startMs else stay.startMs - APPROACH_MS
    return if (place != null) {
      Probe(place.latitude, place.longitude, maxOf(place.radiusM, NEAR_M), beforeMs)
    } else {
      Probe(stay.latitude, stay.longitude, NEAR_M, beforeMs)
    }
  }

  /** [earlier] のどれも [probe] に当たらなければ、はじめての場所。並びは問わない。 */
  fun isFirst(
    probe: Probe,
    earlier: Iterable<LocationPoint>,
  ): Boolean = earlier.none(probe::matches)
}
