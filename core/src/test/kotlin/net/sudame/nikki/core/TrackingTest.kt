package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackingTest {
  @Test
  fun `止まったら休み、動き出したら細かく取る`() {
    assertEquals(TrackingMode.RESTING, Tracking.modeFor(ActivityKind.STILL))
    assertEquals(TrackingMode.MOVING, Tracking.modeFor(ActivityKind.WALKING))
    assertEquals(TrackingMode.MOVING, Tracking.modeFor(null))
  }

  @Test
  fun `休んでいる間に大きく動いたら細かく取る`() {
    val next = Tracking.next(TrackingMode.RESTING, listOf(point(at(9))), point(at(9, 10), northM = 300.0), null)
    assertEquals(TrackingMode.MOVING, next)
  }

  @Test
  fun `休んでいる間に少し動いただけなら休んだまま`() {
    val next = Tracking.next(TrackingMode.RESTING, listOf(point(at(9))), point(at(9, 10), northM = 30.0), null)
    assertEquals(TrackingMode.RESTING, next)
  }

  @Test
  fun `精度の悪い点が離れていても、精度の分を引いて近ければ休んだまま`() {
    val next = Tracking.next(TrackingMode.RESTING, listOf(point(at(9))), point(at(9, 10), northM = 150.0, accuracyM = 80f), null)
    assertEquals(TrackingMode.RESTING, next)
  }

  @Test
  fun `前の点がなければ今のまま`() {
    assertEquals(TrackingMode.RESTING, Tracking.next(TrackingMode.RESTING, emptyList(), point(at(9)), null))
    assertEquals(TrackingMode.MOVING, Tracking.next(TrackingMode.MOVING, emptyList(), point(at(9)), null))
  }

  @Test
  fun `動いている間に 5 分同じ場所にいたら休む`() {
    val next = Tracking.next(TrackingMode.MOVING, still(at(9), at(9, 4)), point(at(9, 5), northM = 10.0), null)
    assertEquals(TrackingMode.RESTING, next)
  }

  @Test
  fun `止まっていると知らされていれば、点の動きで休む`() {
    val next = Tracking.next(TrackingMode.MOVING, still(at(9), at(9, 4)), point(at(9, 5)), ActivityKind.STILL)
    assertEquals(TrackingMode.RESTING, next)
  }

  @Test
  fun `動いていると知らされている間は、5 分止まっても休まない`() {
    val next = Tracking.next(TrackingMode.MOVING, still(at(9), at(9, 4)), point(at(9, 5)), ActivityKind.IN_VEHICLE)
    assertEquals(TrackingMode.MOVING, next)
  }

  @Test
  fun `5 分に満たなければ休まない`() {
    val next = Tracking.next(TrackingMode.MOVING, still(at(9, 1), at(9, 4)), point(at(9, 5)), null)
    assertEquals(TrackingMode.MOVING, next)
  }

  @Test
  fun `5 分の間に離れた点があれば休まない`() {
    val recent = still(at(9), at(9, 2)) + point(at(9, 3), northM = 200.0) + point(at(9, 4))
    assertEquals(TrackingMode.MOVING, Tracking.next(TrackingMode.MOVING, recent, point(at(9, 5)), null))
  }
}
