package net.sudame.nikki.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
  private const val EARTH_RADIUS_M = 6_371_008.8

  /** 2 点間の大円距離（メートル）。 */
  fun distanceM(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
  ): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dPhi = Math.toRadians(lat2 - lat1)
    val dLambda = Math.toRadians(lon2 - lon1)
    val h = sin(dPhi / 2) * sin(dPhi / 2) + cos(phi1) * cos(phi2) * sin(dLambda / 2) * sin(dLambda / 2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
  }

  fun distanceM(
    a: LocationPoint,
    b: LocationPoint,
  ): Double = distanceM(a.latitude, a.longitude, b.latitude, b.longitude)

  /** 点を順につないだ道のり（メートル）。 */
  fun pathLengthM(points: List<LocationPoint>): Double = points.zipWithNext { a, b -> distanceM(a, b) }.sum()
}
