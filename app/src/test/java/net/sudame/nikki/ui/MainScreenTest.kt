package net.sudame.nikki.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.sudame.nikki.core.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 下のタブと戻るボタンで、日がどう移るか。本物の ViewModel につないで、画面を押して確かめる。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = SCREEN_QUALIFIERS)
class MainScreenTest {
  @get:Rule
  val compose = createAndroidComposeRule<ComponentActivity>()

  private lateinit var viewModel: MainViewModel

  private val date: LocalDate get() = viewModel.state.value.day.date
  private val today: LocalDate get() = viewModel.state.value.today

  private fun show() {
    viewModel = MainViewModel(compose.activity.application)
    compose.setScreen { Screen(viewModel) }
  }

  private fun pressBack() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

  private fun backIsHandled() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.hasEnabledCallbacks() }

  @Test
  fun todayTabReturnsToTodayFromOtherTab() {
    show()
    compose.onNodeWithText("‹").performClick()
    compose.onNodeWithText("‹").performClick()
    assertEquals(today.minusDays(2), date)

    compose.onNodeWithText("カレンダー").performClick()
    compose.onNodeWithText("ほかのタブ").assertIsDisplayed()
    compose.onNodeWithText("きょう").performClick()

    assertEquals(today, date)
    compose.onNodeWithText(Format.date(today)).assertIsDisplayed()
  }

  @Test
  fun todayTabReturnsToTodayWhenPressedAgain() {
    show()
    compose.onNodeWithText("‹").performClick()
    compose.onNodeWithText(Format.date(today.minusDays(1))).assertIsDisplayed()

    // 「きょう」を開いたまま、「きょう」のタブを押し直す
    compose.onNodeWithText("きょう").performClick()

    assertEquals(today, date)
    compose.onNodeWithText(Format.date(today)).assertIsDisplayed()
  }

  @Test
  fun backReturnsToDaySeenBefore() {
    show()
    compose.onNodeWithText("‹").performClick()
    compose.onNodeWithText("‹").performClick()
    compose.onNodeWithText("›").performClick()
    assertEquals(today.minusDays(1), date)

    pressBack()
    compose.onNodeWithText(Format.date(today.minusDays(2))).assertIsDisplayed()
    pressBack()
    compose.onNodeWithText(Format.date(today.minusDays(1))).assertIsDisplayed()
    pressBack()
    compose.onNodeWithText(Format.date(today)).assertIsDisplayed()
  }

  @Test
  fun backOnTodayClosesApp() {
    show()
    // きょうを開いているときは、画面は戻るボタンを受けない。受け手がなければ、システムがアプリを閉じる
    assertFalse(backIsHandled())

    compose.onNodeWithText("‹").performClick()
    assertTrue(backIsHandled())
    pressBack()
    assertEquals(today, date)
    assertFalse(backIsHandled())
  }

  @Test
  fun backOnOtherTabIsNotTakenByDays() {
    show()
    compose.onNodeWithText("‹").performClick()
    compose.onNodeWithText("設定").performClick()

    // ほかのタブでは日を戻さない
    assertFalse(backIsHandled())
  }
}

@Composable
private fun Screen(viewModel: MainViewModel) {
  val state by viewModel.state.collectAsState()
  var tab by remember { mutableIntStateOf(TODAY_TAB) }
  MainScreen(state, tab, onTab = { tab = it }, onToday = viewModel::showToday, onBack = { viewModel.back() }) { shown ->
    if (shown == TODAY_TAB) {
      TodayScreen(
        state,
        noTodayActions.copy(
          onPrev = { viewModel.selectDate(state.day.date.minusDays(1)) },
          onNext = { viewModel.selectDate(state.day.date.plusDays(1)) },
          onDate = viewModel::selectDate,
        ),
      )
    } else {
      Text("ほかのタブ")
    }
  }
}
