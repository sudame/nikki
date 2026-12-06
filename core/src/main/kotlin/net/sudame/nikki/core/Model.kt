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

/** 端末の写真 1 枚。位置は写真に残っているときだけ入る。 */
data class Photo(
  val id: Long,
  val takenMs: Long,
  val latitude: Double? = null,
  val longitude: Double? = null,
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

/** タイムラインに書く一言。[timeMs] を含む区間に出す。 */
data class Note(
  val id: Long,
  val timeMs: Long,
  val text: String,
)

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
}

/** [timeMs] から [kind] の動きが始まったという知らせ。 */
data class ActivityEvent(
  val timeMs: Long,
  val kind: ActivityKind,
)
