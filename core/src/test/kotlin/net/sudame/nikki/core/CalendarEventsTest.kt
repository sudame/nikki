package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarEventsTest {
  private fun stay(
    from: Long,
    to: Long,
  ) = DayStay(Stay(from, to, 35.68, 139.76, emptyList()), place = null, steps = 0)

  private fun move(
    from: Long,
    to: Long,
  ) = DayMove(Move(from, to, emptyList()), listOf(Leg(from, to, MoveMode.WALK, emptyList(), 0)), steps = 0)

  private fun event(
    title: String,
    from: Long,
    to: Long,
    canceled: Boolean = false,
    declined: Boolean = false,
  ) = CalendarEvent(ShownOnly(title), from, to, allDay = false, canceled = canceled, declined = declined)

  /** [date] の終日の予定。カレンダーは終日の予定を UTC の 0 時で持つ。 */
  private fun allDay(
    title: String,
    date: LocalDate,
    days: Long = 1,
    canceled: Boolean = false,
    declined: Boolean = false,
  ) = CalendarEvent(
    ShownOnly(title),
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    date
      .plusDays(days)
      .atStartOfDay(ZoneOffset.UTC)
      .toInstant()
      .toEpochMilli(),
    allDay = true,
    canceled = canceled,
    declined = declined,
  )

  private fun arrange(
    events: List<CalendarEvent>,
    traces: List<DayTrace> = emptyList(),
    date: LocalDate = DAY,
    zone: ZoneId = TOKYO,
  ) = CalendarEvents.arrange(date, zone, events, traces)

  @Test
  fun `時刻が重なる滞在に添える`() {
    val meeting = event("定例会議", at(10), at(11))
    val result = arrange(listOf(meeting), listOf(stay(at(9), at(12))))
    assertEquals(mapOf(at(9) to listOf(meeting)), result.byStay)
    assertEquals(emptyList<CalendarEvent>(), result.unmatched)
  }

  @Test
  fun `重なりがいちばん長い滞在に添える`() {
    val lunch = event("昼ごはん", at(11, 30), at(13, 30))
    val result = arrange(listOf(lunch), listOf(stay(at(9), at(12)), move(at(12), at(12, 10)), stay(at(12, 10), at(15))))
    assertEquals(mapOf(at(12, 10) to listOf(lunch)), result.byStay)
  }

  @Test
  fun `重なりが同じ長さなら早い滞在に添える`() {
    val talk = event("打ち合わせ", at(11), at(13))
    val result = arrange(listOf(talk), listOf(stay(at(9), at(12)), stay(at(12), at(15))))
    assertEquals(mapOf(at(9) to listOf(talk)), result.byStay)
  }

  @Test
  fun `移動にだけ重なる予定は滞在に添えない`() {
    val call = event("電話", at(12), at(12, 5))
    val result = arrange(listOf(call), listOf(stay(at(9), at(11, 59)), move(at(11, 59), at(12, 30)), stay(at(12, 30), at(14))))
    assertEquals(emptyMap<Long, List<CalendarEvent>>(), result.byStay)
    assertEquals(listOf(call), result.unmatched)
  }

  @Test
  fun `区間のない日は時刻のある予定をすべて滞在なしとして出す`() {
    val a = event("歯医者", at(15), at(16))
    val b = event("散歩", at(9), at(10))
    val result = arrange(listOf(a, b))
    assertEquals(listOf(b, a), result.unmatched)
    assertTrue(result.byStay.isEmpty())
  }

  @Test
  fun `一つの滞在に重なる予定は時刻の順に並べる`() {
    val late = event("夕方の会議", at(16), at(17))
    val early = event("朝の会議", at(9, 30), at(10))
    val result = arrange(listOf(late, early), listOf(stay(at(9), at(18))))
    assertEquals(listOf(early, late), result.byStay[at(9)])
  }

  @Test
  fun `取り消した予定と辞退した予定は出さない`() {
    val events =
      listOf(
        event("取り消した会議", at(10), at(11), canceled = true),
        event("断った会議", at(10), at(11), declined = true),
        allDay("取り消した旅行", DAY, canceled = true),
        allDay("断った式", DAY, declined = true),
      )
    val result = arrange(events, listOf(stay(at(9), at(12))))
    assertTrue(result.isEmpty)
  }

  @Test
  fun `4 時より前の予定は前の日に入れる`() {
    val night = event("夜の電話", at(2, 0, DAY.plusDays(1)), at(2, 30, DAY.plusDays(1)))
    val earlyMorning = event("早朝の便", at(3, 0), at(3, 30))
    val result = arrange(listOf(night, earlyMorning))
    assertEquals(listOf(night), result.unmatched)
    assertEquals(listOf(earlyMorning), arrange(listOf(night, earlyMorning), date = DAY.minusDays(1)).unmatched)
  }

  @Test
  fun `境目ちょうどに終わる予定と始まる予定`() {
    val endsAtBoundary = event("前の日の夜更かし", at(3, 0), at(4, 0))
    val startsAtBoundary = event("朝の支度", at(4, 0, DAY.plusDays(1)), at(5, 0, DAY.plusDays(1)))
    assertTrue(arrange(listOf(endsAtBoundary, startsAtBoundary)).isEmpty)
  }

  @Test
  fun `日をまたぐ予定はどちらの日にも出し、その日の滞在に添える`() {
    val trip = event("夜行バス", at(22), at(8, 0, DAY.plusDays(1)))
    val today = arrange(listOf(trip), listOf(stay(at(20), at(23))))
    assertEquals(mapOf(at(20) to listOf(trip)), today.byStay)
    val tomorrow = arrange(listOf(trip), listOf(stay(at(6, 0, DAY.plusDays(1)), at(9, 0, DAY.plusDays(1)))), date = DAY.plusDays(1))
    assertEquals(mapOf(at(6, 0, DAY.plusDays(1)) to listOf(trip)), tomorrow.byStay)
  }

  @Test
  fun `終日の予定はその日の見出しに出し、滞在には添えない`() {
    val festival = allDay("町内の祭り", DAY)
    val result = arrange(listOf(festival), listOf(stay(at(4), at(4, 0, DAY.plusDays(1)))))
    assertEquals(listOf(festival), result.allDay)
    assertTrue(result.byStay.isEmpty())
    assertTrue(result.unmatched.isEmpty())
  }

  @Test
  fun `終日の予定は前後の日に出さない`() {
    val festival = allDay("町内の祭り", DAY)
    assertTrue(arrange(listOf(festival), date = DAY.minusDays(1)).isEmpty)
    assertTrue(arrange(listOf(festival), date = DAY.plusDays(1)).isEmpty)
  }

  @Test
  fun `終日の予定は端末の時刻帯にかかわらず書かれた日に出す`() {
    val festival = allDay("町内の祭り", DAY)
    for (zone in listOf(TOKYO, ZoneId.of("America/Los_Angeles"), ZoneId.of("Pacific/Kiritimati"), ZoneId.of("Pacific/Pago_Pago"))) {
      assertEquals(zone.id, listOf(festival), arrange(listOf(festival), date = DAY, zone = zone).allDay)
      assertTrue(zone.id, arrange(listOf(festival), date = DAY.minusDays(1), zone = zone).isEmpty)
      assertTrue(zone.id, arrange(listOf(festival), date = DAY.plusDays(1), zone = zone).isEmpty)
    }
  }

  @Test
  fun `何日も続く終日の予定は毎日出す`() {
    val trip = allDay("旅行", DAY, days = 3)
    assertEquals(listOf(trip), arrange(listOf(trip), date = DAY).allDay)
    assertEquals(listOf(trip), arrange(listOf(trip), date = DAY.plusDays(2)).allDay)
    assertTrue(arrange(listOf(trip), date = DAY.plusDays(3)).isEmpty)
  }

  @Test
  fun `終わりが始まりと同じ終日の予定もその日に出す`() {
    val start = DAY.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val odd = CalendarEvent(ShownOnly("締め切り"), start, start, allDay = true)
    assertEquals(listOf(odd), arrange(listOf(odd)).allDay)
  }

  @Test
  fun `終日の予定は名前の順に並べる`() {
    val b = allDay("Bの日", DAY)
    val a = allDay("Aの日", DAY)
    val longer = allDay("旅行", DAY.minusDays(1), days = 3)
    assertEquals(listOf(longer, a, b), arrange(listOf(b, a, longer)).allDay)
  }

  @Test
  fun `同じ予定が二つのカレンダーにあれば一つだけ出す`() {
    val meeting = event("定例会議", at(10), at(11))
    val holiday = allDay("記念日", DAY)
    val result = arrange(listOf(meeting, meeting.copy(), holiday, holiday.copy()), listOf(stay(at(9), at(12))))
    assertEquals(listOf(meeting), result.byStay[at(9)])
    assertEquals(listOf(holiday), result.allDay)
  }

  @Test
  fun `名前のない予定は出さず、前後の空白は落とす`() {
    val result =
      arrange(
        listOf(event("  ", at(10), at(11)), event("", at(10), at(11)), event(" 散歩 ", at(12), at(13)), allDay("", DAY)),
        listOf(stay(at(9), at(11))),
      )
    assertTrue(result.byStay.isEmpty())
    assertTrue(result.allDay.isEmpty())
    assertEquals(listOf("散歩"), result.unmatched.map { it.title.forScreen })
  }

  @Test
  fun `上限までは畳まずに出し、切り替えの文言も出さない`() {
    val events = (1..3).map { event("会議$it", at(9 + it), at(10 + it)) }
    assertEquals(FoldedEvents(events, hidden = 0, toggle = null), CalendarEvents.fold(events))
    assertEquals(FoldedEvents(events, hidden = 0, toggle = null), CalendarEvents.fold(events, open = true))
    assertEquals(FoldedEvents(emptyList<CalendarEvent>(), hidden = 0, toggle = null), CalendarEvents.fold(emptyList<CalendarEvent>()))
  }

  @Test
  fun `上限を超えた予定は先頭の 3 件と「ほか n 件」にし、開くと全部と「たたむ」にする`() {
    val events = (1..30).map { event("会議$it", at(4) + it * 60_000L, at(5) + it * 60_000L) }
    assertEquals(3, CalendarEvents.MAX_SHOWN)
    assertEquals(FoldedEvents(events.take(3), hidden = 27, toggle = "ほか 27 件"), CalendarEvents.fold(events))
    assertEquals(FoldedEvents(events, hidden = 27, toggle = "たたむ"), CalendarEvents.fold(events, open = true))
  }

  @Test
  fun `カレンダーの鍵はアカウントの種類・アカウント名・所有者・名前で作る`() {
    val key = CalendarEvents.calendarKey("com.google", "someone@example.com", "someone@example.com", "仕事")
    assertEquals(key, CalendarEvents.calendarKey("com.google", "someone@example.com", "someone@example.com", "仕事"))
    assertFalse(key == CalendarEvents.calendarKey("LOCAL", "someone@example.com", "someone@example.com", "仕事"))
    assertFalse(key == CalendarEvents.calendarKey("com.google", "other@example.com", "someone@example.com", "仕事"))
    assertFalse(key == CalendarEvents.calendarKey("com.google", "someone@example.com", "other@example.com", "仕事"))
    assertFalse(key == CalendarEvents.calendarKey("com.google", "someone@example.com", "someone@example.com", "家族"))
    // 区切りがずれても同じ鍵にならない
    assertFalse(CalendarEvents.calendarKey("a", "bc", null, null) == CalendarEvents.calendarKey("ab", "c", null, null))
  }

  @Test
  fun `鍵がぶつかるカレンダーだけ、行 ID を足して区別する`() {
    val keys = CalendarEvents.distinctKeys(listOf(1L to "a", 2L to "b", 3L to "b", 4L to "c"))
    assertEquals("a", keys[1L])
    assertEquals("c", keys[4L])
    assertFalse(keys[2L] == keys[3L])
    assertFalse(keys[2L] == "b")
    assertEquals(4, keys.values.toSet().size)
  }

  @Test
  fun `選んだ鍵とぶつかるカレンダーが増えたら、選択を行 ID のいちばん小さい方へ移す`() {
    val keys = CalendarEvents.distinctKeys(listOf(3L to "k", 8L to "k", 12L to "k", 5L to "b"))
    assertEquals(setOf(keys.getValue(3L), "b"), CalendarEvents.carry(setOf("k", "b"), keys))
    // 端末にある鍵、ぶつかっていない端末にない鍵、選んでいないこと、空の選択はそのまま
    assertEquals(setOf("b", "消えた"), CalendarEvents.carry(setOf("b", "消えた"), keys))
    assertEquals(null, CalendarEvents.carry(null, keys))
    assertEquals(emptySet<String>(), CalendarEvents.carry(emptySet(), keys))
    // 区別した鍵を選んでいたら、そのまま
    assertEquals(setOf(keys.getValue(8L)), CalendarEvents.carry(setOf(keys.getValue(8L)), keys))
  }

  @Test
  fun `ぶつかっていた相手が消えたら、同じ行 ID のカレンダーの元の鍵へ選択を戻す`() {
    val both = CalendarEvents.distinctKeys(listOf(3L to "k", 8L to "k"))
    // 増えた方（8）を消すと、3 は元の鍵 k に戻る
    val left = CalendarEvents.distinctKeys(listOf(3L to "k"))
    assertEquals(setOf("k"), CalendarEvents.carry(setOf(both.getValue(3L)), left))
    // 前からある方（3）を消して 8 が元の鍵に戻っても、3 を選んでいたなら 8 は選ばない
    val other = CalendarEvents.distinctKeys(listOf(8L to "k"))
    assertEquals(setOf(both.getValue(3L)), CalendarEvents.carry(setOf(both.getValue(3L)), other))
  }

  @Test
  fun `選んだカレンダーだけを読み、選んでいなければすべて読む`() {
    assertTrue(CalendarEvents.reads("a", "someone@example.com", chosen = null))
    assertTrue(CalendarEvents.reads(null, "someone@example.com", chosen = null))
    assertTrue(CalendarEvents.reads("a", "someone@example.com", chosen = setOf("a", "b")))
    assertFalse(CalendarEvents.reads("c", "someone@example.com", chosen = setOf("a", "b")))
    assertFalse(CalendarEvents.reads(null, "someone@example.com", chosen = setOf("a", "b")))
    assertFalse(CalendarEvents.reads("a", "someone@example.com", chosen = emptySet()))
  }

  @Test
  fun `祝日のカレンダーは選んでいても読まない`() {
    val holiday = "ja.japanese#holiday@group.v.calendar.google.com"
    assertFalse(CalendarEvents.reads("h", holiday, chosen = null))
    assertFalse(CalendarEvents.reads("h", holiday, chosen = setOf("h")))
  }

  @Test
  fun `選んだカレンダーが一つも端末にないときは、すべて出す`() {
    assertEquals(null, CalendarEvents.effective(setOf("消えた"), listOf("a", "b")))
    // 一つでも残っていれば、端末にない鍵も消さずに持っておく。アカウントを戻したときに選び直さなくてよい
    assertEquals(setOf("a", "消えた"), CalendarEvents.effective(setOf("a", "消えた"), listOf("a", "b")))
    assertEquals(null, CalendarEvents.effective(null, listOf("a")))
    // すべて外したのは本人の選択なので、そのまま何も出さない
    assertEquals(emptySet<String>(), CalendarEvents.effective(emptySet(), listOf("a", "b")))
  }

  @Test
  fun `はじめてチェックを外すと、ほかのカレンダーを選んだことになる`() {
    assertEquals(setOf("a", "c"), CalendarEvents.choose(chosen = null, all = listOf("a", "b", "c"), key = "b", shown = false))
    assertEquals(null, CalendarEvents.choose(chosen = null, all = listOf("a", "b", "c"), key = "b", shown = true))
  }

  @Test
  fun `選んだあとはチェックのとおりに足し引きする`() {
    assertEquals(setOf("a", "b"), CalendarEvents.choose(chosen = setOf("a"), all = listOf("a", "b", "c"), key = "b", shown = true))
    assertEquals(emptySet<String>(), CalendarEvents.choose(chosen = setOf("a"), all = listOf("a", "b", "c"), key = "a", shown = false))
    assertEquals(setOf("a"), CalendarEvents.choose(chosen = setOf("a"), all = listOf("a", "b", "c"), key = "c", shown = false))
  }

  @Test
  fun `長さのない予定は時刻を含む滞在に添える`() {
    val reminder = event("薬を飲む", at(12), at(12))
    val result = arrange(listOf(reminder), listOf(stay(at(9), at(12)), stay(at(12), at(15))))
    assertEquals(mapOf(at(12) to listOf(reminder)), result.byStay)
  }

  @Test
  fun `長さのない予定は区間のすき間なら滞在に添えない`() {
    val reminder = event("薬を飲む", at(12, 30), at(12, 30))
    val result = arrange(listOf(reminder), listOf(stay(at(9), at(12)), move(at(12), at(13))))
    assertEquals(listOf(reminder), result.unmatched)
  }

  @Test
  fun `長さのない予定は日の範囲にあるときだけ出す`() {
    assertTrue(arrange(listOf(event("目覚まし", at(4, 0, DAY.plusDays(1)), at(4, 0, DAY.plusDays(1))))).isEmpty)
    assertEquals(1, arrange(listOf(event("目覚まし", at(4), at(4)))).unmatched.size)
  }

  @Test
  fun `終わりが始まりより前の予定は出さない`() {
    assertTrue(arrange(listOf(event("壊れた予定", at(11), at(10)))).isEmpty)
  }

  @Test
  fun `時刻の書き方`() {
    assertEquals("10:00〜11:30", CalendarEvents.span(event("会議", at(10), at(11, 30)), DAY, TOKYO))
    assertEquals("〜10:00", CalendarEvents.span(event("夜行バス", at(22, 0, DAY.minusDays(1)), at(10)), DAY, TOKYO))
    assertEquals("22:00〜", CalendarEvents.span(event("夜行バス", at(22), at(8, 0, DAY.plusDays(1))), DAY, TOKYO))
    assertEquals("25:30〜26:00", CalendarEvents.span(event("夜の電話", at(1, 30, DAY.plusDays(1)), at(2, 0, DAY.plusDays(1))), DAY, TOKYO))
    assertEquals("12:00", CalendarEvents.span(event("薬を飲む", at(12), at(12)), DAY, TOKYO))
    assertEquals("終日", CalendarEvents.span(event("出張", at(9, 0, DAY.minusDays(1)), at(18, 0, DAY.plusDays(1))), DAY, TOKYO))
    assertEquals("終日", CalendarEvents.span(allDay("祭り", DAY), DAY, TOKYO))
  }

  @Test
  fun `祝日のカレンダーを見分ける`() {
    assertTrue(CalendarEvents.isHolidayCalendar("ja.japanese#holiday@group.v.calendar.google.com"))
    assertTrue(CalendarEvents.isHolidayCalendar("ja.japanese.official#holiday@group.v.calendar.google.com"))
    assertTrue(CalendarEvents.isHolidayCalendar("EN.USA#HOLIDAY@GROUP.V.CALENDAR.GOOGLE.COM"))
    assertFalse(CalendarEvents.isHolidayCalendar("someone@example.com"))
    assertFalse(CalendarEvents.isHolidayCalendar("holiday@example.com"))
    assertFalse(CalendarEvents.isHolidayCalendar(null))
  }

  @Test
  fun `予定と運動を混ぜても、合わせて 3 件を超えたら畳む`() {
    val mixed =
      listOf(
        event("朝会", at(9), at(9, 30)),
        Exercise(ExerciseKind.STRENGTH, null, at(9, 30), at(10, 15)),
        event("体験レッスン", at(10, 30), at(11, 30)),
        Exercise(ExerciseKind.YOGA, null, at(12), at(12, 30)),
      )
    assertEquals(FoldedEvents(mixed.take(3), hidden = 1, toggle = "ほか 1 件"), CalendarEvents.fold(mixed))
    assertEquals(FoldedEvents(mixed, hidden = 1, toggle = "たたむ"), CalendarEvents.fold(mixed, open = true))
  }
}
