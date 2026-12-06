package net.sudame.nikki.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/** 1 日（4 時区切り）を、過ごし方の違う時間帯に分けたもの。[fromHour] は 4 時からの続きで数え、深夜は 24 から。 */
enum class TimeBand(
  val label: String,
  val fromHour: Int,
) {
  EARLY("早朝", 4),
  MORNING("朝", 7),
  MIDDAY("昼", 10),
  AFTERNOON("午後", 14),
  EVENING("夕方", 17),
  NIGHT("夜", 20),
  LATE("深夜", 24),
  ;

  companion object {
    fun of(
      timeMs: Long,
      zone: ZoneId,
    ): TimeBand {
      val hour = hourOf(timeMs, zone)
      val continued = if (hour < DayClock.BOUNDARY_HOUR) hour + 24 else hour
      return entries.last { it.fromHour <= continued }
    }

    fun hourOf(
      timeMs: Long,
      zone: ZoneId,
    ): Int = Instant.ofEpochMilli(timeMs).atZone(zone).hour
  }
}

/** 緯度経度の範囲。DB から近くの点を読むのに使う。 */
data class Bounds(
  val minLatitude: Double,
  val maxLatitude: Double,
  val minLongitude: Double,
  val maxLongitude: Double,
) {
  companion object {
    private const val METERS_PER_DEGREE = 111_320.0

    /** 中心から [radiusM] の円を囲む範囲。 */
    fun around(
      latitude: Double,
      longitude: Double,
      radiusM: Double,
    ): Bounds {
      val dLat = radiusM / METERS_PER_DEGREE
      val dLon = radiusM / (METERS_PER_DEGREE * cos(Math.toRadians(latitude)))
      return Bounds(latitude - dLat, latitude + dLat, longitude - dLon, longitude + dLon)
    }
  }
}

/** 同じ場所に過去に滞在した日数と、時間帯ごとの日数。 */
data class PastStays(
  val days: Int,
  val bands: Map<TimeBand, Int>,
) {
  companion object {
    /** 滞在の中心からこの距離までの点を、同じ場所にいた点とみなす。名前付きの場所の範囲（30m）より少し広くとり、位置の誤差を許す。 */
    const val RADIUS_M = 50.0

    /** さかのぼる長さ。生活の変わる前の古い習慣まで数えないよう、1 年にとどめる。 */
    const val LOOKBACK_MS = 365L * 24 * 3_600_000L

    /** その日に同じ場所の点がこの長さ以上にわたっていれば、滞在した日と数える。前を通っただけの日を数えないためで、滞在の判定（10 分）に合わせる。 */
    const val MIN_SPAN_MS = 10 * 60_000L

    val NONE = PastStays(0, emptyMap())

    /** [RADIUS_M] の円を囲む範囲。 */
    fun bounds(
      latitude: Double,
      longitude: Double,
    ): Bounds = Bounds.around(latitude, longitude, RADIUS_M)

    /** 滞在より前の [points] から、同じ場所に滞在した日を数える。日は 4 時で区切る。 */
    fun of(
      latitude: Double,
      longitude: Double,
      points: List<LocationPoint>,
      zone: ZoneId,
    ): PastStays {
      val days =
        points
          .filter { Geo.distanceM(latitude, longitude, it.latitude, it.longitude) <= RADIUS_M }
          .groupBy { DayClock.dateOf(it.timeMs, zone) }
          .values
          .filter { day -> day.maxOf { it.timeMs } - day.minOf { it.timeMs } >= MIN_SPAN_MS }
      val bands =
        days
          .flatMap { day -> day.map { TimeBand.of(it.timeMs, zone) }.distinct() }
          .groupingBy { it }
          .eachCount()
          .toSortedMap()
      return PastStays(days.size, bands)
    }
  }
}

/** Jev に渡す滞在の様子。施設名・場所 ID・座標は入れない。 */
data class StayFacts(
  val startMs: Long,
  val endMs: Long,
  val zone: ZoneId,
  val past: PastStays,
)

/** 滞在に自動で当てる施設の決め方。 */
sealed interface AutoPick {
  /** 規則で決まった。null なら当てる施設がない。 */
  data class Decided(
    val candidate: PlaceCandidate?,
  ) : AutoPick

  /** 規則では決めにくいので Jev に問う。[options] の順が候補の番号になる。答えが使えなければ [fallback]（規則で選んだ施設）。 */
  data class Ask(
    val options: List<RankedCandidate>,
    val fallback: PlaceCandidate?,
  ) : AutoPick
}

/**
 * 滞在に自動で当てる施設を、近くの施設の候補から選ぶ。
 * 規則（[PlaceCandidates.best]）で決めにくいときだけ、TypeSafe AI の判断モデル Jev に選ばせる。
 * Jev には施設の種類・距離・駅かどうかと、滞在の時刻・長さ・曜日・過去の滞在だけを送る。施設名・場所 ID・座標は送らない。
 */
object AutoPlace {
  /** 版を固定する。別名（jev-latest）は新しい版が出ると動き、[MIN_PROBABILITY] を決めたときと答えが変わりうる。 */
  const val MODEL = "jev-1.14.0"
  const val QUESTION_ID = "place"

  /**
   * 最後の点からこれより短い間しか経っていない滞在は、まだ続いているとみなす。止まっている間は 10 分おきに点を取るので、その間隔に余裕を足す。
   * 続いている滞在は長さが決まらないので、Jev に問わず、当てた施設も保存しない。
   */
  const val ONGOING_MS = 20 * 60_000L

  /** 駅の近くでこれより短い滞在は、乗り換えや待ち合わせとみなし、規則どおり駅を当てる。 */
  const val SHORT_STAY_MS = 30 * 60_000L

  /**
   * 駅がなく、いちばん近い施設がこの距離以内で、次に近い施設が [CLEAR_GAP_M] 以上遠ければ、Jev に問わずにいちばん近い施設を当てる。
   * 滞在の中心が施設の上にほぼ重なっている場合である。
   */
  const val CLEAR_NEAREST_M = 20.0

  /** [CLEAR_NEAREST_M] の、次に近い施設との距離の差。滞在の中心は数十 m ずれうるので、それを超える差をとる。 */
  const val CLEAR_GAP_M = 30.0

  /**
   * Jev の答えを使う、いちばん高い確率の下限。これを下回ったら規則で選ぶ。
   * Jev の文書（Confidence）が、人に確かめずに動かす下限の例に挙げる値で、選んだ候補がほかの候補の 2 倍ありそうなときにあたる。
   * 0.5 にすると、候補が 2 つのときは必ず Jev の答えを使うことになり、迷っているときに規則へ戻せない。
   */
  const val MIN_PROBABILITY = 0.67

  /** Jev に渡す候補の数の上限。遠い候補ほど当たらないので、近い順に切る。 */
  const val MAX_OPTIONS = 8

  /** 駅の候補の数の上限。 */
  private const val MAX_STATIONS = 3

  /** どの施設にも付く種類。区別の役に立たないので送らない。 */
  private val GENERIC_TYPES = setOf("point_of_interest", "establishment")

  private val INSTRUCTIONS =
    "スマートフォンの位置の記録から、ある人がこのあたりに滞在したことが分かっている。" +
      "近くの施設の候補のうち、この人が滞在していた施設はどれか。" +
      "distance_m は滞在の中心から施設の地点までの距離で、位置の記録には数十メートルの誤差がある。" +
      "駅は建物が大きく、駅の地点は滞在の中心から離れがちである。" +
      "stay の曜日・開始の時刻・長さと施設の種類から、そこで過ごす時間として自然かを考える。" +
      "past_stays_here は、同じ場所に過去 1 年に滞在した日数と、時間帯ごとの日数。"

  /**
   * 駅が近くにあっても、近くの施設を探して候補に入れるか。
   * 短い滞在なら駅に決まるので、施設を探さない（Places API の問い合わせを増やさない）。
   */
  fun wantsNearbyBesideStation(durationMs: Long): Boolean = durationMs > SHORT_STAY_MS

  fun isOngoing(
    endMs: Long,
    nowMs: Long,
  ): Boolean = nowMs - endMs < ONGOING_MS

  /** 候補から、規則で決めるか Jev に問うかを決める。 */
  fun decide(
    latitude: Double,
    longitude: Double,
    candidates: List<PlaceCandidate>,
    durationMs: Long,
  ): AutoPick {
    val rule = PlaceCandidates.best(latitude, longitude, candidates)
    val eligible =
      candidates
        .filter { it.placeId != null }
        .map { RankedCandidate(it, Geo.distanceM(latitude, longitude, it.latitude, it.longitude)) }
        .filter { (it.candidate.isStation && it.distanceM <= PlaceCandidates.STATION_RADIUS_M) || it.distanceM <= PlaceCandidates.NEAREST_RADIUS_M }
        .sortedBy { it.distanceM }
        .distinctBy { it.candidate.placeId }
    val stations = eligible.filter { it.candidate.isStation }.take(MAX_STATIONS)
    val options = (stations + eligible.filterNot { it.candidate.isStation }.take(MAX_OPTIONS - stations.size)).sortedBy { it.distanceM }
    return when {
      options.size <= 1 -> AutoPick.Decided(rule)
      rule?.isStation == true && durationMs <= SHORT_STAY_MS -> AutoPick.Decided(rule)
      stations.isEmpty() && options[0].distanceM <= CLEAR_NEAREST_M && options[1].distanceM - options[0].distanceM >= CLEAR_GAP_M -> AutoPick.Decided(rule)
      else -> AutoPick.Ask(options, rule)
    }
  }

  /** 候補の番号。Jev には施設名や場所 ID の代わりにこれを見せる。 */
  fun optionId(index: Int): String = "候補${index + 1}"

  /** Jev の System One API に送る本文。 */
  fun request(
    ask: AutoPick.Ask,
    facts: StayFacts,
  ): String {
    val start = Instant.ofEpochMilli(facts.startMs).atZone(facts.zone)
    val stay =
      linkedMapOf(
        "weekday" to start.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.JAPANESE),
        "start" to "${start.hour}時台（${TimeBand.of(facts.startMs, facts.zone).label}）",
        "duration_min" to roundTo((facts.endMs - facts.startMs) / 60_000.0, 5),
      )
    val past =
      linkedMapOf(
        "days" to facts.past.days,
        "time_bands" to
          facts.past.bands.entries
            .associate { (band, count) -> band.label to count },
      )
    val criteria = ask.options.withIndex().associate { (i, option) -> optionId(i) to describe(option) }
    return JsonText.write(
      linkedMapOf(
        "model" to MODEL,
        "state" to linkedMapOf("stay" to stay, "past_stays_here" to past),
        "questions" to
          linkedMapOf(
            QUESTION_ID to
              linkedMapOf(
                "type" to "choice",
                "instructions" to INSTRUCTIONS,
                "criteria" to criteria,
              ),
          ),
      ),
    )
  }

  private fun describe(option: RankedCandidate): Map<String, Any> {
    val types = option.candidate.types.filterNot { it in GENERIC_TYPES }
    return linkedMapOf(
      "primary_type" to (option.candidate.primaryType ?: types.firstOrNull() ?: "unknown"),
      "types" to types,
      "distance_m" to roundTo(option.distanceM, 5),
      "is_station" to option.candidate.isStation,
    )
  }

  private fun roundTo(
    value: Double,
    step: Int,
  ): Int = (value / step).roundToInt() * step

  /**
   * Jev の答え（候補の番号ごとの確率）から施設を選ぶ。
   * 答えがない・番号が問いと合わない・確率が 0 から 1 に収まらない・いちばん高い確率が [MIN_PROBABILITY] を下回るときは、規則で選んだ施設を返す。
   */
  fun interpret(
    ask: AutoPick.Ask,
    probabilities: Map<String, Double>?,
  ): PlaceCandidate? {
    val ids = ask.options.indices.map(::optionId)
    if (probabilities == null || probabilities.keys != ids.toSet()) return ask.fallback
    if (probabilities.values.any { !it.isFinite() || it < 0.0 || it > 1.0 }) return ask.fallback
    val (top, probability) = probabilities.entries.maxByOrNull { it.value } ?: return ask.fallback
    if (probability < MIN_PROBABILITY) return ask.fallback
    return ask.options[ids.indexOf(top)].candidate
  }
}
