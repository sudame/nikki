package net.sudame.nikki.core

/** 滞在の近くにある店や施設。場所の名前を選ぶ候補として出す。 */
data class PlaceCandidate(
  val name: String,
  val latitude: Double,
  val longitude: Double,
  /** Google の場所 ID。選んだ候補の施設を覚えておくのに使う。 */
  val placeId: String? = null,
  /** 「カフェ」「駅」などの種類。分からなければ null。 */
  val type: String? = null,
)

/** 候補と、滞在の中心からの距離。 */
data class RankedCandidate(
  val candidate: PlaceCandidate,
  val distanceM: Double,
)

object PlaceCandidates {
  /** 滞在の中心から近い順に並べる。同じ名前は近いほうだけを残す。 */
  fun rank(
    latitude: Double,
    longitude: Double,
    candidates: List<PlaceCandidate>,
  ): List<RankedCandidate> =
    candidates
      .filter { it.name.isNotBlank() }
      .map { RankedCandidate(it, Geo.distanceM(latitude, longitude, it.latitude, it.longitude)) }
      .sortedBy { it.distanceM }
      .distinctBy { it.candidate.name }
}
