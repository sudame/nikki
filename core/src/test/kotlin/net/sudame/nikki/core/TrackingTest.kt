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
    val next = Tracking.next(TrackingMode.RESTING, point(at(9)), point(at(9, 10), northM = 300.0))
    assertEquals(TrackingMode.MOVING, next)
  }

  @Test
  fun `休んでいる間に少し動いただけなら休んだまま`() {
    val next = Tracking.next(TrackingMode.RESTING, point(at(9)), point(at(9, 10), northM = 30.0))
    assertEquals(TrackingMode.RESTING, next)
  }

  @Test
  fun `前の点がなければ今のまま`() {
    assertEquals(TrackingMode.RESTING, Tracking.next(TrackingMode.RESTING, null, point(at(9))))
    assertEquals(TrackingMode.MOVING, Tracking.next(TrackingMode.MOVING, point(at(9)), point(at(9, 1))))
  }
}
