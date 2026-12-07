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
 * - 前の乗り物の知らせと次の乗り物の知らせが、電車とみなせる（[trainLike]）。車やバスは店に寄ることがあるので外す
 * - 前の乗り物の知らせから滞在までに止まっていた知らせがなく、次の乗り物の知らせが滞在の終わりのそばにある
 * - 滞在の間の知らせが、取り込んだものだけ。自分で記録した日は Google の区切りではないので、駅で待っていたものとして残す
 * - 名前付きの場所に当たっていれば、その場所が駅そのものである（[stationPlace]）。駅の中の店などを登録していれば、そこに寄ったものとして残す
 * - 手段を分ける前の取り込みの乗り物なら、滞在に接する前後の区切りが、鉄道の駅から大きく離れた所を通らない（[alongRails]）
 * - 前の移動の出発点に戻る往復でない（[roundTrip]）。駅で用を済ませて同じ線で戻った日を、家から家への移動にしない
 * - 同じ路線に乗り続けた途中の駅でない（[sameLine]）。途中の駅で降りたのなら、乗り換えではなく駅に用があったとみなす
 *
 * 乗り換えが続けば、続けてまとめて 1 つの移動にする。
 */
object TransferStays {
  /** これより長く駅にいたら、乗り換えではなく駅に用があったとみなす。 */
  private const val MAX_TRANSFER_MS = 20 * 60_000L

  /** 滞在の中心からこの距離に駅があれば、駅での滞在とみなす。滞在に駅の名前を付けるときと同じ距離である。 */
  private const val STATION_M = 150.0

  /** 知らせの時刻と滞在の端の時刻の食い違いを、これまで許す。滞在の端は、書き出しの滞在の端より数秒〜数十秒ずれることがある。 */
  private const val SLACK_MS = 60_000L

  /** 候補から選んだ名前付きの場所は、中心が鉄道データの駅からこの距離にあれば駅とみなす。 */
  private const val PLACE_STATION_M = 50.0

  /** 区切りの点からこの距離に鉄道の駅が 1 つもなければ、線路のない所を走ったとみなす。 */
  private const val OFF_RAIL_M = 3_000.0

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
      if (before != null && stay != null && after != null && transfer(before, stay, after, events, railways)) {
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
    beforeMove: DayMove,
    stay: DayStay,
    afterMove: DayMove,
    events: List<ActivityEvent>,
    railways: RailNetwork,
  ): Boolean {
    val before = beforeMove.trace
    val after = afterMove.trace
    val wait = stay.trace
    if (wait.endMs - wait.startMs >= MAX_TRANSFER_MS) return false
    if (stay.place != null && !stationPlace(stay.place, railways)) return false
    if (!railways.stationsNear(wait.latitude, wait.longitude, STATION_M).any()) return false
    if (roundTrip(before, wait, after)) return false
    if (sameLine(beforeMove, wait, afterMove, railways)) return false
    val moving = events.filter { it.kind != ActivityKind.STILL }
    // 前の乗り物の知らせから滞在までの間に、止まっていた知らせがない。前の移動の始まりとは比べない。日の窓の始まりで切った移動では、乗り物の知らせが窓の外にある
    val into = moving.lastOrNull { it.timeMs < wait.startMs } ?: return false
    if (events.any { it.kind == ActivityKind.STILL && it.timeMs > into.timeMs && it.timeMs < wait.startMs - SLACK_MS }) return false
    // 次の乗り物の知らせは、滞在の終わりのそばにある。滞在の終わりは、書き出しの滞在の終わりより数秒〜数十秒後ろにずれることがある
    val outOf = moving.firstOrNull { it.timeMs >= wait.startMs } ?: return false
    if (outOf.timeMs < wait.endMs - SLACK_MS || outOf.timeMs > wait.endMs + SLACK_MS) return false
    if (!trainLike(into, events) || !trainLike(outOf, events)) return false
    // 手段を分ける前の取り込みの乗り物は、バスや車かもしれない。線路のない所を走っていればまとめない。電車と分かっている乗車にはかけない。
    // 新幹線や地方の路線では、駅と駅の間が 6km を超え、線路の上でも駅から 3km より離れる
    if (into.kind == ActivityKind.IN_VEHICLE && !alongRails(beforeMove.legs.last(), railways)) return false
    if (outOf.kind == ActivityKind.IN_VEHICLE && !alongRails(afterMove.legs.first(), railways)) return false
    val during = events.filter { it.timeMs in wait.startMs until wait.endMs }
    return during.isNotEmpty() && during.all { it.imported }
  }

  /**
   * 電車に乗っていたとみなせる知らせか。電車と書いてあるか、手段を分ける前の取り込み（電車・バス・車の知らせが 1 つもない）の乗り物である。
   * 手段を分けた後の取り込みの乗り物（[ActivityKind.IN_VEHICLE]）は、飛行機・船・バイクなど電車でも車でもないものなので外す。
   */
  private fun trainLike(
    event: ActivityEvent,
    events: List<ActivityEvent>,
  ): Boolean =
    when (event.kind) {
      ActivityKind.IN_TRAIN -> true
      ActivityKind.IN_VEHICLE -> event.imported && events.none { it.kind in split }
      else -> false
    }

  /** 手段を分けた後の取り込みにだけある知らせ。 */
  private val split = setOf(ActivityKind.IN_TRAIN, ActivityKind.IN_BUS, ActivityKind.IN_CAR)

  /**
   * 名前付きの場所が駅そのものか。駅の中の店を登録した場所は、そこに寄ったものとして残し、駅を登録した場所だけを乗り換えの対象にする。
   * 名前が「駅」で終わる（「道の駅」は除く）か、名前がなく（候補から選んだ施設）、中心が鉄道データの駅から [PLACE_STATION_M] 以内にあるものを駅とみなす。
   */
  private fun stationPlace(
    place: KnownPlace,
    railways: RailNetwork,
  ): Boolean =
    (place.name.trim().endsWith("駅") && !place.name.contains("道の駅")) ||
      (place.name.isBlank() && railways.stationsNear(place.latitude, place.longitude, PLACE_STATION_M).isNotEmpty())

  /**
   * 区切りの点が、どれも鉄道の駅から [OFF_RAIL_M] 以内にあるか。線路のない所を走ったバスや車の区切りを、電車の乗り換えとしてまとめないためである。
   * 手段を分ける前の取り込みでは、バスや車も「乗り物」としか分からない。
   */
  private fun alongRails(
    leg: Leg,
    railways: RailNetwork,
  ): Boolean = leg.path.all { railways.stationsNear(it.latitude, it.longitude, OFF_RAIL_M).isNotEmpty() }

  /**
   * 滞在の前後で同じ路線に乗り続けていたか。前後の区切りの路線が同じか、滞在のそばの駅が 1 つの路線にしかないときにそうみなす。
   * 1 つの路線にしかない駅では、乗り換えられない。前後の区切りの路線が分からない日も、これで途中の駅と見分ける。
   */
  private fun sameLine(
    before: DayMove,
    wait: Stay,
    after: DayMove,
    railways: RailNetwork,
  ): Boolean {
    val lines = railways.stationsNear(wait.latitude, wait.longitude, STATION_M).map { it.line }.toSet()
    if (lines.size == 1) return true
    val into = before.legs.lastOrNull { it.rail != null }?.rail ?: return false
    val outOf = after.legs.firstOrNull { it.rail != null }?.rail ?: return false
    val line = into.lines.lastOrNull()
    return line != null && line == outOf.lines.firstOrNull()
  }

  /**
   * 前の移動の出発点に戻る往復か。乗り換えなら先へ進むので、次の移動の着いた所は出発点より滞在の側にある。
   * 着いた所が、出発点から滞在までの道のりの半分より出発点に近ければ、駅で用を済ませて戻ったものとしてまとめない。
   */
  private fun roundTrip(
    before: Move,
    wait: Stay,
    after: Move,
  ): Boolean {
    val from = before.path.firstOrNull() ?: return false
    val to = after.path.lastOrNull() ?: return false
    val out = Geo.distanceM(from.latitude, from.longitude, wait.latitude, wait.longitude)
    return Geo.distanceM(from, to) < out / 2
  }
}
