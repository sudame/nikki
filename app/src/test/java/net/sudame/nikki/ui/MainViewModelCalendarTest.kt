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

/** MainViewModel の、予定の開け閉めとカレンダーの選択。本物の ViewModel を Robolectric の上で動かす。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelCalendarTest {
  private val app: NikkiApp = ApplicationProvider.getApplicationContext()
  private val viewModel = MainViewModel(app)

  @Test
  fun toggleEventsOpensAndFoldsEachList() {
    viewModel.toggleEvents(1_000L)
    viewModel.toggleEvents(HEADER_EVENTS)
    assertEquals(setOf(1_000L, HEADER_EVENTS), viewModel.state.value.day.openEvents)

    viewModel.toggleEvents(1_000L)
    assertEquals(setOf(HEADER_EVENTS), viewModel.state.value.day.openEvents)
  }

  @Test
  fun openEventsAreFoldedOnAnotherDay() {
    viewModel.toggleEvents(1_000L)
    viewModel.selectDate(
      viewModel.state.value.today
        .minusDays(1),
    )
    assertEquals(emptySet<Long>(), viewModel.state.value.day.openEvents)
  }

  @Test
  fun showCalendarSavesChoiceAndReloadsDay() {
    assertFalse(viewModel.state.value.day.dayNoteLoaded)

    viewModel.showCalendar("鍵A", shown = true)
    // まだ選んでいないときにチェックを付けただけなら、すべて出すまま
    assertEquals(null, viewModel.state.value.chosenCalendars)
    assertEquals(null, app.calendarChoices.chosen())

    viewModel.showCalendar("鍵A", shown = false)
    assertEquals(emptySet<String>(), viewModel.state.value.chosenCalendars)
    assertEquals(emptySet<String>(), app.calendarChoices.chosen())

    viewModel.showCalendar("鍵A", shown = true)
    assertEquals(setOf("鍵A"), viewModel.state.value.chosenCalendars)
    assertEquals(setOf("鍵A"), app.calendarChoices.chosen())

    // 選び直したら、その日を読み直す（1 日の一言から読み始める）
    // 読み直しは IO のスレッドを経て戻るので、メインの Looper を回しながら待つ
    waitUntil { viewModel.state.value.day.dayNoteLoaded }
    assertTrue(viewModel.state.value.day.dayNoteLoaded)
  }

  private fun waitUntil(condition: () -> Boolean) {
    repeat(200) {
      shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      Thread.sleep(10)
    }
  }
}
