package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** タイムラインの 1 行。滞在か移動に、歩数・写真・一言を添える。 */
sealed interface Entry {
  val segment: Segment
  val steps: Long
  val photos: List<Photo>
  val notes: List<Note>
  val startMs: Long get() = segment.startMs
  val endMs: Long get() = segment.endMs
}

data class StayEntry(
  override val segment: Stay,
  val place: KnownPlace?,
  override val steps: Long,
  override val photos: List<Photo>,
  override val notes: List<Note>,
) : Entry

data class MoveEntry(
  override val segment: Move,
  /** 手段ごとの区切り。時刻順に並び、移動の全体を覆う。 */
  val legs: List<Leg>,
  override val steps: Long,
  override val photos: List<Photo>,
  override val notes: List<Note>,
) : Entry {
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
   * 区切りごとに出す時間（ミリ秒、分の単位）。和は、移動の全体の時間を分で切り捨てたものにそろえる。
   * 区切りごとに切り捨てると、10 分・10 分・9 分と合計 30 分のように合わなくなるためである。
   */
  val legDurationsMs: List<Long>
    get() {
      val total = (endMs - startMs) / MINUTE_MS
      return Apportion.largestRemainder(legs.map { (it.endMs - it.startMs).toDouble() / MINUTE_MS }, total).map { it * MINUTE_MS }
    }

  private companion object {
    const val MINUTE_MS = 60_000L
  }
}

/** 1 日分のタイムライン。どの区間にも入れられなかった写真と一言は [loosePhotos] と [looseNotes] に残す。 */
data class DayTimeline(
  val date: LocalDate,
  val startMs: Long,
  val endMs: Long,
  val totalSteps: Long,
  val hourlySteps: List<Long>,
  val entries: List<Entry>,
  val loosePhotos: List<Photo>,
  val looseNotes: List<Note>,
)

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
   * 区間は前後の日の点も使って判定し、その日の範囲で切り取る。
   * 日をまたぐ滞在を、日の境目で 2 つに分けて判定しないためである。
   */
  fun build(
    date: LocalDate,
    zone: ZoneId,
    input: DayInput,
    rules: StayRules = StayRules(),
  ): DayTimeline {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val segments = StayDetector.segments(input.points, rules).mapNotNull { clip(it, dayStart, dayEnd) }

    val photos = input.photos.filter { it.takenMs in dayStart until dayEnd }.sortedBy { it.takenMs }
    val notes = input.notes.filter { it.timeMs in dayStart until dayEnd }.sortedBy { it.timeMs }
    val photoSlots = assign(segments, photos) { it.takenMs }
    val noteSlots = assign(segments, notes) { it.timeMs }

    val entries =
      segments.mapIndexed { i, segment ->
        val steps = Steps.between(input.steps, segment.startMs, segment.endMs)
        when (segment) {
          is Stay -> StayEntry(segment, matchPlace(segment, input.places), steps, photoSlots.placed[i], noteSlots.placed[i])
          is Move -> moveEntry(segment, steps, input, photoSlots.placed[i], noteSlots.placed[i])
        }
      }

    return DayTimeline(
      date = date,
      startMs = dayStart,
      endMs = dayEnd,
      totalSteps = Steps.between(input.steps, dayStart, dayEnd),
      hourlySteps = Steps.hourly(input.steps, dayStart, dayEnd),
      entries = entries,
      loosePhotos = photoSlots.loose,
      looseNotes = noteSlots.loose,
    )
  }

  /** 移動を手段ごとの区切りに分け、乗り物の区切りには路線を推測する。路線を推測できたら、その区切りの手段は電車とする。 */
  private fun moveEntry(
    move: Move,
    steps: Long,
    input: DayInput,
    photos: List<Photo>,
    notes: List<Note>,
  ): MoveEntry {
    val legs =
      MoveLegs.split(move, input.activities, input.steps).map { leg ->
        val rail = input.railways?.let { RailGuess.guess(move, leg.startMs, leg.endMs, leg.mode, it) }
        if (rail != null) leg.copy(mode = MoveMode.TRAIN, rail = rail) else leg
      }
    return MoveEntry(move, legs, steps, photos, notes)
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

  private fun clip(
    segment: Segment,
    startMs: Long,
    endMs: Long,
  ): Segment? {
    if (segment.endMs <= startMs || segment.startMs >= endMs) return null
    val from = max(segment.startMs, startMs)
    val to = min(segment.endMs, endMs)
    return when (segment) {
      is Stay -> segment.copy(startMs = from, endMs = to)
      is Move -> segment.copy(startMs = from, endMs = to, path = clipPath(segment.path, from, to))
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

  private class Slots<T>(
    val placed: List<List<T>>,
    val loose: List<T>,
  )

  /**
   * 時刻を含む区間に入れる。境目ちょうどの時刻は、その時刻に始まる区間に入れる。
   * 区間と区間のすき間に落ちたものは、時刻のいちばん近い区間に入れる。
   * 区間が 1 つもなければ、どこにも入れない。
   */
  private fun <T> assign(
    segments: List<Segment>,
    items: List<T>,
    timeOf: (T) -> Long,
  ): Slots<T> {
    if (segments.isEmpty()) return Slots(emptyList(), items)
    val placed = List(segments.size) { mutableListOf<T>() }
    for (item in items) {
      val t = timeOf(item)
      val inside = segments.indexOfLast { t >= it.startMs && t <= it.endMs }
      val index = if (inside >= 0) inside else segments.indices.minBy { gap(segments[it], t) }
      placed[index] += item
    }
    return Slots(placed, emptyList())
  }

  private fun gap(
    segment: Segment,
    t: Long,
  ): Long = min(abs(segment.startMs - t), abs(segment.endMs - t))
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
