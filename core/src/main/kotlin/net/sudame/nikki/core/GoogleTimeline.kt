package net.sudame.nikki.core

import java.time.OffsetDateTime

/**
 * Google マップのタイムラインを書き出した JSON の 1 区間。
 * JSON の読み取りは :app が行い、ここでは nikki の記録（位置の点と動きの知らせ）への変換だけをする。
 */
sealed interface TimelineSegment {
  /** 滞在。`visit` の区間。 */
  data class Visit(
    val startMs: Long,
    val endMs: Long,
    val latitude: Double,
    val longitude: Double,
    val semanticType: String?,
    /** Google の場所 ID。施設の名前を引くのに使う。 */
    val placeId: String? = null,
  ) : TimelineSegment

  /** 移動。`activity` の区間。手段は `topCandidate.type`（WALKING、IN_TRAIN など）。 */
  data class Activity(
    val startMs: Long,
    val endMs: Long,
    val start: Pair<Double, Double>,
    val end: Pair<Double, Double>,
    val type: String?,
  ) : TimelineSegment

  /** 経路。`timelinePath` の点の並び。 */
  data class Path(
    val points: List<Pair<Long, Pair<Double, Double>>>,
  ) : TimelineSegment
}

/** よく行く場所。`userLocationProfile.frequentPlaces` の 1 件。 */
data class FrequentPlace(
  val label: String?,
  val latitude: Double,
  val longitude: Double,
)

/** 変換した記録。[visits] は、場所 ID のある滞在だけ。 */
data class ImportedRecords(
  val points: List<LocationPoint>,
  val activities: List<ActivityEvent>,
  val visits: List<ImportedVisit> = emptyList(),
)

object GoogleTimeline {
  /** 滞在の間に打つ点の間隔。nikki が止まっている間に取る間隔に合わせる。 */
  private const val VISIT_STEP_MS = 10 * 60_000L

  /** 書き出しには精度が入っていないので、滞在と経路の点にそれらしい精度を付ける。 */
  private const val VISIT_ACCURACY_M = 20f
  private const val PATH_ACCURACY_M = 30f

  private val latLng = Regex("""(-?\d+(?:\.\d+)?)°?\s*,\s*(-?\d+(?:\.\d+)?)°?""")

  /** 「35.1234567°, 139.7654321°」を緯度と経度にする。読めなければ null。 */
  fun parseLatLng(text: String): Pair<Double, Double>? =
    latLng.find(text)?.let { match ->
      val (lat, lon) = match.destructured
      lat.toDouble() to lon.toDouble()
    }

  /** 「2026-01-10T09:00:00.000+09:00」を Unix 時刻のミリ秒にする。 */
  fun parseTime(text: String): Long = OffsetDateTime.parse(text).toInstant().toEpochMilli()

  /** 移動の手段を Activity Recognition の種類に読み替える。分からなければ null。 */
  fun activityKind(type: String?): ActivityKind? =
    when (type) {
      "WALKING", "ON_FOOT", "HIKING" -> ActivityKind.WALKING

      "RUNNING" -> ActivityKind.RUNNING

      "CYCLING" -> ActivityKind.ON_BICYCLE

      "IN_TRAIN", "IN_SUBWAY", "IN_TRAM" -> ActivityKind.IN_TRAIN

      "IN_BUS" -> ActivityKind.IN_BUS

      "IN_PASSENGER_VEHICLE" -> ActivityKind.IN_CAR

      null, "UNKNOWN_ACTIVITY_TYPE" -> null

      // 飛行機・船・バイクなど、残りはどれも乗り物
      else -> ActivityKind.IN_VEHICLE
    }

  /**
   * 区間を nikki の記録に変える。[beforeMs] より前の分だけを残す。
   * nikki 自身が記録を始めた時刻を渡し、取り込んだ記録と重ならないようにする。
   *
   * 滞在は、nikki が止まっている間に取る記録と同じく、10 分おきの点にする。
   * そうすると、取り込んだ日も自分で記録した日も、同じ判定（[StayDetector]）で区間に分けられる。
   *
   * 区間を区切って順に変換するときは、前後の区切りの始まり（[startsMs]）を [otherStartsMs] に渡す。
   * 区切りの最後の移動が次の区切りの区間と重なっていても、まとめて変換したときと同じく、次の区間を優先するためである。
   * 次の区切りの最初の区間だけでは足りない。最初の区間が前の移動と同じ時刻に始まると、重なりを見落とす。
   */
  fun convert(
    segments: List<TimelineSegment>,
    beforeMs: Long = Long.MAX_VALUE,
    otherStartsMs: List<Long> = emptyList(),
  ): ImportedRecords {
    val points = mutableListOf<LocationPoint>()
    val activities = mutableListOf<ActivityEvent>()
    val visits = mutableListOf<ImportedVisit>()
    // 移動の区間の、始まりの知らせの位置と終わりの時刻
    val ends = mutableListOf<Pair<Int, Long>>()
    for (segment in segments) {
      when (segment) {
        is TimelineSegment.Visit -> {
          var t = segment.startMs
          while (t < segment.endMs) {
            points += LocationPoint(t, segment.latitude, segment.longitude, VISIT_ACCURACY_M)
            t += VISIT_STEP_MS
          }
          points += LocationPoint(segment.endMs, segment.latitude, segment.longitude, VISIT_ACCURACY_M)
          activities += ActivityEvent(segment.startMs, ActivityKind.STILL, imported = true)
          segment.placeId?.let { visits += ImportedVisit(segment.startMs, segment.endMs, segment.latitude, segment.longitude, it) }
        }

        is TimelineSegment.Activity -> {
          points += LocationPoint(segment.startMs, segment.start.first, segment.start.second, PATH_ACCURACY_M)
          points += LocationPoint(segment.endMs, segment.end.first, segment.end.second, PATH_ACCURACY_M)
          // 手段が書いていなくても、動いていたことは分かる
          ends += activities.size to segment.endMs
          activities += ActivityEvent(segment.startMs, activityKind(segment.type) ?: ActivityKind.MOVING, imported = true)
        }

        is TimelineSegment.Path -> {
          segment.points.mapTo(points) { (time, at) -> LocationPoint(time, at.first, at.second, PATH_ACCURACY_M) }
        }
      }
    }
    val closings = closings(activities, ends, beforeMs, otherStartsMs)
    return ImportedRecords(
      points = points.filter { it.timeMs < beforeMs }.distinctBy { it.timeMs to (it.latitude to it.longitude) },
      activities = (activities.filter { it.timeMs < beforeMs } + closings).sortedBy { it.timeMs },
      visits = visits.filter { it.startMs < beforeMs },
    )
  }

  /**
   * 移動の区間の終わりで、移動が終わったと知らせる（止まっていた知らせにする）。区間の終わりから先の、Google も分からなかった空きを、
   * 移動の知らせが覆ってしまわないためである。[ends] は、移動の区間の始まりの知らせの位置と、終わりの時刻。
   * - 終わりの時刻か、始まりの後から終わりまでに、ほかの区間が始まっていれば閉じない。次の区間が引き継ぐ（重なりは次の区間を優先する）
   * - 長さのない区間も、自分の始まりは数えずに判定して閉じる
   * - [beforeMs]（自分で記録を始めた時刻）をまたぐ区間は、そこで閉じる。取り込んだ知らせが、自分の記録の期間に効き続けないためである
   * - [otherStartsMs]（前後の区切りの区間の始まり）も、ほかの区間の始まりとして数える
   */
  private fun closings(
    activities: List<ActivityEvent>,
    ends: List<Pair<Int, Long>>,
    beforeMs: Long,
    otherStartsMs: List<Long>,
  ): List<ActivityEvent> =
    ends.mapNotNull { (index, endMs) ->
      val startMs = activities[index].timeMs
      if (startMs >= beforeMs) return@mapNotNull null
      val closeMs = minOf(endMs, beforeMs)
      // 記録を始めた時刻から後に始まる区間は取り込まないので、引き継ぐ区間に数えない
      val others = (activities.filterIndexed { i, _ -> i != index }.map { it.timeMs } + otherStartsMs).filter { it < beforeMs }
      if (others.any { it == closeMs || (it in (startMs + 1)..closeMs) }) return@mapNotNull null
      ActivityEvent(closeMs, ActivityKind.STILL, imported = true)
    }

  /** 区間の並びの、滞在と移動の始まり。経路には始まりの知らせがないので飛ばす。 */
  fun startsMs(segments: List<TimelineSegment>): List<Long> =
    segments.mapNotNull {
      when (it) {
        is TimelineSegment.Visit -> it.startMs
        is TimelineSegment.Activity -> it.startMs
        is TimelineSegment.Path -> null
      }
    }

  /** よく行く場所のうち、自宅と職場に名前を付ける。ほかの場所は地名に任せる。 */
  fun namedPlaces(places: List<FrequentPlace>): List<Triple<String, Double, Double>> =
    places.mapNotNull { place ->
      val name =
        when (place.label) {
          "HOME" -> "自宅"
          "WORK" -> "職場"
          else -> return@mapNotNull null
        }
      Triple(name, place.latitude, place.longitude)
    }
}
