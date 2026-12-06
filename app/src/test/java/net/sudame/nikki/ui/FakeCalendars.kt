package net.sudame.nikki.ui

import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.sources.DeviceCalendar

/** 設定の画面に並べる、架空の端末のカレンダー。 */
object FakeCalendars {
  private fun calendar(
    id: Long,
    name: String,
    account: String,
  ) = DeviceCalendar(id, CalendarEvents.calendarKey("com.example", account, account, name), name, account)

  val family = calendar(1, "家族", "someone@example.com")
  val work = calendar(2, "仕事", "someone@example.com")
  val shared = calendar(3, "チームの共有の予定", "team@example.com")
  val list = listOf(family, work, shared)
}
