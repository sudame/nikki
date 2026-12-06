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
   */
  fun convert(
    segments: List<TimelineSegment>,
    beforeMs: Long = Long.MAX_VALUE,
  ): ImportedRecords {
    val points = mutableListOf<LocationPoint>()
    val activities = mutableListOf<ActivityEvent>()
    val visits = mutableListOf<ImportedVisit>()
    val ends = mutableListOf<Long>()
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
          activities += ActivityEvent(segment.startMs, activityKind(segment.type) ?: ActivityKind.MOVING, imported = true)
          ends += segment.endMs
        }

        is TimelineSegment.Path -> {
          segment.points.mapTo(points) { (time, at) -> LocationPoint(time, at.first, at.second, PATH_ACCURACY_M) }
        }
      }
    }
    // 移動の区間の終わりに次の区間が始まっていなければ、そこで移動が終わったと知らせる（止まっていた知らせにする）。
    // 区間の終わりから先の、Google も分からなかった空きを、移動の知らせが覆ってしまわないためである
    val starts = activities.map { it.timeMs }.toSet()
    val closed = activities + ends.filter { it !in starts }.map { ActivityEvent(it, ActivityKind.STILL, imported = true) }
    return ImportedRecords(
      points = points.filter { it.timeMs < beforeMs }.distinctBy { it.timeMs to (it.latitude to it.longitude) },
      activities = closed.filter { it.timeMs < beforeMs }.sortedBy { it.timeMs },
      visits = visits.filter { it.startMs < beforeMs },
    )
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
