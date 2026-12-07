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

/**
 * 1 日の滞在。[place] は当たった名前付きの場所、[steps] はその間の歩数。
 * [wholeStartMs] と [wholeEndMs] は、窓で切る前の滞在の始まりと終わり。前後の日にまたがらなければ [startMs] と [endMs] に同じ。
 */
data class DayStay(
  override val trace: Stay,
  val place: KnownPlace?,
  val steps: Long,
  val wholeStartMs: Long = trace.startMs,
  val wholeEndMs: Long = trace.endMs,
) : DayTrace {
  /**
   * 画面に出す長さ（ミリ秒、分の単位）。行の時刻は窓で切るが、長さは前後の日にまたがる滞在の通しで数える。
   * [shownEndMs] は行の終わりで、いまも続いている滞在ならいまの時刻。次の日へ続く滞在は、切る前の終わりまで数える。
   */
  fun lengthMs(shownEndMs: Long): Long = Format.span(wholeStartMs, if (wholeEndMs > endMs) wholeEndMs else shownEndMs)
}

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
  /** 窓の前後に読む時間。家から出ない週末も、どの日の画面でも同じ滞在の長さになるよう、前後 2 日分にする。 */
  private const val MARGIN_MS = 48 * 3_600_000L

  /** [date] のタイムラインを組み立てるのに読む、点と知らせの範囲（始まりを含み、終わりを含まない）。 */
  fun readRange(
    date: LocalDate,
    zone: ZoneId,
  ): Pair<Long, Long> = DayClock.startOf(date, zone) - MARGIN_MS to DayClock.endOf(date, zone) + MARGIN_MS

  /**
   * [date] のタイムラインを組み立てる。
   * 足どりは前後の日の点も使って判定し、その日の窓で切り取る。日をまたぐ滞在を、日の境目で 2 つに分けて判定しないためである。
   * 点のない窓の始まりと終わりは記録なしで埋める。[nowMs] はいまの時刻で、最後の点のあとがまだ続いているのか、記録が抜けたのかを見分けるのに使う。
   */
  fun build(
    date: LocalDate,
    zone: ZoneId,
    input: DayInput,
    rules: StayRules = StayRules(),
    nowMs: Long = Long.MAX_VALUE,
  ): DayTimeline {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    // 窓で切った滞在の始まりから、切る前の滞在を引く。足どりは重ならないので、始まりの時刻で引ける
    val wholeStays = mutableMapOf<Long, Stay>()
    val detected =
      StayDetector.traces(input.points, rules, input.activities, nowMs).mapNotNull { trace ->
        clip(trace, dayStart, dayEnd)?.also { if (trace is Stay) wholeStays[it.startMs] = trace }
      }
    val traces = Traces.joinGaps(fill(detected, dayStart, dayEnd))

    val days =
      traces.map { trace ->
        val steps = Steps.between(input.steps, trace.startMs, trace.endMs)
        when (trace) {
          is Stay -> {
            val whole = wholeStays.getValue(trace.startMs)
            DayStay(trace, matchPlace(trace, input.places), steps, whole.startMs, whole.endMs)
          }

          is Move -> {
            dayMove(trace, steps, input)
          }

          is Gap -> {
            DayGap(trace)
          }
        }
      }

    return DayTimeline(
      date = date,
      startMs = dayStart,
      endMs = dayEnd,
      totalSteps = Steps.between(input.steps, dayStart, dayEnd),
      hourlySteps = Steps.hourly(input.steps, dayStart, dayEnd),
      traces = TransferStays.join(days, input.activities, input.steps, input.railways),
      photos = input.photos.filter { it.takenMs in dayStart until dayEnd }.sortedBy { it.takenMs },
      notes = input.notes.filter { it.atMs in dayStart until dayEnd }.sortedBy { it.atMs },
    )
  }

  /** 移動を手段ごとの区切りに分け、乗り物の区切りには路線を推測する。路線を推測できたら、その区切りの手段は電車とする。 */
  private fun dayMove(
    move: Move,
    steps: Long,
    input: DayInput,
  ): DayMove {
    val legs =
      MoveLegs.split(move, input.activities, input.steps).map { leg ->
        val rail = input.railways?.let { RailGuess.guess(move, leg.startMs, leg.endMs, leg.mode, it) }
        if (rail != null) leg.copy(mode = MoveMode.TRAIN, rail = rail) else leg
      }
    return DayMove(move, legs, steps)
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

      // 4 時の窓の端で切った側は、記録なしに接していない
      is Move -> {
        trace.copy(
          startMs = from,
          endMs = to,
          path = clipPath(trace.path, from, to),
          afterGap = trace.afterGap && from == trace.startMs,
          beforeGap = trace.beforeGap && to == trace.endMs,
        )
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
