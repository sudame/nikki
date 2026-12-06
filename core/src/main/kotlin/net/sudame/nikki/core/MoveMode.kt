package net.sudame.nikki.core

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
  /** 乗り物とみなす速さ（秒速 6m、時速 21.6km）。走ってもこれより速くは続かない。 */
  private const val VEHICLE_SPEED = 6.0

  /**
   * 歩いているとみなせる速さの上限（秒速 2.2m、時速 8km）。
   * ふつうに歩くと時速 4〜5km、急いでも時速 6〜7km ほどで、これを超えて歩き続けることはまずない。
   */
  private const val WALK_MAX_SPEED = 8_000.0 / 3600

  /** 歩いているとみなす 1 分あたりの歩数。 */
  private const val WALK_CADENCE = 30.0

  /**
   * 走っているとみなす 1 分あたりの歩数。
   * 急いで歩いても 1 分に 120〜130 歩ほどで、走ると 150 歩を超える。
   * 歩きと電車が混じった移動は、速くても歩数がこれに届かないので、走りと取り違えない。
   */
  private const val RUN_CADENCE = 130.0

  /** 速さと歩数から手段を決める。動きの知らせがないときに使う。 */
  fun fromSpeed(
    distanceM: Double,
    durationMs: Long,
    steps: Long,
  ): MoveMode {
    if (durationMs <= 0) return MoveMode.UNKNOWN
    val speed = distanceM / (durationMs / 1000.0)
    val cadence = cadence(steps, durationMs)
    return when {
      speed > WALK_MAX_SPEED -> tooFastToWalk(speed, cadence)
      cadence >= WALK_CADENCE -> MoveMode.WALK
      else -> MoveMode.UNKNOWN
    }
  }

  /**
   * 動きの知らせ [kind] の区切りの手段を決める。知らせがなければ速さと歩数から決める。
   * 歩きや走りの知らせでも、その速さで進めないほど速ければ、知らせより速さを信じる。
   * 歩きかどうかは平均ではなく [typicalSpeed]（区切りのふだんの速さ）で見る。知らせは 1〜2 分遅れて届くので、
   * 徒歩の区切りの端に乗り物で進んだ分が混じり、平均の速さが上がることがあるためである。
   */
  fun of(
    kind: ActivityKind?,
    distanceM: Double,
    durationMs: Long,
    typicalSpeed: Double,
    steps: Long,
  ): MoveMode =
    when (kind) {
      null, ActivityKind.STILL, ActivityKind.MOVING -> {
        fromSpeed(distanceM, durationMs, steps)
      }

      ActivityKind.WALKING -> {
        if (typicalSpeed > WALK_MAX_SPEED) tooFastToWalk(typicalSpeed, cadence(steps, durationMs)) else MoveMode.WALK
      }

      ActivityKind.RUNNING -> {
        if (typicalSpeed >= VEHICLE_SPEED) MoveMode.VEHICLE else MoveMode.RUN
      }

      ActivityKind.ON_BICYCLE -> {
        MoveMode.BICYCLE
      }

      ActivityKind.IN_VEHICLE -> {
        MoveMode.VEHICLE
      }

      ActivityKind.IN_TRAIN -> {
        MoveMode.TRAIN
      }

      ActivityKind.IN_BUS -> {
        MoveMode.BUS
      }

      ActivityKind.IN_CAR -> {
        MoveMode.CAR
      }
    }

  private fun cadence(
    steps: Long,
    durationMs: Long,
  ): Double = if (durationMs <= 0) 0.0 else steps / (durationMs / 60_000.0)

  /** 歩くには速すぎる移動の手段。走りの歩数があって乗り物ほど速くなければ走り、ほかは乗り物とする。 */
  private fun tooFastToWalk(
    speed: Double,
    cadence: Double,
  ): MoveMode = if (speed < VEHICLE_SPEED && cadence >= RUN_CADENCE) MoveMode.RUN else MoveMode.VEHICLE
}
