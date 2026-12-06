package net.sudame.nikki.core

/**
 * 位置を取る間隔。動いている間は細かく、止まっている間は粗く取って電池を抑える。
 * どちらも動かなくても点を取り続ける。止まっている間は滞在がいつまで続いたかを残し、
 * 動いている間は止まったことに気づいて休むためである。
 */
enum class TrackingMode(
  val intervalMs: Long,
  val highAccuracy: Boolean,
) {
  MOVING(intervalMs = 60_000L, highAccuracy = true),
  RESTING(intervalMs = 10 * 60_000L, highAccuracy = false),
}

object Tracking {
  /** 休んでいる間に、前の点からこれ以上（精度の分を引いても）離れたら動き出したとみなす。 */
  private const val WAKE_DISTANCE_M = 100.0

  /** 動いている間に、この時間の点がどれもこの半径に収まっていたら止まったとみなす。 */
  private const val REST_RADIUS_M = 50.0
  const val REST_AFTER_MS = 5 * 60_000L

  /** Activity Recognition が止まったと知らせたら休み、動き出したと知らせたら細かく取る。 */
  fun modeFor(activity: ActivityKind?): TrackingMode = if (activity == ActivityKind.STILL) TrackingMode.RESTING else TrackingMode.MOVING

  /**
   * 新しい点が届いたときの間隔。[recent] は直前の点を時刻順に並べたもので、[REST_AFTER_MS] より前の点も 1 つは含める。
   * [activity] は Activity Recognition が最後に知らせた動き（知らせがなければ null）。
   *
   * 点の動きから休むのは、知らせがないときか、止まっていると知らされているときだけにする。
   * 動いていると知らされている間（渋滞で止まった車の中など）に休むと、動き出しても知らせが来ず、粗い記録のままになるためである。
   */
  fun next(
    current: TrackingMode,
    recent: List<LocationPoint>,
    latest: LocationPoint,
    activity: ActivityKind?,
  ): TrackingMode =
    when (current) {
      TrackingMode.RESTING -> {
        if (woke(recent.lastOrNull(), latest)) TrackingMode.MOVING else current
      }

      TrackingMode.MOVING -> {
        val mayRest = activity == null || activity == ActivityKind.STILL
        if (mayRest && rested(recent, latest)) TrackingMode.RESTING else current
      }
    }

  private fun woke(
    previous: LocationPoint?,
    latest: LocationPoint,
  ): Boolean = previous != null && Geo.distanceM(previous, latest) - latest.accuracyM >= WAKE_DISTANCE_M

  private fun rested(
    recent: List<LocationPoint>,
    latest: LocationPoint,
  ): Boolean {
    val since = latest.timeMs - REST_AFTER_MS
    val anchor = recent.lastOrNull { it.timeMs <= since } ?: return false
    val window = recent.filter { it.timeMs > since } + anchor
    return window.all { Geo.distanceM(it, latest) <= REST_RADIUS_M }
  }
}
