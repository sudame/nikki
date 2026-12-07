package net.sudame.nikki.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
  fun backAfterOpeningDayFromVisitsReturnsToVisits() {
    viewModel = MainViewModel(compose.activity.application)
    compose.setScreen { VisitsScreen(viewModel) }
    compose.onNodeWithText("3日前を開く").performClick()
    compose.onNodeWithText(Format.date(today.minusDays(3))).assertIsDisplayed()
    // タイムラインで日を移っても、戻るボタンは一覧へ戻る
    compose.onNodeWithText("‹").performClick()

    pressBack()

    compose.onNodeWithText("3日前を開く").assertIsDisplayed()
    // 戻ったあとは、ふだんどおり設定のタブでは戻るボタンを受けない
    assertFalse(backIsHandled())
  }

  @Test
  fun pressingTabForgetsReturnToVisits() {
    viewModel = MainViewModel(compose.activity.application)
    compose.setScreen { VisitsScreen(viewModel) }
    compose.onNodeWithText("3日前を開く").performClick()
    compose.onNodeWithText("カレンダー").performClick()
    compose.onNodeWithText("きょう").performClick()

    // 「きょう」のタブを押してきょうへ戻ったので、戻るボタンはアプリを閉じる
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

/** 設定のタブに、訪れた日の一覧の代わりの「3日前を開く」を置く。押すと MainActivity と同じく、日を開いて戻り先を覚える。 */
@Composable
private fun VisitsScreen(viewModel: MainViewModel) {
  val state by viewModel.state.collectAsState()
  var tab by remember { mutableIntStateOf(SETTINGS_TAB) }
  var returnTab by remember { mutableStateOf<Int?>(null) }
  MainScreen(
    state,
    tab,
    onTab = {
      tab = it
      returnTab = null
    },
    onToday = viewModel::showToday,
    onBack = { viewModel.back() },
    returnTab = returnTab,
    onReturn = {
      tab = returnTab ?: TODAY_TAB
      returnTab = null
    },
  ) { shown ->
    when (shown) {
      TODAY_TAB -> {
        TodayScreen(state, noTodayActions.copy(onPrev = { viewModel.selectDate(state.day.date.minusDays(1)) }))
      }

      SETTINGS_TAB -> {
        Text(
          "3日前を開く",
          modifier =
            Modifier.clickable {
              viewModel.selectDate(state.today.minusDays(3))
              tab = TODAY_TAB
              returnTab = SETTINGS_TAB
            },
        )
      }

      else -> {
        Text("ほかのタブ")
      }
    }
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
