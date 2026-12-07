package net.sudame.nikki.core

/** 滞在の近くにある店や施設。場所の名前を選ぶ候補として出す。名前は Places API の規約で保存できないので、保存する処理に渡せない型で持つ。 */
data class PlaceCandidate(
  val name: ShownOnly,
  val latitude: Double,
  val longitude: Double,
  /** Google の場所 ID。選んだ候補の施設を覚えておくのに使う。 */
  val placeId: String? = null,
  /** Google の種類（`train_station` など）。駅を優先して選ぶのに使う。 */
  val types: List<String> = emptyList(),
  /** 「カフェ」「駅」などの種類。分からなければ null。 */
  val type: String? = null,
  /** Google の主な種類（`cafe` など）。Jev に施設の種類を渡すのに使う。 */
  val primaryType: String? = null,
) {
  val isStation: Boolean get() = types.any { it in STATION_TYPES }

  companion object {
    /** 鉄道の駅の種類。乗り場全般（transit_station）はバス停も含みうるので入れない。 */
    val STATION_TYPES = listOf("train_station", "subway_station", "light_rail_station")
  }
}

/** 候補と、滞在の中心からの距離。 */
data class RankedCandidate(
  val candidate: PlaceCandidate,
  val distanceM: Double,
)

object PlaceCandidates {
  /** 駅はこの距離までなら、ほかの施設より優先する。駅の建物は大きく、駅の地点は滞在の中心から離れがちである。 */
  const val STATION_RADIUS_M = 150.0

  /** 駅でない施設は、この距離までのいちばん近いものを選ぶ。 */
  const val NEAREST_RADIUS_M = 60.0

  /**
   * 候補の並び。駅（[STATION_RADIUS_M] 以内）を先に、そのあとを滞在の中心から近い順に並べる。同じ名前は近いほうだけを残す。
   * 乗り換えで駅にいた滞在に、駅の中の売店の名前が並ばないようにする。
   */
  fun rank(
    latitude: Double,
    longitude: Double,
    candidates: List<PlaceCandidate>,
  ): List<RankedCandidate> =
    candidates
      .filter { it.name.forScreen.isNotBlank() }
      .map { RankedCandidate(it, Geo.distanceM(latitude, longitude, it.latitude, it.longitude)) }
      .sortedWith(compareBy({ !(it.candidate.isStation && it.distanceM <= STATION_RADIUS_M) }, { it.distanceM }))
      .distinctBy { it.candidate.name }

  /**
   * 滞在に自動で当てる施設。[STATION_RADIUS_M] 以内に駅があれば駅を、なければ [NEAREST_RADIUS_M] 以内のいちばん近い施設を選ぶ。
   * どちらもなければ null。名前は使わないので、名前のない候補でもよい。
   */
  fun best(
    latitude: Double,
    longitude: Double,
    candidates: List<PlaceCandidate>,
  ): PlaceCandidate? {
    // 場所 ID のない施設は覚えられないので選ばない
    val measured = candidates.filter { it.placeId != null }.map { it to Geo.distanceM(latitude, longitude, it.latitude, it.longitude) }
    val station = measured.filter { (c, d) -> c.isStation && d <= STATION_RADIUS_M }.minByOrNull { it.second }
    return (station ?: measured.filter { (_, d) -> d <= NEAREST_RADIUS_M }.minByOrNull { it.second })?.first
  }
}
