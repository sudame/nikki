package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.Format
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「きょう」の画面の見出しに出す、まとめ・天気・祝日・日の出と日の入り。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayHeaderTest {
  @get:Rule
  val compose = createComposeRule()

  private fun show(day: DayState) = compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }

  @Test
  fun summaryShowsStepsDistanceTrainAndPlaces() {
    show(FakeDays.normalDay)

    compose.onNodeWithText("2,970歩 · 移動 5.5km · 電車 25分 · 4か所").assertIsDisplayed()
  }

  @Test
  fun weatherAndSunAreShownInHeader() {
    show(HeaderDays.weatherDay)

    compose.onNodeWithText("小雨 最高15℃ 最低8℃", substring = true).assertIsDisplayed()
    compose.onNodeWithText("日の出 5:", substring = true).assertIsDisplayed()
    compose.onNodeWithText("日の入り 18:", substring = true).assertIsDisplayed()
    compose.onNodeWithText("天気 Open-Meteo.com").assertIsDisplayed()
  }

  @Test
  fun stayRowShowsWeatherAtItsStart() {
    show(HeaderDays.weatherDay)

    compose.onNodeWithText("〜11:40 · 2時間35分 · 320歩 · 小雨 12℃").assertIsDisplayed()
    compose.onNodeWithText("〜8:40 · 15分 · 60歩 · くもり 11℃").assertIsDisplayed()
  }

  @Test
  fun withoutWeatherNothingIsShown() {
    show(FakeDays.normalDay)

    // 天気が取れない日は、天気も出典も「不明」も出さない
    assertEquals(0, compose.onAllNodesWithTextCount("Open-Meteo"))
    assertEquals(0, compose.onAllNodesWithTextCount("最高"))
    assertEquals(0, compose.onAllNodesWithTextCount("不明"))
  }

  @Test
  fun headerKeepsItsHeightWhileNewDayLoads() {
    // 予定は見出しの下に別に並ぶので、ここでは比べない
    val loaded = HeaderDays.weatherDay.copy(events = DayEvents())
    var day by mutableStateOf(loaded)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    val before = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    // 前の日へ移った直後は、まとめも天気もまだない
    val previous = FakeDays.date.minusDays(1)
    day = DayState(previous, weatherLoading = true)
    compose.onNodeWithText(Format.date(previous)).assertIsDisplayed()
    val loading = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    // 見出しの下の歩数の棒が、読み込みの間も上下しない
    assertEquals(before, loading)
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp-xhdpi")
  fun headerKeepsItsHeightAfterScrollingAway() {
    val loaded = HeaderDays.weatherDay.copy(events = DayEvents())
    var day by mutableStateOf(loaded)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    val before = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    // 一覧の下（1 年前の行のあたり）まで送り、見出しが一覧から外れたところで日を移る
    compose.onNode(hasScrollAction()).performScrollToNode(hasText("きょうの一言"))
    compose.onNodeWithText("天気 Open-Meteo.com").assertDoesNotExist()
    day = DayState(FakeDays.date.minusYears(1), weatherLoading = true)
    compose.onNode(hasScrollAction()).performScrollToIndex(0)
    val loading = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    assertEquals(before, loading)
  }

  @Test
  fun holidayNameComesFirst() {
    show(HeaderDays.holidayDay)

    compose.onNodeWithText("振替休日 · 快晴 最高22℃ 最低13℃ · 日の出", substring = true).assertIsDisplayed()
  }

  @Test
  fun tappingAttributionOpensOpenMeteo() {
    var opened: String? = null
    val handler =
      object : UriHandler {
        override fun openUri(uri: String) {
          opened = uri
        }
      }
    compose.setScreen {
      CompositionLocalProvider(LocalUriHandler provides handler) {
        TodayScreen(FakeDays.state(HeaderDays.weatherDay), noTodayActions)
      }
    }

    compose.onNodeWithText("天気 Open-Meteo.com").performClick()

    assertEquals("https://open-meteo.com/", opened)
  }

  private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
    onAllNodes(
      androidx.compose.ui.test
        .hasText(text, substring = true),
    ).fetchSemanticsNodes().size
}
