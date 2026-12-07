package net.sudame.nikki.ui

import java.time.LocalDate

/**
 * 一度読んだ日の画面の状態。アプリを開いている間だけメモリに持ち、その日へ戻ったときにすぐ出す。
 * 施設の名前（Places API）を含むので、ディスクには書かない。
 * 最後に使った順に [capacity] 日分だけ残し、古いものから捨てる。
 */
internal class DayCache(
  private val capacity: Int,
) {
  private val days =
    object : LinkedHashMap<LocalDate, DayState>(capacity, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LocalDate, DayState>): Boolean = size > capacity
    }

  /** [date] の覚えた状態。開いていた「ほか n 件」は畳んで返す（別の日を開くと畳む決まり）。 */
  @Synchronized
  operator fun get(date: LocalDate): DayState? = days[date]?.copy(openEvents = emptySet())

  /** タイムラインを読み終えた日だけを覚える。組み立てに失敗した日は、前に覚えた中身を残す。 */
  @Synchronized
  fun put(day: DayState) {
    if (day.timeline != null && !day.failed) days[day.date] = day
  }

  @Synchronized
  fun clear() = days.clear()
}
