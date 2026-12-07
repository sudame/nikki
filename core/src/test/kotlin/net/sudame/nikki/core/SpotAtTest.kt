package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotAtTest {
  private val home = still(at(6), at(8), everyMs = 10 * MINUTE)
  private val homeStay = Stay(at(6), at(8), 35.0, 139.0, home)

  private fun spotOf(p: LocationPoint) = Spot(p.latitude, p.longitude)

  @Test
  fun `滞在の間は滞在の中心にいる`() {
    val traces = listOf(homeStay)
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(7)))
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(6)))
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(8)))
  }

  @Test
  fun `移動の間は時刻のいちばん近い経路の点にいる`() {
    val path = listOf(point(at(8), northM = 0.0), point(at(8, 10), northM = 500.0), point(at(8, 20), northM = 1000.0))
    val traces = listOf(homeStay, Move(at(8), at(8, 20), path))
    assertEquals(spotOf(path[1]), Traces.spotAt(traces, at(8, 9)))
    assertEquals(spotOf(path[2]), Traces.spotAt(traces, at(8, 16)))
  }

  @Test
  fun `経路の点から 30 分より離れた移動の途中は、どこにいたか分からない`() {
    // 出発と到着の 2 点しかない 10 時間の移動
    val path = listOf(point(at(8), northM = 0.0), point(at(18), northM = 5_000_000.0))
    val traces = listOf(homeStay, Move(at(8), at(18), path))
    assertEquals(spotOf(path[0]), Traces.spotAt(traces, at(8, 30)))
    assertNull(Traces.spotAt(traces, at(8, 31)))
    assertNull(Traces.spotAt(traces, at(13)))
    assertNull(Traces.spotAt(traces, at(17, 29)))
    assertEquals(spotOf(path[1]), Traces.spotAt(traces, at(17, 30)))
  }

  @Test
  fun `地点の分かる区間は、どの時刻でも spotAt と同じ地点になる`() {
    // 滞在・細かい経路の移動・記録なし・2 点だけの長い移動・滞在
    val walk = listOf(point(at(8), northM = 0.0), point(at(8, 10), northM = 500.0), point(at(8, 20), northM = 1000.0))
    val before = point(at(8, 20), northM = 1000.0)
    val after = point(at(10), northM = 3000.0)
    val longPath = listOf(point(at(10), northM = 3000.0), point(at(16), northM = 900_000.0))
    val traces =
      listOf(
        homeStay,
        Move(at(8), at(8, 20), walk),
        Gap(at(8, 20), at(10), before, after),
        Move(at(10), at(16), longPath),
        Stay(at(16), at(20), 43.0, 139.0, emptyList()),
      )
    val spans = Traces.spotSpans(traces)
    for (t in (at(3)..at(23)) step MINUTE) {
      val expected = Traces.spotAt(traces, t)
      val inSpans = spans.filter { t in it.fromMs..it.toMs }.map { it.spot }.toSet()
      if (expected == null) {
        assertEquals("$t", emptySet<Spot>(), inSpans)
      } else {
        assertTrue("$t", expected in inSpans)
      }
    }
    // 2 点だけの長い移動の途中は、どの区間にも入らない
    assertTrue(spans.none { at(13) in it.fromMs..it.toMs })
    assertEquals(emptyList<SpotSpan>(), Traces.spotSpans(emptyList()))
    assertEquals(emptyList<SpotSpan>(), Traces.spotSpans(listOf(Gap(at(4), at(9)))))
  }

  @Test
  fun `記録なしの間は、前後の足どりのうち時刻の近い方にいる`() {
    val before = point(at(8), northM = 0.0)
    val after = point(at(12), northM = 20_000.0)
    val office = Stay(at(12), at(18), after.latitude, after.longitude, listOf(after))
    val traces = listOf(homeStay, Gap(at(8), at(12), before, after), office)
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(9)))
    assertEquals(spotOf(after), Traces.spotAt(traces, at(11)))
  }

  @Test
  fun `記録なしの隣が移動なら、その移動の端の点にいる`() {
    val path = listOf(point(at(8), northM = 0.0), point(at(8, 30), northM = 3000.0))
    val traces = listOf(homeStay, Move(at(8), at(8, 30), path), Gap(at(8, 30), at(12), path.last(), null))
    assertEquals(spotOf(path.last()), Traces.spotAt(traces, at(9)))
  }

  @Test
  fun `日の頭の記録なしは、後ろの足どりの位置を使う`() {
    val traces = listOf(Gap(at(4), at(6), null, home.first()), homeStay)
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(4, 30)))
  }

  @Test
  fun `隣の足どりが渡されていなければ、記録なしの前後の点を使う`() {
    val before = point(at(8), northM = 0.0)
    val after = point(at(12), northM = 20_000.0)
    val traces = listOf(Gap(at(8), at(12), before, after))
    assertEquals(spotOf(before), Traces.spotAt(traces, at(9)))
    assertEquals(spotOf(after), Traces.spotAt(traces, at(11)))
    assertEquals(spotOf(after), Traces.spotAt(listOf(Gap(at(8), at(12), null, after)), at(9)))
  }

  @Test
  fun `足どりの外の時刻は、いちばん近い端の足どりで決める`() {
    val traces = listOf(homeStay)
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(3)))
    assertEquals(Spot(35.0, 139.0), Traces.spotAt(traces, at(23)))
  }

  @Test
  fun `位置の手がかりがまったくなければ分からない`() {
    assertNull(Traces.spotAt(emptyList(), at(9)))
    assertNull(Traces.spotAt(listOf(Gap(at(4), at(23))), at(9)))
    assertNull(Traces.spotAt(listOf(Move(at(8), at(9), emptyList())), at(8, 30)))
  }
}
