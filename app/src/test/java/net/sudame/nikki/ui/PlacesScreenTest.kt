package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.sudame.nikki.core.CalendarSelection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 設定の画面を押したときの動き。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class PlacesScreenTest {
  @get:Rule
  val compose = createComposeRule()

  private val saved = mutableListOf<Set<String>?>()
  private var reloads = 0

  /**
   * カレンダーを選ぶカードを、MainViewModel.showCalendar と同じ流れでつなぐ。
   * [CalendarSelection] で選択を作り直して保存し、画面の選択を差し替え、その日を読み直す。
   */
  private fun show(stored: Set<String>?) {
    compose.setScreen {
      val selection =
        remember {
          CalendarSelection { saved += it }.also { it.loaded(it.startLoad(), FakeCalendars.list.map { c -> c.key }, stored) }
        }
      var chosen by remember { mutableStateOf(selection.chosen) }
      PlacesScreen(emptyList(), emptyMap(), true, { _, _ -> }, {}) {
        CalendarChoiceCard(FakeCalendars.list, chosen) { key, shown ->
          chosen = selection.set(key, shown)
          reloads++
        }
      }
    }
  }

  @Test
  fun allCalendarsAreCheckedBeforeChoosing() {
    show(stored = null)

    compose.onNodeWithText("タイムラインに出すカレンダー").assertIsDisplayed()
    compose.onNodeWithText("家族", substring = true).assertIsOn()
    compose.onNodeWithText("仕事", substring = true).assertIsOn()
    compose.onNodeWithText("チームの共有", substring = true).assertIsOn()
  }

  @Test
  fun uncheckingCalendarSavesOthersAndReloadsDay() {
    show(stored = null)

    compose.onNodeWithText("チームの共有", substring = true).performClick()

    compose.onNodeWithText("チームの共有", substring = true).assertIsOff()
    compose.onNodeWithText("家族", substring = true).assertIsOn()
    assertEquals(listOf(setOf(FakeCalendars.family.key, FakeCalendars.work.key)), saved)
    assertEquals(1, reloads)

    compose.onNodeWithText("チームの共有", substring = true).performClick()

    compose.onNodeWithText("チームの共有", substring = true).assertIsOn()
    assertEquals(setOf(FakeCalendars.family.key, FakeCalendars.work.key, FakeCalendars.shared.key), saved.last())
    assertEquals(2, reloads)
  }

  @Test
  fun storedChoiceIsShown() {
    show(stored = setOf(FakeCalendars.family.key))

    compose.onNodeWithText("家族", substring = true).assertIsOn()
    compose.onNodeWithText("仕事", substring = true).assertIsOff()
    compose.onNodeWithText("チームの共有", substring = true).assertIsOff()
  }
}
