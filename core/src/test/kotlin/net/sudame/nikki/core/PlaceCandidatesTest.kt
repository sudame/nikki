package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceCandidatesTest {
  private val center = point(0)

  private fun candidate(
    name: String,
    northM: Double,
  ): PlaceCandidate {
    val at = point(0, northM = northM)
    return PlaceCandidate(ShownOnly(name), at.latitude, at.longitude, type = "カフェ")
  }

  @Test
  fun `近い順に並べて距離を付ける`() {
    val ranked = PlaceCandidates.rank(center.latitude, center.longitude, listOf(candidate("遠い店", 120.0), candidate("近い店", 30.0)))
    assertEquals(listOf("近い店", "遠い店"), ranked.map { it.candidate.name.forScreen })
    assertEquals(30.0, ranked.first().distanceM, 1.0)
  }

  private fun station(
    name: String,
    northM: Double,
  ): PlaceCandidate {
    val at = point(0, northM = northM)
    return PlaceCandidate(ShownOnly(name), at.latitude, at.longitude, placeId = name, types = listOf("train_station", "transit_station"))
  }

  @Test
  fun `駅の中の売店より、少し離れた駅を当てる`() {
    val kiosk = candidate("見本の売店", 5.0).copy(placeId = "kiosk")
    val picked = PlaceCandidates.best(center.latitude, center.longitude, listOf(kiosk, station("見本の駅", 90.0)))
    assertEquals("見本の駅", picked?.name?.forScreen)
  }

  @Test
  fun `遠すぎる駅は当てず、近くの施設を当てる`() {
    val cafe = candidate("見本の喫茶店", 20.0).copy(placeId = "cafe")
    assertEquals("見本の喫茶店", PlaceCandidates.best(center.latitude, center.longitude, listOf(cafe, station("見本の駅", 300.0)))?.name?.forScreen)
  }

  @Test
  fun `場所 ID のない施設は選ばず、次に近い施設を選ぶ`() {
    val noId = candidate("場所 ID のない店", 5.0)
    val withId = candidate("見本の喫茶店", 20.0).copy(placeId = "cafe")
    assertEquals("見本の喫茶店", PlaceCandidates.best(center.latitude, center.longitude, listOf(noId, withId))?.name?.forScreen)
  }

  @Test
  fun `乗り場全般（バス停など）は駅として優先しない`() {
    val at = point(0, northM = 50.0)
    val busStop = PlaceCandidate(ShownOnly("見本のバス停"), at.latitude, at.longitude, placeId = "bus", types = listOf("bus_stop", "transit_station"))
    val cafe = candidate("見本の喫茶店", 5.0).copy(placeId = "cafe")
    assertEquals("見本の喫茶店", PlaceCandidates.best(center.latitude, center.longitude, listOf(busStop, cafe))?.name?.forScreen)
  }

  @Test
  fun `近くに何もなければ当てない`() {
    assertEquals(null, PlaceCandidates.best(center.latitude, center.longitude, listOf(candidate("遠い店", 100.0))))
  }

  @Test
  fun `候補の並びでも、近くの駅を先に出す`() {
    val ranked = PlaceCandidates.rank(center.latitude, center.longitude, listOf(candidate("見本の売店", 5.0), station("見本の駅", 90.0)))
    assertEquals(listOf("見本の駅", "見本の売店"), ranked.map { it.candidate.name.forScreen })
  }

  @Test
  fun `同じ名前は近いほうだけを残し、名前のないものは外す`() {
    val ranked =
      PlaceCandidates.rank(
        center.latitude,
        center.longitude,
        listOf(candidate("見本の店", 80.0), candidate("見本の店", 20.0), candidate(" ", 10.0)),
      )
    assertEquals(1, ranked.size)
    assertEquals(20.0, ranked.single().distanceM, 1.0)
  }
}
