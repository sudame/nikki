package net.sudame.nikki.ui

import net.sudame.nikki.core.DayEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 一度読んだ日の覚え。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DayCacheTest {
  private val loaded = FakeDays.normalDay

  private fun dayAgo(days: Long) = loaded.copy(date = FakeDays.date.minusDays(days))

  @Test
  fun eighthDayDropsTheOldest() {
    val cache = DayCache(7)
    (1L..7L).forEach { cache.put(dayAgo(it)) }
    assertNotNull(cache[FakeDays.date.minusDays(1)])

    cache.put(dayAgo(8))

    // 2 日前は 1 日前より先に見たまま使っていないので、いちばん古い
    assertNull(cache[FakeDays.date.minusDays(2)])
    (listOf(1L) + (3L..8L)).forEach { assertNotNull(cache[FakeDays.date.minusDays(it)]) }
  }

  @Test
  fun dayWithoutTimelineIsNotKept() {
    val cache = DayCache(7)
    cache.put(loadingDay(FakeDays.date))
    assertNull(cache[FakeDays.date])
  }

  @Test
  fun failedDayKeepsWhatWasKeptBefore() {
    val cache = DayCache(7)
    val read = FakeDays.eventsDay
    assertNotEquals(DayEvents(), read.events)
    cache.put(read)
    // 組み立てに失敗すると、予定を空にして出す。覚えた中身はそれで上書きしない
    cache.put(read.copy(events = DayEvents(), failed = true))
    assertEquals(read.events, cache[read.date]?.events)
  }

  @Test
  fun openEventsAreFoldedWhenComingBack() {
    val cache = DayCache(7)
    cache.put(loaded.copy(openEvents = setOf(HEADER_EVENTS)))
    assertEquals(emptySet<Long>(), cache[FakeDays.date]?.openEvents)
  }

  @Test
  fun clearForgetsAll() {
    val cache = DayCache(7)
    cache.put(loaded)
    cache.clear()
    assertNull(cache[FakeDays.date])
  }
}
