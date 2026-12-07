package net.sudame.nikki.core

/** 1 日のまとめ。見出しに 1 行で出す。 */
data class DayDigest(
  val steps: Long,
  /** 移動の道のりの合計（メートル）。 */
  val moveDistanceM: Double,
  /** 電車に乗っていた時間の合計。移動のうち電車の区切りの時間だけを足す。 */
  val trainMs: Long,
  /** 訪れた場所の数。同じ場所に戻った滞在は 1 か所と数える。 */
  val places: Int,
)

object DayDigests {
  /** 名前のない滞在どうしは、中心がこれより近ければ同じ場所とみなす。滞在の判定の半径と同じにする。 */
  private val SAME_PLACE_M = StayRules().radiusM

  /** これより短い移動の距離は書かない。移動の行と同じ。 */
  private const val MIN_DISTANCE_M = 50.0
  private const val MINUTE_MS = 60_000L

  fun of(timeline: DayTimeline): DayDigest {
    val moves = timeline.moves
    return DayDigest(
      steps = timeline.totalSteps,
      // 日の境目で切った移動は、日の中の分だけを数える
      moveDistanceM = moves.sumOf { it.distanceM },
      // 駅までの歩きや乗り換えの待ちを入れないよう、電車の区切りの時間だけを足す。区切りの行と同じく、画面に出す時刻の差で数える
      trainMs = moves.flatMap { it.legs }.filter { it.mode == MoveMode.TRAIN }.sumOf { Format.span(it.startMs, it.endMs) },
      places = countPlaces(timeline.stays),
    )
  }

  /** 「8,432歩 · 移動 12km · 電車 45分 · 4か所」。歩数のほかは、ないものを書かない。 */
  fun text(digest: DayDigest): String = parts(digest).joinToString(" · ")

  /** [text] の項目。「8,432歩」「移動 12km」のように、画面で途中を折り返さない単位に分ける。 */
  fun parts(digest: DayDigest): List<String> =
    listOfNotNull(
      Format.steps(digest.steps),
      digest.moveDistanceM.takeIf { it >= MIN_DISTANCE_M }?.let { "移動 ${Format.distance(it)}" },
      digest.trainMs.takeIf { it >= MINUTE_MS }?.let { "電車 ${Format.duration(it)}" },
      digest.places.takeIf { it > 0 }?.let { "${it}か所" },
    )

  /** 名前付きの場所は場所ごとに、名前のない滞在は近いものをまとめて数える。 */
  private fun countPlaces(stays: List<DayStay>): Int {
    val known = stays.mapNotNull { it.place?.id }.toSet()
    val spots = mutableListOf<Stay>()
    for (stay in stays.filter { it.place == null }.map { it.trace }) {
      if (spots.none { Geo.distanceM(it.latitude, it.longitude, stay.latitude, stay.longitude) <= SAME_PLACE_M }) spots += stay
    }
    return known.size + spots.size
  }
}
