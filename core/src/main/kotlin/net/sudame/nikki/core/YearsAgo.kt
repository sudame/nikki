package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId

/** 何年か前の同じ日の、短いふり返り。[stays] は主な滞在を時刻順に、[photos] は小さく並べる写真。 */
data class YearsAgoGlance(
  val years: Int,
  val date: LocalDate,
  val stays: List<StayEntry>,
  val photos: List<Photo>,
)

/**
 * 1 年前の今日。その日の下に、1 年前・2 年前…の同じ日付の主な滞在と写真を出す。
 * 2 月 29 日から見ると、閏年でない年は 2 月 28 日を出す。閏年でない年の 2 月 28 日と 3 月 1 日からは、閏日を出さない。
 * 閏日の記録は、4 年ごとの 2 月 29 日にだけ出る。
 */
object YearsAgo {
  const val MAX_STAYS = 3
  const val MAX_PHOTOS = 4

  /**
   * [date] の 1 年前、2 年前…の日付を新しい順に。記録のいちばん古い点（[earliestMs]）の日より前の年は出さない。
   * 日付は 4 時で区切る。
   */
  fun dates(
    date: LocalDate,
    earliestMs: Long?,
    zone: ZoneId,
  ): List<Pair<Int, LocalDate>> {
    if (earliestMs == null) return emptyList()
    val earliest = DayClock.dateOf(earliestMs, zone)
    // minusYears は、ない日付（閏年でない年の 2 月 29 日）を月末の 2 月 28 日にする
    return generateSequence(1) { it + 1 }
      .map { it to date.minusYears(it.toLong()) }
      .takeWhile { (_, past) -> !past.isBefore(earliest) }
      .toList()
  }

  fun label(years: Int): String = "${years}年前"

  /** その日のふり返り。滞在も写真もなければ null で、何も出さない。 */
  fun glance(
    years: Int,
    timeline: DayTimeline,
  ): YearsAgoGlance? {
    val stays = mainStays(timeline)
    val photos = spread(timeline.entries.flatMap { it.photos } + timeline.loosePhotos)
    if (stays.isEmpty() && photos.isEmpty()) return null
    return YearsAgoGlance(years, timeline.date, stays, photos)
  }

  /**
   * 主な滞在。長い順に、同じ場所を除いて [MAX_STAYS] 件選び、時刻順に並べる。
   * 日の始まりや終わりにかかる滞在（たいていは寝ていた場所）は、ほかに滞在がないときだけ選ぶ。
   */
  private fun mainStays(timeline: DayTimeline): List<StayEntry> {
    val all = timeline.entries.filterIsInstance<StayEntry>()
    val inner = all.filter { it.startMs > timeline.startMs && it.endMs < timeline.endMs }
    val picked = mutableListOf<StayEntry>()
    for (entry in inner.ifEmpty { all }.sortedByDescending { it.endMs - it.startMs }) {
      if (picked.size == MAX_STAYS) break
      if (picked.none { samePlace(it, entry) }) picked += entry
    }
    return picked.sortedBy { it.startMs }
  }

  private fun samePlace(
    a: StayEntry,
    b: StayEntry,
  ): Boolean {
    if (a.place != null && a.place.id == b.place?.id) return true
    return Geo.distanceM(a.segment.latitude, a.segment.longitude, b.segment.latitude, b.segment.longitude) <= FirstVisit.NEAR_M
  }

  /** 1 日の写真から、時刻順にまんべんなく [MAX_PHOTOS] 枚まで選ぶ。 */
  private fun spread(photos: List<Photo>): List<Photo> {
    val sorted = photos.sortedBy { it.takenMs }
    if (sorted.size <= MAX_PHOTOS) return sorted
    return (0 until MAX_PHOTOS).map { sorted[it * sorted.size / MAX_PHOTOS] }
  }
}
