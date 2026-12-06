package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class RailNetworkTest {
  private val fixture =
    RailFixture().apply {
      val a = line("甲線", straightLine(0.0 to 0.0, 0.0 to 4000.0), straightLine(0.0 to 4020.0, 0.0 to 8000.0))
      station("一", a, 0.0, 0.0)
      station("二", a, 0.0, 8000.0)
      val b = line("乙線", straightLine(-3000.0 to 8200.0, 3000.0 to 8200.0))
      station("二", b, 0.0, 8200.0)
      station("三", b, 3000.0, 8200.0)
    }
  private val network = fixture.build("N02-99")

  private fun named(
    name: String,
    line: String,
  ) = network.stations.first { it.name == name && network.lines[it.line].name == line }

  @Test
  fun `書き出した形式を読む`() {
    assertEquals("N02-99", network.source)
    assertEquals(listOf("甲線", "乙線"), network.lines.map { it.name })
    assertEquals(listOf("一", "二", "二", "三"), network.stations.map { it.name })
    assertEquals(listOf(0, 1, 2, 3), network.stations.map { it.id })
    assertEquals(2, network.stationsOf(0).size)
  }

  @Test
  fun `形式が違えば読まない`() {
    assertThrows(IOException::class.java) { RailNetwork.read(ByteArrayInputStream("XXXX".toByteArray())) }
  }

  @Test
  fun `近くの駅を探す`() {
    val origin = point(0, 0.0, 8100.0)
    assertEquals(setOf("甲線", "乙線"), network.stationsNear(origin.latitude, origin.longitude, 150.0).map { network.lines[it.line].name }.toSet())
    assertTrue(network.stationsNear(origin.latitude, origin.longitude, 50.0).isEmpty())
  }

  @Test
  fun `歩いて乗り換えられる駅を探す`() {
    assertEquals(listOf(named("二", "乙線")), network.transfers(named("二", "甲線")))
    assertTrue(network.transfers(named("一", "甲線")).isEmpty())
  }

  @Test
  fun `途切れた線をつないで線路に沿った道のりを出す`() {
    val track = network.track(named("一", "甲線"), named("二", "甲線"))!!
    assertEquals(8000.0, track.lengthM, 50.0)
    assertEquals(track.latitudes.size, track.longitudes.size)
  }

  @Test
  fun `違う路線の駅の間に線路はない`() {
    assertNull(network.track(named("一", "甲線"), named("三", "乙線")))
  }
}
