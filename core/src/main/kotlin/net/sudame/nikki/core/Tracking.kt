package net.sudame.nikki.core

/**
 * 位置を取る間隔。動いている間は細かく、止まっている間は粗く取って電池を抑える。
 * 止まっている間も点を取り続けるのは、滞在がいつまで続いたかを残すためである。
 */
enum class TrackingMode(
  val intervalMs: Long,
  val minDistanceM: Float,
  val highAccuracy: Boolean,
) {
  MOVING(intervalMs = 60_000L, minDistanceM = 15f, highAccuracy = true),
  RESTING(intervalMs = 10 * 60_000L, minDistanceM = 0f, highAccuracy = false),
}

object Tracking {
  /** 休んでいる間に、前の点からこれ以上離れたら動き出したとみなす。 */
  private const val WAKE_DISTANCE_M = 100.0

  /** Activity Recognition が止まったと知らせたら休み、動き出したと知らせたら細かく取る。 */
  fun modeFor(activity: ActivityKind?): TrackingMode = if (activity == ActivityKind.STILL) TrackingMode.RESTING else TrackingMode.MOVING

  /**
   * 新しい点が届いたときの間隔。
   * 休んでいる間に大きく動いていたら、Activity Recognition の知らせを待たずに細かく取る。
   */
  fun next(
    current: TrackingMode,
    previous: LocationPoint?,
    latest: LocationPoint,
  ): TrackingMode {
    if (current == TrackingMode.MOVING || previous == null) return current
    return if (Geo.distanceM(previous, latest) >= WAKE_DISTANCE_M) TrackingMode.MOVING else current
  }
}
