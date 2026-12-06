package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

/**
 * 1 日の足どり。点から判定した足どり（[trace]）をその日の窓で切り取り、その日に分かったことを添えたもの。
 * 写真や一言などのできごとは持たない（[DayTimeline] が別に持つ）。
 */
sealed interface DayTrace {
  val trace: Trace
  val startMs: Long get() = trace.startMs
  val endMs: Long get() = trace.endMs
}

/** 1 日の滞在。[place] は当たった名前付きの場所、[steps] はその間の歩数。 */
data class DayStay(
  override val trace: Stay,
  val place: KnownPlace?,
  val steps: Long,
) : DayTrace

/** 1 日の移動。手段ごとの区切りと歩数を添える。 */
data class DayMove(
  override val trace: Move,
  /** 手段ごとの区切り。時刻順に並び、移動の全体を覆う。 */
  val legs: List<Leg>,
  val steps: Long,
) : DayTrace {
  /**
   * 道のり。区切りの道のりの和で、日の境目で切った移動では日の中の分だけを数える。
   * [Move.distanceM] は、経路が途切れないよう残した日の外の点までを測る。
   */
  val distanceM: Double get() = legs.sumOf { it.distanceM }

  /** 主な手段。いちばん長い道のりを進んだ区切りの手段とする。 */
  val mode: MoveMode get() = legs.maxByOrNull { it.distanceM }?.mode ?: MoveMode.UNKNOWN

  /** 乗った電車の路線を順につないだもの。電車の区切りが 1 つなら、その駅の名前も持つ。 */
  val rail: RailRoute?
    get() {
      val routes = legs.mapNotNull { it.rail }
      return when (routes.size) {
        0 -> null
        1 -> routes.single()
        else -> RailRoute(routes.flatMap { it.lines })
      }
    }

  /** 「徒歩 → 電車（銀座線） → 徒歩」。 */
  val summary: String get() = legs.joinToString(" → ") { it.label }

  /**
   * 区切りごとに出す時間（ミリ秒、分の単位）。画面に出す始まりと終わりの時刻の差（[Format.span]）とする。
   * こうすると、区切りの時刻に時間を足すと次の区切りの時刻になり、和は移動の合計の時間と同じになる。
   */
  val legDurationsMs: List<Long> get() = legs.map { Format.span(it.startMs, it.endMs) }
}

/** 1 日の記録なし。 */
data class DayGap(
  override val trace: Gap,
) : DayTrace

/**
 * 1 日分のタイムライン。
 * [traces] は 1 日の窓（[startMs] から [endMs] まで）を、時刻順に、重ならず、すき間なく埋める。
 * [photos] と [notes] はその日のできごとで、足どりとは別に持つ。
 */
data class DayTimeline(
  val date: LocalDate,
  val startMs: Long,
  val endMs: Long,
  val totalSteps: Long,
  val hourlySteps: List<Long>,
  val traces: List<DayTrace>,
  val photos: List<Photo>,
  val notes: List<Note>,
) {
  init {
    require(traces.isNotEmpty()) { "足どりが 1 つもない" }
    require(traces.first().startMs == startMs && traces.last().endMs == endMs) { "足どりが 1 日の窓を覆っていない" }
    require(traces.all { it.startMs < it.endMs }) { "長さのない足どりがある" }
    require(traces.zipWithNext().all { (a, b) -> a.endMs == b.startMs }) { "足どりにすき間か重なりがある" }
  }

  val stays: List<DayStay> get() = traces.filterIsInstance<DayStay>()
  val moves: List<DayMove> get() = traces.filterIsInstance<DayMove>()

  /** 位置の記録が 1 つもない日。足どりは記録なしだけになる。 */
  val unrecorded: Boolean get() = traces.all { it is DayGap }
}

/** その日のタイムラインを組み立てるための材料。前後の日にまたがる点を含めてよい。 */
data class DayInput(
  val points: List<LocationPoint>,
  val steps: List<StepSample>,
  val photos: List<Photo>,
  val notes: List<Note>,
  val places: List<KnownPlace>,
  val activities: List<ActivityEvent>,
  /** 電車の路線を推測するのに使う。なければ推測しない。 */
  val railways: RailNetwork? = null,
)

object Timeline {
  /**
   * [date] のタイムラインを組み立てる。
   * 足どりは前後の日の点も使って判定し、その日の窓で切り取る。日をまたぐ滞在を、日の境目で 2 つに分けて判定しないためである。
   * 点のない窓の始まりと終わりは記録なしで埋める。
   */
  fun build(
    date: LocalDate,
    zone: ZoneId,
    input: DayInput,
    rules: StayRules = StayRules(),
  ): DayTimeline {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val detected = StayDetector.traces(input.points, rules, input.activities).mapNotNull { clip(it, dayStart, dayEnd) }
    val traces = Traces.joinGaps(fill(detected, dayStart, dayEnd))

    val days =
      traces.map { trace ->
        val steps = Steps.between(input.steps, trace.startMs, trace.endMs)
        when (trace) {
          is Stay -> DayStay(trace, matchPlace(trace, input.places), steps)
          is Move -> dayMove(trace, steps, input, dayStart, dayEnd)
          is Gap -> DayGap(trace)
        }
      }

    return DayTimeline(
      date = date,
      startMs = dayStart,
      endMs = dayEnd,
      totalSteps = Steps.between(input.steps, dayStart, dayEnd),
      hourlySteps = Steps.hourly(input.steps, dayStart, dayEnd),
      traces = days,
      photos = input.photos.filter { it.takenMs in dayStart until dayEnd }.sortedBy { it.takenMs },
      notes = input.notes.filter { it.atMs in dayStart until dayEnd }.sortedBy { it.atMs },
    )
  }

  /** 移動を手段ごとの区切りに分け、乗り物の区切りには路線を推測する。路線を推測できたら、その区切りの手段は電車とする。 */
  private fun dayMove(
    move: Move,
    steps: Long,
    input: DayInput,
    dayStart: Long,
    dayEnd: Long,
  ): DayMove {
    if (move.context === move.path) return DayMove(move, legsOf(move, input), steps)
    // 記録なしで切られた移動は、切られる前の全体で区切りと路線を決め、切られた範囲で切り取る
    val context = move.context
    val whole = Move(max(context.first().timeMs, dayStart), min(context.last().timeMs, dayEnd), context)
    val clipped = legsOf(whole, input).mapNotNull { MoveLegs.clip(it, move.startMs, move.endMs) }
    val counts = Steps.split(input.steps, clipped.map { it.startMs to it.endMs })
    return DayMove(move, clipped.mapIndexed { i, leg -> leg.copy(steps = counts[i]) }, steps)
  }

  /** 移動を手段ごとの区切りに分け、乗り物の区切りには路線を推測する。路線を推測できたら、その区切りの手段は電車とする。 */
  private fun legsOf(
    move: Move,
    input: DayInput,
  ): List<Leg> =
    MoveLegs.split(move, input.activities, input.steps).map { leg ->
      val rail = input.railways?.let { RailGuess.guess(move, leg.startMs, leg.endMs, leg.mode, it) }
      if (rail != null) leg.copy(mode = MoveMode.TRAIN, rail = rail) else leg
    }

  /** 中心から半径の内にある名前付きの場所のうち、いちばん近いもの。 */
  fun matchPlace(
    stay: Stay,
    places: List<KnownPlace>,
  ): KnownPlace? =
    places
      .map { it to Geo.distanceM(stay.latitude, stay.longitude, it.latitude, it.longitude) }
      .filter { (place, distance) -> distance <= place.radiusM }
      .minByOrNull { it.second }
      ?.first

  /** 窓の中の足どりの前と後ろの、点のない時間を記録なしで埋める。足どりは窓の中ですき間なく続いている。 */
  private fun fill(
    traces: List<Trace>,
    startMs: Long,
    endMs: Long,
  ): List<Trace> {
    if (traces.isEmpty()) return listOf(Gap(startMs, endMs))
    val head =
      traces
        .first()
        .startMs
        .takeIf { it > startMs }
        ?.let { Gap(startMs, it, after = firstPoint(traces.first())) }
    val tail =
      traces
        .last()
        .endMs
        .takeIf { it < endMs }
        ?.let { Gap(it, endMs, before = lastPoint(traces.last())) }
    return listOfNotNull(head) + traces + listOfNotNull(tail)
  }

  /** 足どりの始まりの点。記録なしなら、記録なしに入る前の最後の点。 */
  internal fun firstPoint(trace: Trace): LocationPoint? =
    when (trace) {
      is Stay -> trace.points.firstOrNull()
      is Move -> trace.path.firstOrNull()
      is Gap -> trace.before
    }

  /** 足どりの終わりの点。記録なしなら、抜けた後の最初の点。 */
  internal fun lastPoint(trace: Trace): LocationPoint? =
    when (trace) {
      is Stay -> trace.points.lastOrNull()
      is Move -> trace.path.lastOrNull()
      is Gap -> trace.after
    }

  private fun clip(
    trace: Trace,
    startMs: Long,
    endMs: Long,
  ): Trace? {
    if (trace.endMs <= startMs || trace.startMs >= endMs) return null
    val from = max(trace.startMs, startMs)
    val to = min(trace.endMs, endMs)
    return when (trace) {
      is Stay -> {
        trace.copy(startMs = from, endMs = to)
      }

      is Move -> {
        val path = clipPath(trace.path, from, to)
        // 切られていない移動は、経路と全体を同じものにしておく（Timeline.dayMove はこれで見分ける）
        val context = if (trace.context === trace.path) path else clipPath(trace.context, from, to)
        trace.copy(startMs = from, endMs = to, path = path, context = context)
      }

      is Gap -> {
        trace.copy(startMs = from, endMs = to)
      }
    }
  }

  /** 範囲の中の点に、範囲の外ですぐ隣にある点を 1 つずつ足して、経路が途中で途切れないようにする。 */
  private fun clipPath(
    path: List<LocationPoint>,
    from: Long,
    to: Long,
  ): List<LocationPoint> {
    val first = path.indexOfFirst { it.timeMs >= from }.let { if (it < 0) path.lastIndex else max(it - 1, 0) }
    val last = path.indexOfLast { it.timeMs <= to }.let { if (it < 0) 0 else min(it + 1, path.lastIndex) }
    return if (first <= last) path.subList(first, last + 1) else emptyList()
  }
}

object PlaceChoice {
  /** 滞在の中心が、当たった場所の中心からこれより離れていたら、別の場所である見込みが高い。 */
  private const val SEPARATE_DISTANCE_M = 15.0

  /**
   * 名前付きの場所に当たった滞在で名前を変えるとき、最初から「別の場所として登録する」を選んでおくか。
   * 駅と、その近くの店のように、離れた別の場所の名前を書き換えてしまうのを防ぐ。
   */
  fun suggestSeparate(
    stay: Stay,
    place: KnownPlace,
  ): Boolean = Geo.distanceM(stay.latitude, stay.longitude, place.latitude, place.longitude) > SEPARATE_DISTANCE_M
}
