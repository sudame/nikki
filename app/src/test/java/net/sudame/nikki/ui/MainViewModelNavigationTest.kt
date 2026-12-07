package net.sudame.nikki.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.NikkiApp
import net.sudame.nikki.core.DayClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** MainViewModel の、日の移り方。「きょう」のタブと戻るボタン。本物の ViewModel を Robolectric の上で動かす。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelNavigationTest {
  private val zone = ZoneId.systemDefault()

  /** 架空のきょう。いまは、その日の終わり（翌日の 4 時）の 10 分前。 */
  private val today = LocalDate.of(2030, 4, 6)
  private var nowMs = DayClock.endOf(today, zone) - 10 * 60_000L

  private val app = ApplicationProvider.getApplicationContext<NikkiApp>()
  private val viewModel = MainViewModel(app) { nowMs }
  private val date get() = viewModel.state.value.day.date

  @Test
  fun todayComesFromClock() {
    assertEquals(today, viewModel.state.value.today)
  }

  @Test
  fun passingFourOClockOnTodayMovesToNewToday() {
    nowMs += 20 * 60_000L
    viewModel.reloadToday()

    val newToday = today.plusDays(1)
    assertEquals(newToday, viewModel.state.value.today)
    // 新しいきょうを開き、戻るボタンはアプリを閉じる
    assertEquals(newToday, date)
    assertFalse(viewModel.back())
  }

  @Test
  fun passingFourOClockOnPastDayKeepsThatDay() {
    viewModel.selectDate(today.minusDays(3))
    nowMs += 20 * 60_000L
    viewModel.reloadToday()

    assertEquals(today.plusDays(1), viewModel.state.value.today)
    assertEquals(today.minusDays(3), date)
    // 戻ると前のきょうへ、もう一度戻ると新しいきょうへ
    assertTrue(viewModel.back())
    assertEquals(today, date)
    assertTrue(viewModel.back())
    assertEquals(today.plusDays(1), date)
    assertFalse(viewModel.back())
  }

  @Test
  fun resumingAfterFourOClockMovesToNewToday() {
    // 画面を消している間に 4 時を過ぎ、戻ってきた（ON_RESUME）
    nowMs += 20 * 60_000L
    viewModel.refresh()

    assertEquals(today.plusDays(1), viewModel.state.value.today)
    assertEquals(today.plusDays(1), date)
    assertFalse(viewModel.back())
  }

  @Test
  fun resumingAfterFourOClockOnPastDayKeepsThatDay() {
    viewModel.selectDate(today.minusDays(2))
    nowMs += 20 * 60_000L
    viewModel.refresh()

    assertEquals(today.plusDays(1), viewModel.state.value.today)
    assertEquals(today.minusDays(2), date)
  }

  @Test
  fun openSheetHoldsDayUntilClosed() {
    // 1 日の一言を書いている途中で 4 時を過ぎた
    viewModel.setEditing(true)
    nowMs += 20 * 60_000L
    viewModel.reloadToday()
    viewModel.refresh()
    assertEquals(today, date)

    // 書いた一言は、書き始めた日に保存する
    viewModel.saveDayNote("夜ふかしした")
    viewModel.setEditing(false)
    assertEquals(today.plusDays(1), date)
    assertEquals(today.plusDays(1), viewModel.state.value.today)
    waitUntil { app.repository.dayNote(today) == "夜ふかしした" }
    assertEquals("夜ふかしした", app.repository.dayNote(today))
    assertEquals("", app.repository.dayNote(today.plusDays(1)))
  }

  @Test
  fun todayTabAfterFourOClockOnPastDayShowsNewToday() {
    // 過去の日を見たまま、画面を点けて 4 時を過ぎた（定期の読み直しは回っていない）
    viewModel.selectDate(today.minusDays(2))
    nowMs += 3 * 3_600_000L
    viewModel.showToday()

    assertEquals(today.plusDays(1), date)
    assertFalse(viewModel.back())
  }

  @Test
  fun selectingNewTodayAfterFourOClockIsNotRejected() {
    viewModel.selectDate(today.minusDays(2))
    nowMs += 3 * 3_600_000L
    // カレンダーから新しいきょうを選んでも、未来の日として弾かない
    viewModel.selectDate(today.plusDays(1))

    assertEquals(today.plusDays(1), date)
    assertEquals(today.plusDays(1), viewModel.state.value.today)
  }

  @Test
  fun reloadTodayBeforeFourOClockKeepsToday() {
    nowMs += 5 * 60_000L
    viewModel.reloadToday()

    assertEquals(today, viewModel.state.value.today)
    assertEquals(today, date)
  }

  @Test
  fun backReturnsToDaysSeenBeforeInOrder() {
    viewModel.selectDate(today.minusDays(1))
    viewModel.selectDate(today.minusDays(2))
    // 1 年前の今日の行から移ったとき
    viewModel.selectDate(today.minusYears(1).minusDays(2))

    assertTrue(viewModel.back())
    assertEquals(today.minusDays(2), date)
    assertTrue(viewModel.back())
    assertEquals(today.minusDays(1), date)
    assertTrue(viewModel.back())
    assertEquals(today, date)
  }

  @Test
  fun backOnTodayDoesNothing() {
    assertFalse(viewModel.back())
    assertEquals(today, date)
  }

  @Test
  fun backWithoutHistoryGoesToToday() {
    viewModel.selectDate(today.minusDays(3))
    assertTrue(viewModel.back())
    assertEquals(today, date)
    // きょうに着いたら、戻るボタンはアプリを閉じる
    assertFalse(viewModel.back())
  }

  @Test
  fun showTodayReturnsToTodayAndForgetsHistory() {
    viewModel.selectDate(today.minusDays(1))
    viewModel.selectDate(today.minusDays(5))

    viewModel.showToday()
    assertEquals(today, date)
    assertFalse(viewModel.back())
  }

  @Test
  fun selectingSameDayDoesNotAddHistory() {
    viewModel.selectDate(today.minusDays(1))
    viewModel.selectDate(today.minusDays(1))

    assertTrue(viewModel.back())
    assertEquals(today, date)
  }

  @Test
  fun futureDayIsNotSelected() {
    viewModel.selectDate(today.plusDays(1))
    assertEquals(today, date)
    assertFalse(viewModel.back())
  }

  @Test
  fun weatherLoadingEndsOnDayWithoutStays() {
    viewModel.selectDate(today.minusDays(1))
    // 天気を引き終えるまで、見出しの高さを前の日のまま保つ
    assertTrue(viewModel.state.value.day.weatherLoading)

    // 記録のない日は天気を問う地点がないので、タイムラインを読み終えたところで終わる
    waitUntil { viewModel.state.value.day.timeline != null }
    assertFalse(viewModel.state.value.day.weatherLoading)
  }

  @Test
  fun reloadTodayKeepsDayAndHistory() {
    viewModel.selectDate(today.minusDays(1))
    viewModel.selectDate(today.minusDays(2))

    viewModel.reloadToday()

    assertEquals(today.minusDays(2), date)
    assertTrue(viewModel.back())
    assertEquals(today.minusDays(1), date)
  }

  private fun waitUntil(condition: () -> Boolean) {
    repeat(500) {
      shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      Thread.sleep(10)
    }
  }
}
