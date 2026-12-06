package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstVisitTest {
  private val startedMs = at(9, 0, DAY.minusDays(100))

  private fun stay(
    from: Long = at(10),
    to: Long = at(11),
    northM: Double = 0.0,
  ): Stay {
    val p = point(from, northM = northM)
    return Stay(from, to, p.latitude, p.longitude, listOf(p))
  }

  private fun isFirst(
    stay: Stay,
    earlier: List<LocationPoint>,
    place: KnownPlace? = null,
  ): Boolean? = FirstVisit.probe(stay, place, startedMs)?.let { FirstVisit.isFirst(it, earlier) }

  @Test
  fun `前に近くの点が 1 つもなければはじめて`() {
    assertEquals(true, isFirst(stay(), emptyList()))
    // 遠くの点は数えない
    assertEquals(true, isFirst(stay(), listOf(point(at(10, 0, DAY.minusDays(3)), northM = 200.0))))
  }

  @Test
  fun `前に中心から 50m 以内の点があればはじめてではない`() {
    assertEquals(false, isFirst(stay(), listOf(point(at(10, 0, DAY.minusDays(40)), northM = 45.0))))
    assertEquals(true, isFirst(stay(), listOf(point(at(10, 0, DAY.minusDays(40)), northM = 55.0))))
  }

  @Test
  fun `前を通っただけでもはじめてではない`() {
    // 移動中の 1 点でも、そこに来たことがある
    assertEquals(false, isFirst(stay(), listOf(point(at(8, 0, DAY.minusDays(5)), eastM = 10.0))))
  }

  @Test
  fun `滞在に入る直前の点は数えない`() {
    // 歩いて近づいたときの点は、同じ訪れの一部である
    assertEquals(true, isFirst(stay(), listOf(point(at(9, 55), northM = 30.0))))
    assertEquals(false, isFirst(stay(), listOf(point(at(9, 49), northM = 30.0))))
  }

  @Test
  fun `滞在より後の点は数えない`() {
    assertEquals(true, isFirst(stay(), listOf(point(at(12), northM = 10.0), point(at(10, 0, DAY.plusDays(1))))))
  }

  @Test
  fun `精度の悪い点は数えない`() {
    assertEquals(true, isFirst(stay(), listOf(point(at(10, 0, DAY.minusDays(3)), accuracyM = 150f))))
    assertEquals(false, isFirst(stay(), listOf(point(at(10, 0, DAY.minusDays(3)), accuracyM = 100f))))
  }

  @Test
  fun `同じ日の前の滞在で来ていればはじめてではない`() {
    val later = stay(from = at(15), to = at(16))
    assertEquals(false, isFirst(later, still(at(10), at(11))))
  }

  @Test
  fun `名前付きの場所に当たれば、その場所の中心の近くに前に来たかで決める`() {
    // 滞在の中心は場所の中心から 25m 北。前の点は場所の中心から 40m 南で、滞在の中心からは 65m 離れている
    val place = KnownPlace(1, "見本の公園", point(0).latitude, point(0).longitude)
    val s = stay(northM = 25.0)
    val before = listOf(point(at(10, 0, DAY.minusDays(3)), northM = -40.0))
    assertEquals(true, isFirst(s, before))
    assertEquals(false, isFirst(s, before, place))
  }

  @Test
  fun `名前付きの場所の範囲が 50m より広ければ、その範囲で決める`() {
    val place = KnownPlace(1, "見本の大学", point(0).latitude, point(0).longitude, radiusM = 300.0)
    val before = listOf(point(at(10, 0, DAY.minusDays(3)), northM = 250.0))
    assertEquals(false, isFirst(stay(), before, place))
    assertEquals(300.0, FirstVisit.probe(stay(), place, startedMs)!!.radiusM, 0.0)
  }

  @Test
  fun `4 時の直前に始まって日をまたぐ滞在は、次の日でははじめてにしない`() {
    // 3:55 からの滞在。次の日のタイムラインでは、始まりが 4:00 に切り詰められる
    val clipped = stay(from = at(4), to = at(8))
    val earlier = listOf(point(at(3, 55)), point(at(3, 58)))
    assertEquals(false, FirstVisit.probe(clipped, null, startedMs, dayStartMs = at(4))?.let { FirstVisit.isFirst(it, earlier) })
    // 日の途中に始まる滞在は、これまでどおり直前の 10 分を数えない
    assertEquals(at(10) - FirstVisit.APPROACH_MS, FirstVisit.probe(stay(), null, startedMs, dayStartMs = at(4))!!.beforeMs)
  }

  @Test
  fun `記録を始めてから 30 日の間は判定しない`() {
    val start = at(10, 0, DAY.minusDays(30))
    assertNotNull(FirstVisit.probe(stay(from = start + FirstVisit.SETTLING_MS), null, start))
    assertNull(FirstVisit.probe(stay(from = start + FirstVisit.SETTLING_MS - 1), null, start))
    assertNull(FirstVisit.probe(stay(), null, null))
  }

  @Test
  fun `読む範囲は中心の円を囲み、滞在に入る少し前まで`() {
    val probe = FirstVisit.probe(stay(), null, startedMs)!!
    assertEquals(at(10) - FirstVisit.APPROACH_MS, probe.beforeMs)
    val north = point(0, northM = 49.0)
    val east = point(0, eastM = 49.0)
    assertTrue(north.latitude in probe.bounds.minLatitude..probe.bounds.maxLatitude)
    assertTrue(east.longitude in probe.bounds.minLongitude..probe.bounds.maxLongitude)
    assertFalse(point(0, northM = 60.0).latitude in probe.bounds.minLatitude..probe.bounds.maxLatitude)
    assertFalse(point(0, eastM = 60.0).longitude in probe.bounds.minLongitude..probe.bounds.maxLongitude)
  }
}
