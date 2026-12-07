package net.sudame.nikki.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * 名前付きの場所を訪れた 1 日。
 * [arriveMs] はその日に数えた滞在に着いた時刻、[leaveMs] は出た時刻で、どちらも実際の時刻にする。
 * ただし、何日も続く滞在の途中の日は、その日の窓（4 時から翌 4 時）の端の時刻になる。
 * [stayedMs] はその日に数えた分の長さの合計。
 */
data class PlaceVisit(
  val date: LocalDate,
  val arriveMs: Long,
  val leaveMs: Long,
  val stayedMs: Long,
)

/**
 * 名前付きの場所を訪れた日を、月ごとに数える。
 * 滞在はタイムラインと同じ判定（`StayDetector`）と当て方（[Timeline.matchPlace]）で決める。
 *
 * 数え方は次のとおり。
 * 1. その場所に当たる滞在を、点が [MAX_GAP_MS] より空いたところで切る。記録が止まった夜を、その場所にいたことにしないためである。
 * 2. 同じ場所の滞在どうしが [MAX_OUTING_MS] 未満の外出をはさむだけなら、1 つの訪れにつなぐ。深夜にコンビニへ出て戻った残業を、2 つに分けないためである。
 * 3. 長さが [MIN_VISIT_MS] 以上の訪れを、始まった日に数える。4 時前に着いた訪れは、前の日の窓に始まったので前の日に数える。
 * 4. 何日も続く訪れは、それに加えて、4 時から始まる窓の中に [MIN_SPILL_DAY_MS] 以上いた日も数える。
 *    4 時を過ぎてから出るまでがそれに満たなければ、前の日の続きとして、次の日には数えない。
 * 日付ごとにまとめるので、同じ日は 1 回しか数えない。
 */
object PlaceVisits {
  /**
   * 訪れの長さがこれ以上なら、訪れた日と数える。
   * 滞在の判定（10 分）だけでは、前を通って信号を待った日や、駅前で少し待ち合わせた日まで数える。
   * 職場や店のように「行った」と言える日は、たいてい 30 分はいる。
   */
  const val MIN_VISIT_MS = 30 * 60_000L

  /**
   * 訪れの中で、点がこれより空いたところは、いた長さに数えず、そこで訪れを切る。
   * 夕方に職場で記録が止まり、翌朝職場で戻ったのを、夜通し職場にいたことにしないためである。この空きはふつう 9 時間を超える。
   * 机に置いた端末は 2 時間ほど点を取らないことがあるので、それでは切らない。
   */
  const val MAX_GAP_MS = 6 * 3_600_000L

  /** 同じ場所の滞在どうしの間がこれより短ければ、外へ出ていた間も含めて 1 つの訪れにつなぐ。昼食やコンビニへの外出を想定する。 */
  const val MAX_OUTING_MS = 60 * 60_000L

  /**
   * 訪れが始まった日の次の日にも数えるのに要る、その日の窓の中にいた長さ。
   * 深夜の残業は終電やタクシーでもたいてい 4 時から 1〜2 時間のうちに終わる。自宅で夜を越した朝は、4 時から出かけるまでたいてい 4 時間はある。
   */
  const val MIN_SPILL_DAY_MS = 4 * 3_600_000L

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
   */
  fun of(
    month: YearMonth,
    zone: ZoneId,
    place: KnownPlace,
    places: List<KnownPlace>,
    stays: List<Stay>,
  ): List<PlaceVisit> {
    val runs = stays.filter { Timeline.matchPlace(it, places)?.id == place.id }.flatMap(::runs).sortedBy { it.first }
    return join(runs)
      .filter { (from, to) -> to - from >= MIN_VISIT_MS }
      .flatMap { (from, to) -> days(from, to, zone) }
      .filter { YearMonth.from(it.date) == month }
      .groupBy { it.date }
      .map { (date, parts) -> PlaceVisit(date, parts.minOf { it.arriveMs }, parts.maxOf { it.leaveMs }, parts.sumOf { it.stayedMs }) }
      .sortedBy { it.date }
  }

  /** 滞在の中で、点が [MAX_GAP_MS] より空かずに続いている時間。始まりと終わりの組で、時刻の順。 */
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

  /** [MAX_OUTING_MS] 未満の間をはさむだけの続きを、1 つにつなぐ。 */
  private fun join(runs: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
    val joined = mutableListOf<Pair<Long, Long>>()
    for (run in runs) {
      val previous = joined.lastOrNull()
      if (previous != null && run.first - previous.second < MAX_OUTING_MS) {
        joined[joined.lastIndex] = previous.first to maxOf(previous.second, run.second)
      } else {
        joined += run
      }
    }
    return joined
  }

  /**
   * 訪れを数える日。始まった日はいつも数え、そのあとの日は窓の中に [MIN_SPILL_DAY_MS] 以上いたときだけ数える。
   * 最後の窓の分がそれに満たなければ、前の日の続きにし、出た時刻は実際の時刻にする。
   */
  private fun days(
    from: Long,
    to: Long,
    zone: ZoneId,
  ): List<PlaceVisit> {
    val last = DayClock.dateOf(to, zone)
    val pieces =
      generateSequence(DayClock.dateOf(from, zone)) { it.plusDays(1) }
        .takeWhile { !it.isAfter(last) }
        .mapNotNull { date ->
          val start = maxOf(from, DayClock.startOf(date, zone))
          val end = minOf(to, DayClock.endOf(date, zone))
          if (end <= start) null else PlaceVisit(date, start, end, end - start)
        }.toList()
    val tail = pieces.lastOrNull() ?: return pieces
    if (pieces.size < 2 || tail.stayedMs >= MIN_SPILL_DAY_MS) return pieces
    val previous = pieces[pieces.size - 2]
    return pieces.dropLast(2) + previous.copy(leaveMs = tail.leaveMs, stayedMs = previous.stayedMs + tail.stayedMs)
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
