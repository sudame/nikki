package net.sudame.nikki.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.NikkiApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** MainViewModel の、日の移り方。「きょう」のタブと戻るボタン。本物の ViewModel を Robolectric の上で動かす。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelNavigationTest {
  private val viewModel = MainViewModel(ApplicationProvider.getApplicationContext<NikkiApp>())
  private val today = viewModel.state.value.today
  private val date get() = viewModel.state.value.day.date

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
