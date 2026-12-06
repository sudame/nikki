package net.sudame.nikki.core

import kotlin.math.max
import kotlin.math.min

/** 移動の手段。 */
enum class MoveMode(
  val label: String,
) {
  WALK("徒歩"),
  RUN("ラン"),
  BICYCLE("自転車"),
  TRAIN("電車"),
  BUS("バス"),
  CAR("車"),

  /** 乗り物の種類が分からないもの。 */
  VEHICLE("乗り物"),
  UNKNOWN("移動"),
}

object MoveModes {
  /** 乗り物とみなす速さ（秒速 6m、時速 21.6km）。 */
  private const val VEHICLE_SPEED = 6.0

  /** 走りとみなす速さ（秒速 2.8m、時速 10km）。 */
  private const val RUN_SPEED = 2.8

  /** 歩いているとみなす 1 分あたりの歩数。 */
  private const val WALK_CADENCE = 30.0

  /**
   * 移動の手段を決める。
   * Activity Recognition の知らせがあれば、区間の中でいちばん長く続いた動きを使う。
   * なければ速さと歩数から決める。
   */
  fun classify(
    move: Move,
    steps: Long,
    events: List<ActivityEvent>,
  ): MoveMode = fromEvents(move, events) ?: fromSpeed(move.distanceM, move.endMs - move.startMs, steps)

  fun fromSpeed(
    distanceM: Double,
    durationMs: Long,
    steps: Long,
  ): MoveMode {
    if (durationMs <= 0) return MoveMode.UNKNOWN
    val speed = distanceM / (durationMs / 1000.0)
    val cadence = steps / (durationMs / 60_000.0)
    return when {
      speed >= VEHICLE_SPEED -> MoveMode.VEHICLE
      cadence >= WALK_CADENCE -> if (speed >= RUN_SPEED) MoveMode.RUN else MoveMode.WALK
      speed >= RUN_SPEED -> MoveMode.VEHICLE
      else -> MoveMode.UNKNOWN
    }
  }

  private fun fromEvents(
    move: Move,
    events: List<ActivityEvent>,
  ): MoveMode? {
    val sorted = events.sortedBy { it.timeMs }
    val durations = mutableMapOf<ActivityKind, Long>()
    sorted.forEachIndexed { i, event ->
      val until = sorted.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
      val overlap = min(until, move.endMs) - max(event.timeMs, move.startMs)
      if (overlap > 0) durations.merge(event.kind, overlap, Long::plus)
    }
    durations.remove(ActivityKind.STILL)
    return when (durations.maxByOrNull { it.value }?.key) {
      ActivityKind.WALKING -> MoveMode.WALK
      ActivityKind.RUNNING -> MoveMode.RUN
      ActivityKind.ON_BICYCLE -> MoveMode.BICYCLE
      ActivityKind.IN_VEHICLE -> MoveMode.VEHICLE
      ActivityKind.IN_TRAIN -> MoveMode.TRAIN
      ActivityKind.IN_BUS -> MoveMode.BUS
      ActivityKind.IN_CAR -> MoveMode.CAR
      ActivityKind.STILL, null -> null
    }
  }
}
