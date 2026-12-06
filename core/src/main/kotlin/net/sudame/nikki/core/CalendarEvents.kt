package net.sudame.nikki.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.max
import kotlin.math.min

/**
 * 端末のカレンダーの予定 1 件。繰り返しの予定なら 1 回分。
 * 終日の予定は、カレンダーの決まりで [startMs] と [endMs] が UTC の 0 時になっている。終わりの日は含まない。
 */
data class CalendarEvent(
  val title: String,
  val startMs: Long,
  val endMs: Long,
  val allDay: Boolean = false,
  /** 予定そのものが取り消されている。 */
  val canceled: Boolean = false,
  /** 自分が招待を辞退している。 */
  val declined: Boolean = false,
)

/** 1 日に出す予定。どれも時刻の順に並べる。 */
data class DayEvents(
  /** 終日の予定。日の見出しに出す。 */
  val allDay: List<CalendarEvent> = emptyList(),
  /** 滞在の始まりの時刻ごとの、その滞在に添える予定。 */
  val byStay: Map<Long, List<CalendarEvent>> = emptyMap(),
  /** 時刻のある予定のうち、時刻の重なる滞在がないもの。 */
  val unmatched: List<CalendarEvent> = emptyList(),
) {
  val isEmpty: Boolean get() = allDay.isEmpty() && byStay.isEmpty() && unmatched.isEmpty()
}

/** 並べる予定のうち、出すもの（[shown]）と、畳んで「ほか n 件」とだけ出す数（[hidden]）。 */
data class FoldedEvents(
  val shown: List<CalendarEvent>,
  val hidden: Int,
)

object CalendarEvents {
  /** 1 つの滞在や日の見出しに、畳まずに出す予定の数。 */
  const val MAX_SHOWN = 3

  /** Google カレンダーの祝日のカレンダーは、所有者がこの形の ID になる（例「ja.japanese#holiday@…」）。 */
  private const val HOLIDAY_SUFFIX = "#holiday@group.v.calendar.google.com"

  /**
   * [date]（4 時区切り）に出す予定を、終日の予定・滞在に添える予定・滞在のない予定に分ける。
   * 時刻のある予定は、時刻の重なりがいちばん長い滞在に添える。同じ長さなら早い滞在に添える。
   * 長さのない予定は、その時刻を含む滞在に添える。
   * 取り消した予定、辞退した予定、名前のない予定は出さない。同じ名前・同じ時刻の予定は 1 つにまとめる。
   * 名前のない予定は、共有されたカレンダーの「予定あり」の枠のように中身の分からないものが多く、並べても日記の手がかりにならない。
   */
  fun arrange(
    date: LocalDate,
    zone: ZoneId,
    events: List<CalendarEvent>,
    entries: List<Entry>,
  ): DayEvents {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val shown =
      events
        .filter { !it.canceled && !it.declined && it.endMs >= it.startMs }
        .map { it.copy(title = it.title.trim()) }
        .filter { it.title.isNotEmpty() }
        .distinctBy { listOf(it.title, it.startMs, it.endMs, it.allDay) }

    val allDay =
      shown
        .filter { it.allDay && onDate(it, date) }
        .sortedWith(compareBy({ it.startMs }, { it.title }))
    val timed =
      shown
        .filter { !it.allDay && within(it, dayStart, dayEnd) }
        .sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.title }))

    val stays = entries.filterIsInstance<StayEntry>()
    val byStay = mutableMapOf<Long, MutableList<CalendarEvent>>()
    val unmatched = mutableListOf<CalendarEvent>()
    for (event in timed) {
      val stay = stayFor(event, stays)
      if (stay == null) unmatched += event else byStay.getOrPut(stay.startMs) { mutableListOf() } += event
    }
    return DayEvents(allDay, byStay, unmatched)
  }

  /** 終日の予定が [date] の日にかかるか。終日の予定の日付は時刻帯によらないので、UTC のまま日付に直す。 */
  private fun onDate(
    event: CalendarEvent,
    date: LocalDate,
  ): Boolean {
    val first = utcDate(event.startMs)
    val end = utcDate(event.endMs).let { if (it.isAfter(first)) it else first.plusDays(1) }
    return !date.isBefore(first) && date.isBefore(end)
  }

  private fun utcDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

  private fun within(
    event: CalendarEvent,
    from: Long,
    to: Long,
  ): Boolean =
    if (event.startMs == event.endMs) {
      event.startMs in from until to
    } else {
      overlap(event, from, to) > 0
    }

  private fun overlap(
    event: CalendarEvent,
    from: Long,
    to: Long,
  ): Long = min(event.endMs, to) - max(event.startMs, from)

  private fun stayFor(
    event: CalendarEvent,
    stays: List<StayEntry>,
  ): StayEntry? {
    if (event.startMs == event.endMs) return stays.firstOrNull { event.startMs >= it.startMs && event.startMs < it.endMs }
    // maxByOrNull は同じ値なら先のものを返すので、重なりが同じなら早い滞在になる
    return stays
      .map { it to overlap(event, it.startMs, it.endMs) }
      .filter { it.second > 0 }
      .maxByOrNull { it.second }
      ?.first
  }

  /**
   * 予定の時刻の書き方。「10:00〜11:30」。前の日から続く予定は始まりを、次の日へ続く予定は終わりを省く。
   * どちらも省くことになる予定と終日の予定は「終日」とする。
   */
  fun span(
    event: CalendarEvent,
    date: LocalDate,
    zone: ZoneId,
  ): String {
    if (event.allDay) return "終日"
    if (event.startMs == event.endMs) return Format.clock(event.startMs, date, zone)
    val start = event.startMs.takeIf { it >= DayClock.startOf(date, zone) }?.let { Format.clock(it, date, zone) }
    val end = event.endMs.takeIf { it <= DayClock.endOf(date, zone) }?.let { Format.clock(it, date, zone) }
    if (start == null && end == null) return "終日"
    return "${start.orEmpty()}〜${end.orEmpty()}"
  }

  /**
   * Google カレンダーの祝日のカレンダーか。所有者のアカウント（`Calendars.OWNER_ACCOUNT`）で見分ける。
   * 祝日はアプリの中で別に出すので、このカレンダーの予定は読まない。
   */
  fun isHolidayCalendar(ownerAccount: String?): Boolean = ownerAccount?.endsWith(HOLIDAY_SUFFIX, ignoreCase = true) == true

  /** 並べた予定を、先頭の [MAX_SHOWN] 件と、残りの数に分ける。 */
  fun fold(events: List<CalendarEvent>): FoldedEvents = FoldedEvents(events.take(MAX_SHOWN), (events.size - MAX_SHOWN).coerceAtLeast(0))

  /**
   * そのカレンダーの予定を読むか。[chosen] は本人が選んだカレンダーの ID で、まだ一度も選んでいなければ null（すべて読む）。
   * 祝日のカレンダーは、選んでいても読まない。
   */
  fun reads(
    calendarId: Long,
    ownerAccount: String?,
    chosen: Set<Long>?,
  ): Boolean = !isHolidayCalendar(ownerAccount) && (chosen == null || calendarId in chosen)

  /**
   * カレンダー [id] のチェックを [shown] にしたあとの、選んだカレンダーの ID。
   * まだ一度も選んでいなければ（[chosen] が null）、表示中のカレンダー [all] をすべて選んでいたものとして扱う。
   * すべて出していてチェックを付けただけなら、選んでいないまま（null）にする。
   */
  fun choose(
    chosen: Set<Long>?,
    all: List<Long>,
    id: Long,
    shown: Boolean,
  ): Set<Long>? {
    if (chosen == null && shown) return null
    val base = chosen ?: all.toSet()
    return if (shown) base + id else base - id
  }
}
