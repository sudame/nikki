package net.sudame.nikki.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * 名前付きの場所を訪れた 1 日。
 * [arriveMs] はその日に最初に着いた時刻、[leaveMs] は最後に出た時刻。どちらもその日の窓（4 時から翌 4 時）で切る。
 * ただし、4 時を過ぎて [PlaceVisits.MIN_SPILL_DAY_MS] に満たずに出た滞在は、前の日の続きなので、出た時刻は 4 時を過ぎた実際の時刻にする。
 * [stayedMs] はその日の窓の中でその場所にいた長さの合計。
 */
data class PlaceVisit(
  val date: LocalDate,
  val arriveMs: Long,
  val leaveMs: Long,
  val stayedMs: Long,
)

/**
 * 名前付きの場所を訪れた日を、月ごとに数える。
 * 滞在はタイムラインと同じ判定（`StayDetector`）と当て方（[Timeline.matchPlace]）で決める。一覧の日を開くと、その日のタイムラインにその場所の滞在がある。
 */
object PlaceVisits {
  /**
   * その日にこの長さ以上いたら、訪れた日と数える。
   * 滞在の判定（10 分）だけでは、前を通って信号を待った日や、駅前で少し待ち合わせた日まで数える。
   * 職場や店のように「行った」と言える日は、たいてい 30 分はいる。
   */
  const val MIN_VISIT_MS = 30 * 60_000L

  /**
   * 月の前後に読む点の長さ。1 日の窓 1 つ分にする。
   * 月の境目をまたぐ滞在も、前の月と次の月の両方で同じ長さに判定し、同じ日に数えるためである。
   */
  const val MARGIN_MS = 24 * 3_600_000L

  /** [month] の訪れた日を数えるのに読む点の範囲。終わりは含まない。 */
  fun pointRange(
    month: YearMonth,
    zone: ZoneId,
  ): Pair<Long, Long> {
    val range = Months.range(month, zone)
    return range.first - MARGIN_MS to range.last + 1 + MARGIN_MS
  }

  /**
   * [stays] のうち [place] に当たる滞在から、[month] に訪れた日を日付の順に並べる。
   * [places] は名前付きの場所のすべてで、近くにほかの場所があれば、タイムラインと同じくいちばん近い場所に当てる。
   *
   * 滞在は日の窓（4 時区切り）で切り、窓ごとにいた長さを足して [MIN_VISIT_MS] と比べる。日付ごとにまとめるので、同じ日は 1 回しか数えない。
   * 昼に一度出て戻った日も、2 つの滞在の長さを足して 1 日と数える。
   * 窓をまたぐ滞在は、始まった日に数える。4 時を過ぎてから出るまでが [MIN_SPILL_DAY_MS] に満たなければ、その分は始まった日の続きとし、次の日には数えない。
   * 深夜まで職場に残った日の次の日を、出社した日と数えないためである。
   * 4 時を過ぎても [MIN_SPILL_DAY_MS] 以上いた日（自宅や旅先で夜を越して朝までいた日、何日も続けていた日）は、その日にも数える。
   * ただし、点が [MAX_GAP_MS] より空いたところでは、滞在を切って空きをいた長さに数えない。
   * 前後が同じ場所なら点の空きをはさんでも滞在は切れないが、その日のタイムラインは前後 12 時間の点しか読まないので、それより長い空きは記録なしになる。
   * 記録の止まった週末や、記録が止まる前の 1 点だけの夜を、訪れた日と数えないためである。
   */
  fun of(
    month: YearMonth,
    zone: ZoneId,
    place: KnownPlace,
    places: List<KnownPlace>,
    stays: List<Stay>,
  ): List<PlaceVisit> =
    stays
      .filter { Timeline.matchPlace(it, places)?.id == place.id }
      .flatMap { pieces(it, zone) }
      .filter { YearMonth.from(it.date) == month }
      .groupBy { it.date }
      .mapNotNull { (date, parts) ->
        val stayed = parts.sumOf { it.leaveMs - it.arriveMs }
        if (stayed < MIN_VISIT_MS) return@mapNotNull null
        PlaceVisit(date, parts.minOf { it.arriveMs }, parts.maxOf { it.leaveMs }, stayed)
      }.sortedBy { it.date }

  /**
   * 滞在の中で、点がこれより空いたところは、いた長さに数えない。
   * タイムラインが日の前後に読む点の長さ（12 時間）にそろえる。それより長い空きは、その日のタイムラインでは記録なしになる。
   */
  const val MAX_GAP_MS = 12 * 3_600_000L

  /**
   * 滞在が始まった日の次の日にも数えるのに要る、4 時から出るまでの長さ。
   * 深夜の残業は終電やタクシーでもたいてい 4 時から 1〜2 時間のうちに終わる。自宅で夜を越した朝は、4 時から出かけるまでたいてい 4 時間はある。
   */
  const val MIN_SPILL_DAY_MS = 4 * 3_600_000L

  /** 滞在を、点の長い空きで切り、さらに日の窓で切ったもの。 */
  private fun pieces(
    stay: Stay,
    zone: ZoneId,
  ): List<PlaceVisit> = runs(stay).flatMap { (from, to) -> windows(from, to, zone) }

  /** 点が [MAX_GAP_MS] より空かずに続いている時間。始まりと終わりの組で、時刻の順。 */
  private fun runs(stay: Stay): List<Pair<Long, Long>> {
    val times = stay.points.map { it.timeMs }.sorted()
    if (times.isEmpty()) return emptyList()
    val runs = mutableListOf<Pair<Long, Long>>()
    var from = times.first()
    for ((a, b) in times.zipWithNext()) {
      if (b - a > MAX_GAP_MS) {
        runs += from to a
        from = b
      }
    }
    runs += from to times.last()
    return runs
  }

  private fun windows(
    from: Long,
    to: Long,
    zone: ZoneId,
  ): List<PlaceVisit> {
    val last = DayClock.dateOf(to, zone)
    return generateSequence(DayClock.dateOf(from, zone)) { it.plusDays(1) }
      .takeWhile { !it.isAfter(last) }
      .mapNotNull { date ->
        val start = maxOf(from, DayClock.startOf(date, zone))
        val end = minOf(to, DayClock.endOf(date, zone))
        if (end <= start) null else PlaceVisit(date, start, end, end - start)
      }.toList()
      .let(::foldSpill)
  }

  /** 最後の窓の分が [MIN_SPILL_DAY_MS] に満たなければ、前の窓の続きにする。最初の窓（始まった日）はいつも残す。 */
  private fun foldSpill(pieces: List<PlaceVisit>): List<PlaceVisit> {
    val last = pieces.lastOrNull() ?: return pieces
    if (pieces.size < 2 || last.stayedMs >= MIN_SPILL_DAY_MS) return pieces
    val previous = pieces[pieces.size - 2]
    return pieces.dropLast(2) + previous.copy(leaveMs = last.leaveMs, stayedMs = previous.stayedMs + last.stayedMs)
  }

  /**
   * 一覧を貼り付ける文字。1 行目に「2026年12月 職場 3日」、2 行目に訪れた日を並べる。
   * [name] が null なら場所の名前を入れない。Places API から引いた施設の名前は、画面に出すだけで端末の外へ持ち出さないためである。
   */
  fun text(
    month: YearMonth,
    name: String?,
    visits: List<PlaceVisit>,
  ): String {
    val head = listOfNotNull("${month.year}年${month.monthValue}月", name?.ifBlank { null }, "${visits.size}日").joinToString(" ")
    if (visits.isEmpty()) return head
    return head + "\n" + visits.joinToString("、") { "${it.date.dayOfMonth}日（${weekday(it.date)}）" }
  }

  /** 「月」「火」…。 */
  fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.JAPAN)
}
