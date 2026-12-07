package net.sudame.nikki.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.max
import kotlin.math.min

/**
 * 端末のカレンダーの予定 1 件。繰り返しの予定なら 1 回分。長さのあるできごと（時刻だけの予定は点のできごと）。
 * 終日の予定は、カレンダーの決まりで [startMs] と [endMs] が UTC の 0 時になっている。終わりの日は含まない。
 * 予定の中身（[title]）は保存しないので、保存する処理に渡せない型で持つ。
 */
data class CalendarEvent(
  val title: ShownOnly,
  override val startMs: Long,
  override val endMs: Long,
  val allDay: Boolean = false,
  /** 予定そのものが取り消されている。 */
  val canceled: Boolean = false,
  /** 自分が招待を辞退している。 */
  val declined: Boolean = false,
) : Happening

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

/**
 * 並べる予定のうち、出すもの（[shown]）と、畳んだ数（[hidden]）。
 * [toggle] は開け閉めの文言で、畳んでいれば「ほか n 件」、開いていれば「たたむ」。畳むほどなければ null。
 */
data class FoldedEvents<T>(
  val shown: List<T>,
  val hidden: Int,
  val toggle: String?,
)

object CalendarEvents {
  /** 1 つの滞在や日の見出しに、畳まずに出す予定の数。 */
  const val MAX_SHOWN = 3

  /** Google カレンダーの祝日のカレンダーは、所有者がこの形の ID になる（例「ja.japanese#holiday@…」）。 */
  private const val HOLIDAY_SUFFIX = "#holiday@group.v.calendar.google.com"

  /** [calendarKey] の区切り。アカウント名などに入らない制御文字にする。 */
  private const val KEY_SEPARATOR = "\u001f"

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
    traces: List<DayTrace>,
  ): DayEvents {
    val dayStart = DayClock.startOf(date, zone)
    val dayEnd = DayClock.endOf(date, zone)
    val shown =
      events
        .filter { !it.canceled && !it.declined && it.endMs >= it.startMs }
        .map { it.copy(title = ShownOnly(it.title.forScreen.trim())) }
        .filter { it.title.forScreen.isNotEmpty() }
        .distinctBy { listOf(it.title, it.startMs, it.endMs, it.allDay) }

    val allDay =
      shown
        .filter { it.allDay && onDate(it, date) }
        .sortedWith(compareBy({ it.startMs }, { it.title.forScreen }))
    val timed =
      shown
        .filter { !it.allDay && within(it, dayStart, dayEnd) }
        .sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.title.forScreen }))

    val stays = traces.filterIsInstance<DayStay>()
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
    stays: List<DayStay>,
  ): DayStay? {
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

  /** 並べた予定（滞在の行では、予定と運動を時刻の順に混ぜたもの）を、先頭の [MAX_SHOWN] 件と残りの数に分ける。[open] なら畳まずに全部出す。 */
  fun <T> fold(
    events: List<T>,
    open: Boolean = false,
  ): FoldedEvents<T> {
    val hidden = (events.size - MAX_SHOWN).coerceAtLeast(0)
    if (hidden == 0) return FoldedEvents(events, 0, null)
    return if (open) FoldedEvents(events, hidden, "たたむ") else FoldedEvents(events.take(MAX_SHOWN), hidden, "ほか $hidden 件")
  }

  /**
   * カレンダーを選んだことを覚えるための鍵。端末の中の行 ID（`Calendars._ID`）はアカウントを入れ直すと変わるので、
   * アカウントの種類・アカウント名・所有者・名前（`Calendars.NAME`、なければ表示名）から作る。
   */
  fun calendarKey(
    accountType: String?,
    accountName: String?,
    ownerAccount: String?,
    name: String?,
  ): String = listOf(accountType, accountName, ownerAccount, name).joinToString(KEY_SEPARATOR) { it.orEmpty() }

  /**
   * 行 ID と [calendarKey] の組から、行 ID ごとの鍵を作る。名前のないカレンダーなどで鍵がぶつかったものだけ、行 ID を足して区別する。
   * 区別した鍵はアカウントを入れ直すと変わるが、片方のチェックで両方が切り替わるよりよい。
   */
  fun distinctKeys(calendars: List<Pair<Long, String>>): Map<Long, String> {
    val counts = calendars.groupingBy { it.second }.eachCount()
    return calendars.associate { (id, key) -> id to if (counts.getValue(key) > 1) "$key$KEY_SEPARATOR#$id" else key }
  }

  /**
   * 保存した選択 [chosen] の鍵を、[distinctKeys] で区別した端末の鍵 [keys]（行 ID ごと）に移す。
   * 選んだカレンダーと鍵のぶつかるカレンダーがあとから増えると、どちらの鍵にも行 ID が付き、選んだ鍵が端末からなくなる。
   * そのときは、行 ID のいちばん小さい方（前からある方）へ選択を移す。増えた方は、ほかのあとから足したカレンダーと同じく選ばない。
   * 反対に、ぶつかっていた相手が消えて行 ID の付かない鍵に戻ったら、同じ行 ID のカレンダーの鍵へ選択を戻す。
   */
  fun carry(
    chosen: Set<String>?,
    keys: Map<Long, String>,
  ): Set<String>? {
    if (chosen == null) return null
    val existing = keys.values.toSet()
    return chosen
      .map { key ->
        if (key in existing) return@map key
        keys.entries.firstOrNull { (id, k) -> "$k$KEY_SEPARATOR#$id" == key }?.value
          ?: keys.entries
            .filter { (id, k) -> k == "$key$KEY_SEPARATOR#$id" }
            .minByOrNull { it.key }
            ?.value
          ?: key
      }.toSet()
  }

  /**
   * そのカレンダーの予定を読むか。[key] は [calendarKey]（一覧にないカレンダーなら null）。
   * [chosen] は本人が選んだカレンダーの鍵で、まだ一度も選んでいなければ null（すべて読む）。祝日のカレンダーは、選んでいても読まない。
   */
  fun reads(
    key: String?,
    ownerAccount: String?,
    chosen: Set<String>?,
  ): Boolean = !isHolidayCalendar(ownerAccount) && (chosen == null || key in chosen)

  /**
   * 保存した選択を、端末にいまあるカレンダー [keys] に当てはめる。
   * 選んだカレンダーが一つも端末になければ（アカウントを消した、鍵の元が変わったなど）、予定がすべて黙って消えないよう、すべて出す（null）。
   * すべてのチェックを外した（空の）選択は、本人の選んだとおり何も出さない。
   */
  fun effective(
    chosen: Set<String>?,
    keys: List<String>,
  ): Set<String>? {
    if (chosen == null || chosen.isEmpty()) return chosen
    return if (keys.any { it in chosen }) chosen else null
  }

  /**
   * カレンダー [key] のチェックを [shown] にしたあとの、選んだカレンダーの鍵。
   * まだ一度も選んでいなければ（[chosen] が null）、端末のカレンダー [all] をすべて選んでいたものとして扱う。
   * [all] には非表示のものも含める。表示中のものだけにすると、非表示のカレンダーを外したことになり、表示に戻しても予定が出ない。
   * すべて出していてチェックを付けただけなら、選んでいないまま（null）にする。
   */
  fun choose(
    chosen: Set<String>?,
    all: List<String>,
    key: String,
    shown: Boolean,
  ): Set<String>? {
    if (chosen == null && shown) return null
    val base = chosen ?: all.toSet()
    return if (shown) base + key else base - key
  }
}

/**
 * 設定の画面で選ぶカレンダーの状態。チェックを変えたら [save] で保存する。
 * 一覧の読み込みは [startLoad] で始めて [loaded] で終える。その間にチェックを変えていたら、読み込んだ古い選択では戻さない。
 * 呼ぶのは 1 つのスレッド（画面のスレッド）からに限る。
 */
class CalendarSelection(
  private val save: (Set<String>?) -> Unit,
) {
  /** 選んだカレンダーの鍵。null ならすべて出す。 */
  var chosen: Set<String>? = null
    private set
  private var existing: List<String> = emptyList()
  private var changes = 0

  /** 読み込みを始める。返した値を [loaded] に渡す。 */
  fun startLoad(): Int = changes

  /**
   * 設定に並べる表示中のカレンダーの鍵 [keys] と、保存してあった選択 [stored] を読み終えた。画面に出す選択を返す。
   * [existing] は非表示のものも含めた端末のすべてのカレンダーの鍵で、選んだものが端末にあるかはこれで見る。
   * 選んだカレンダーを非表示にしただけなら、ほかのカレンダーを出し始めないためである。
   * まだ選んでいないときにチェックを外したら、[existing] のすべてから外す（[CalendarEvents.choose]）。
   * [ids] は [existing] の行 ID ごとの鍵で、鍵のぶつかるカレンダーが増えたり減ったりして選んだ鍵が変わったら、選択を移して保存する（[CalendarEvents.carry]）。
   */
  fun loaded(
    token: Int,
    keys: List<String>,
    stored: Set<String>?,
    existing: List<String> = keys,
    ids: Map<Long, String> = emptyMap(),
  ): Set<String>? {
    this.existing = existing
    if (token == changes) {
      // 移した選択は保存しておく。前からある方を消すと増えた方が元の鍵に戻り、移す前の選択のままだと外していた方が出始める
      val carried = CalendarEvents.carry(stored, ids)
      if (carried != stored) save(carried)
      chosen = CalendarEvents.effective(carried, existing)
    }
    return chosen
  }

  /** カレンダー [key] のチェックを [shown] にする。保存して、新しい選択を返す。 */
  fun set(
    key: String,
    shown: Boolean,
  ): Set<String>? {
    val next = CalendarEvents.choose(chosen, existing, key, shown)
    chosen = next
    changes++
    save(next)
    return next
  }
}
