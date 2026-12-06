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
    return PlaceCandidate(name, at.latitude, at.longitude, type = "カフェ")
  }

  @Test
  fun `近い順に並べて距離を付ける`() {
    val ranked = PlaceCandidates.rank(center.latitude, center.longitude, listOf(candidate("遠い店", 120.0), candidate("近い店", 30.0)))
    assertEquals(listOf("近い店", "遠い店"), ranked.map { it.candidate.name })
    assertEquals(30.0, ranked.first().distanceM, 1.0)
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
