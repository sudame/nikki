package net.sudame.nikki.core

/**
 * 取り込んだ Google のタイムラインで、乗り物と乗り物の間に入った駅での短い滞在を、前後の移動とまとめる。
 * 書き出しは、乗り換えや停車を 10〜20 分の滞在（`visit`）として区切ることがある。そのまま出すと、2〜3 駅の乗車の前後に
 * 駅での長い滞在が並び、ホームでの待ちとしては不自然に見える。
 *
 * まとめるのは、手段の区切りと路線を決めた後にする。前後の移動の区切りと路線はそのまま並べ、待ちは半分ずつ前後の区切りに入れる。
 * 滞在をはさんだまま路線を推測した方が、まとめた長い移動で推測し直すより、路線名がよく付くためである。
 *
 * まとめると、本当に駅で待ち合わせた日も移動になる。それでも乗り換えと見る方が多いので、次のときだけにまとめる。
 * - 滞在が [MAX_TRANSFER_MS] より短い
 * - 滞在の中心から [STATION_M] 以内に駅がある
 * - 前の移動の最後の動きの知らせと、次の移動の最初の動きの知らせが、電車か種類の分からない乗り物。車やバスは店に寄ることがあるので外す
 * - 滞在の間の知らせが、取り込んだ止まっていた知らせだけ。自分で記録した日は Google の区切りではないので、駅で待っていたものとして残す
 * - 滞在が名前付きの場所に当たっていない。駅の中の店などを自分で登録していれば、そこに寄ったものとして残す
 *
 * 乗り換えが続けば、続けてまとめて 1 つの移動にする。
 */
object TransferStays {
  /** これより長く駅にいたら、乗り換えではなく駅に用があったとみなす。 */
  private const val MAX_TRANSFER_MS = 20 * 60_000L

  /** 滞在の中心からこの距離に駅があれば、駅での滞在とみなす。滞在に駅の名前を付けるときと同じ距離である。 */
  private const val STATION_M = 150.0

  private val transit = setOf(ActivityKind.IN_TRAIN, ActivityKind.IN_VEHICLE)

  /** [traces] のうち、乗り換えとみなせる滞在を前後の移動とまとめる。[railways] がなければ駅が分からないので、そのまま返す。 */
  fun join(
    traces: List<DayTrace>,
    activities: List<ActivityEvent>,
    steps: List<StepSample>,
    railways: RailNetwork?,
  ): List<DayTrace> {
    if (railways == null) return traces
    val events = activities.sortedBy { it.timeMs }
    val joined = mutableListOf<DayTrace>()
    var i = 0
    while (i < traces.size) {
      val before = joined.lastOrNull() as? DayMove
      val stay = traces[i] as? DayStay
      val after = traces.getOrNull(i + 1) as? DayMove
      if (before != null && stay != null && stay.place == null && after != null && transfer(before.trace, stay.trace, after.trace, events, railways)) {
        joined[joined.lastIndex] = merge(before, stay, after, steps)
        i += 2
      } else {
        joined += traces[i]
        i++
      }
    }
    return joined
  }

  private fun merge(
    before: DayMove,
    stay: DayStay,
    after: DayMove,
    steps: List<StepSample>,
  ): DayMove {
    val wait = stay.trace
    val midMs = (wait.startMs + wait.endMs) / 2
    val mid = LocationPoint(midMs, wait.latitude, wait.longitude, wait.points.first().accuracyM)
    val trace =
      Move(
        startMs = before.startMs,
        endMs = after.endMs,
        path = before.trace.path.dropLast(1) + wait.points + after.trace.path.drop(1),
        afterGap = before.trace.afterGap,
        beforeGap = after.trace.beforeGap,
      )
    val last = before.legs.last()
    val first = after.legs.first()
    val into = last.copy(endMs = midMs, path = last.path + mid)
    val outOf = first.copy(startMs = midMs, path = listOf(mid) + first.path)
    // 路線の付いていない同じ手段の区切りは、1 つにする。路線の付いた区切りは、乗り換えとして分けたまま残す
    val middle =
      if (into.mode == outOf.mode && into.rail == null && outOf.rail == null) {
        listOf(into.copy(endMs = outOf.endMs, path = into.path + outOf.path.drop(1)))
      } else {
        listOf(into, outOf)
      }
    val legs = before.legs.dropLast(1) + middle + after.legs.drop(1)
    val counts = Steps.split(steps, legs.map { it.startMs to it.endMs })
    return DayMove(trace, legs.mapIndexed { i, leg -> leg.copy(steps = counts[i]) }, Steps.between(steps, trace.startMs, trace.endMs))
  }

  private fun transfer(
    before: Move,
    stay: Stay,
    after: Move,
    events: List<ActivityEvent>,
    railways: RailNetwork,
  ): Boolean {
    if (stay.endMs - stay.startMs >= MAX_TRANSFER_MS) return false
    val moving = events.filter { it.kind != ActivityKind.STILL }
    val into = moving.lastOrNull { it.timeMs < stay.startMs }?.takeIf { it.timeMs >= before.startMs } ?: return false
    val outOf = moving.firstOrNull { it.timeMs >= stay.startMs }?.takeIf { it.timeMs >= stay.endMs && it.timeMs < after.endMs } ?: return false
    if (into.kind !in transit || outOf.kind !in transit) return false
    val during = events.filter { it.timeMs in stay.startMs until stay.endMs }
    if (during.isEmpty() || !during.all { it.imported }) return false
    return railways.stationsNear(stay.latitude, stay.longitude, STATION_M).isNotEmpty()
  }
}
