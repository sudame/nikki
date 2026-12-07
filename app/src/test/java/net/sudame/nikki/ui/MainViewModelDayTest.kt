package net.sudame.nikki.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.NikkiApp
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** MainViewModel の、日を移ったときの読み込み。本物の ViewModel と DB を Robolectric の上で動かす。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelDayTest {
  private val zone = ZoneId.systemDefault()

  /** 架空のきょう。いまは、その日の終わり（翌日の 4 時）の 10 分前。 */
  private val today = LocalDate.of(2030, 4, 6)
  private val nowMs = DayClock.endOf(today, zone) - 10 * 60_000L

  private val app = ApplicationProvider.getApplicationContext<NikkiApp>()
  private val viewModel = MainViewModel(app) { nowMs }
  private val day get() = viewModel.state.value.day

  /**
   * [daysAgo] 日前の 9 時から 12 時まで、その日だけの架空の場所にいた点を入れ、場所の名前を返す。
   * 本人が名前を付けた場所なので、名前を引きに外へ問い合わせない。
   */
  private fun stayOn(daysAgo: Int): String {
    val date = today.minusDays(daysAgo.toLong())
    val name = "架空の場所 $daysAgo"
    val latitude = 35.0 + daysAgo * 0.01
    app.repository.addPlace(name, latitude, 139.0)
    val start = DayClock.startOf(date, zone) + 5 * 3_600_000L
    for (i in 0..18) app.repository.addPoint(LocationPoint(start + i * 10 * 60_000L, latitude, 139.0, 10f))
    return name
  }

  /** いま出ている日の滞在の名前。 */
  private fun shownStays(state: DayState = day): List<String> =
    state.timeline
      ?.stays
      .orEmpty()
      .mapNotNull { it.place?.name }

  /** 出ている中身が、見出しの日のものか。 */
  private fun assertConsistent(state: DayState) {
    val timeline = state.timeline ?: return
    assertEquals(DayClock.startOf(state.date, zone), timeline.startMs)
  }

  @Test
  fun rapidPrevPressesShowOnlyTheLastDay() {
    val names = (1..5).associateWith { stayOn(it) }
    viewModel.refresh()
    waitUntil { day.timeline != null }

    // 「‹」を続けて押す。読み終える前に次の日へ移るものも、少し読んでから移るものもある
    for (daysAgo in 1..5) {
      viewModel.selectDate(today.minusDays(daysAgo.toLong()))
      repeat(daysAgo % 3) {
        shadowOf(Looper.getMainLooper()).idle()
        assertConsistent(day)
        Thread.sleep(5)
      }
      assertConsistent(day)
    }

    val last = today.minusDays(5)
    assertEquals(last, day.date)
    repeat(100) {
      shadowOf(Looper.getMainLooper()).idle()
      assertConsistent(day)
      Thread.sleep(10)
    }
    assertEquals(last, day.date)
    assertEquals(listOf(names.getValue(5)), shownStays())
    assertTrue(day.dayNoteLoaded)
    assertTrue(!day.eventsLoading)
  }

  @Test
  fun dayReadOnceShowsAtOnceWhenComingBack() {
    val first = stayOn(1)
    stayOn(2)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.selectDate(today.minusDays(2))
    // 初めて開く日は、読み終えるまで中身がない（画面は前の日を薄く残す）
    assertNull(day.timeline)
    waitUntil { day.timeline != null && !day.eventsLoading }

    // 一度読んだ日は、読み直しを待たずにすぐ出す
    viewModel.selectDate(today.minusDays(1))
    assertEquals(today.minusDays(1), day.date)
    assertNotNull(day.timeline)
    assertEquals(listOf(first), shownStays())

    // 裏で読み直しても、同じ日の中身のまま
    waitUntil { false }
    assertEquals(listOf(first), shownStays())
  }

  @Test
  fun writingForgetsDaysReadBefore() {
    stayOn(1)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.selectDate(today.minusDays(2))
    waitUntil { day.timeline != null }

    // 一言や場所を変えたら、覚えた日の中身はほかの日の分も古くなる
    viewModel.saveDayNote("見本の一言")
    waitUntil { app.repository.dayNote(today.minusDays(2)) == "見本の一言" }
    waitUntil { false }
    viewModel.selectDate(today.minusDays(1))
    assertNull(day.timeline)
  }

  private fun waitUntil(condition: () -> Boolean) {
    repeat(300) {
      shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      Thread.sleep(10)
    }
  }
}
