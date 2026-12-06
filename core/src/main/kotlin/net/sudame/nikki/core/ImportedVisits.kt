package net.sudame.nikki.core

import kotlin.math.max
import kotlin.math.min

/** 取り込んだ Google のタイムラインの滞在。施設の名前を引くために、場所 ID を残しておく。 */
data class ImportedVisit(
  val startMs: Long,
  val endMs: Long,
  val latitude: Double,
  val longitude: Double,
  val placeId: String,
)

object ImportedVisits {
  /** 滞在の中心と、Google の滞在の地点がこれより離れていたら、別の場所とみなす。 */
  private const val MAX_DISTANCE_M = 200.0

  /**
   * nikki の滞在に当たる Google の場所 ID。
   * 時間が重なり、地点が近い Google の滞在のうち、いちばん長く重なったものを選ぶ。なければ null。
   */
  fun placeIdFor(
    stay: Stay,
    visits: List<ImportedVisit>,
  ): String? =
    visits
      .filter { Geo.distanceM(stay.latitude, stay.longitude, it.latitude, it.longitude) <= MAX_DISTANCE_M }
      .map { it to min(stay.endMs, it.endMs) - max(stay.startMs, it.startMs) }
      .filter { (_, overlap) -> overlap > 0 }
      .maxByOrNull { (_, overlap) -> overlap }
      ?.first
      ?.placeId
}
