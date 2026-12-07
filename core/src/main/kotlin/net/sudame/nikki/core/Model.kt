package net.sudame.nikki.core

/** 位置の記録 1 点。時刻は Unix 時刻のミリ秒、精度はメートル。 */
data class LocationPoint(
  val timeMs: Long,
  val latitude: Double,
  val longitude: Double,
  val accuracyM: Float,
)

/** Health Connect の歩数の記録 1 件。[startMs] から [endMs] までに [count] 歩。 */
data class StepSample(
  val startMs: Long,
  val endMs: Long,
  val count: Long,
)

/** 自分で名前を付けた場所。中心から [radiusM] 以内の滞在にこの名前を使う。 */
data class KnownPlace(
  val id: Long,
  /** 本人が付けた名前。候補から選んだだけなら空で、[placeId] の施設の名前を表示のたびに引く。 */
  val name: String,
  val latitude: Double,
  val longitude: Double,
  val radiusM: Double = DEFAULT_RADIUS_M,
  /** 候補から選んだ施設の Google の場所 ID。Places API の規約で、施設の名前ではなくこれを保存する。 */
  val placeId: String? = null,
) {
  companion object {
    const val DEFAULT_RADIUS_M = 30.0
  }
}

/**
 * 動きの種類。Activity Recognition が知らせるのは [IN_VEHICLE] までで、乗り物の種類は分からない。
 * [IN_TRAIN]・[IN_BUS]・[IN_CAR] は、取り込んだ Google のタイムラインに手段が書いてあるときだけ使う。
 */
enum class ActivityKind {
  STILL,
  WALKING,
  RUNNING,
  ON_BICYCLE,
  IN_VEHICLE,

  /** 電車・地下鉄・路面電車。 */
  IN_TRAIN,
  IN_BUS,
  IN_CAR,

  /** 動いていたが、手段が分からない。取り込んだ Google のタイムラインの移動で、手段が書いていないときだけ使う。 */
  MOVING,
}

/**
 * [timeMs] から [kind] の動きが始まったという知らせ。[imported] なら、取り込んだ Google のタイムラインの区間から作ったもの。
 * 取り込んだ知らせは区間の始まりと終わりがはっきりしていて、次の知らせまでが 1 つの区間になる（`GoogleTimeline.convert`）。
 */
data class ActivityEvent(
  val timeMs: Long,
  val kind: ActivityKind,
  val imported: Boolean = false,
)
