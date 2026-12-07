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
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import net.sudame.nikki.core.Format
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「きょう」の画面の見出しに出す、まとめ・天気・祝日。 */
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
  fun weatherIsShownInHeader() {
    show(HeaderDays.weatherDay)

    compose.onNodeWithText("小雨 最高15℃ 最低8℃", substring = true).assertIsDisplayed()
    compose.onNodeWithText("天気 Open-Meteo.com").assertIsDisplayed()
    // 日の出と日の入りは見出しに出さず、タイムラインの細い行に出す
    assertEquals(0, compose.onAllNodesWithTextCount("日の出"))
    assertEquals(0, compose.onAllNodesWithTextCount("日の入り"))
  }

  /** 滞在の行には天気を出さない。雨の移り変わりは、点のできごととしてタイムラインの細い行に出す。 */
  @Test
  fun stayRowHasNoWeather() {
    show(HeaderDays.weatherDay)

    compose.onNodeWithText("〜11:40 · 2時間35分 · 320歩").assertIsDisplayed()
    compose.onNodeWithText("〜8:40 · 15分 · 60歩").assertIsDisplayed()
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
    val loaded = HeaderDays.weatherDay
    var day by mutableStateOf(loaded)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    val before = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    // 前の日へ移った直後は、まとめも天気も見出しの下の予定（終日の予定）もまだない
    val previous = FakeDays.date.minusDays(1)
    day = loadingDay(previous)
    compose.onNodeWithText(Format.date(previous)).assertIsDisplayed()
    val loading = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    // 見出しの下の歩数の棒が、読み込みの間も上下しない
    assertEquals(before, loading)
  }

  /** #65：天気の行がまだないうちも、見出しの中身の位置を保つ。「‹」を続けて押しても外れない。 */
  @Test
  fun arrowsStayPutWhileWeatherLoads() {
    var day by mutableStateOf(HeaderDays.weatherDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    val before = compose.onNodeWithText("‹").getUnclippedBoundsInRoot()

    val previous = FakeDays.date.minusDays(1)
    day = loadingDay(previous)
    assertEquals(before, compose.onNodeWithText("‹").getUnclippedBoundsInRoot())

    // タイムラインを読み終え、天気はまだ引いている
    day = FakeDays.normalDay.copy(date = previous, weatherLoading = true)
    assertEquals(before, compose.onNodeWithText("‹").getUnclippedBoundsInRoot())

    // 天気が届いても動かない
    day = HeaderDays.weatherDay.copy(date = previous)
    assertEquals(before, compose.onNodeWithText("‹").getUnclippedBoundsInRoot())
  }

  /** 天気のない日から移ったときは、天気の行の場所を空けない。空けると矢印が下へずれる。 */
  @Test
  fun arrowsStayPutWhenComingFromDayWithoutWeather() {
    var day by mutableStateOf(FakeDays.normalDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    val before = compose.onNodeWithText("‹").getUnclippedBoundsInRoot()

    day = loadingDay(FakeDays.date.minusDays(1))
    assertEquals(before, compose.onNodeWithText("‹").getUnclippedBoundsInRoot())
  }

  /** 下まで送ったまま日を移ったら、一覧を一番上へ戻し、新しい日の見出しを出す。 */
  @Test
  @Config(qualifiers = "w360dp-h640dp-xhdpi")
  fun movingToAnotherDayScrollsBackToTop() {
    var day by mutableStateOf(HeaderDays.weatherDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    compose.onNode(hasScrollAction()).performScrollToNode(hasText("きょうの一言"))
    compose.onNodeWithText(Format.date(FakeDays.date)).assertDoesNotExist()

    val previous = FakeDays.date.minusDays(1)
    day = loadingDay(previous)
    compose.onNodeWithText(Format.date(previous)).assertIsDisplayed()

    // 読み終えて中身が替わっても、一番上のまま
    day = HeaderDays.holidayDay.copy(date = previous)
    compose.onNodeWithText(Format.date(previous)).assertIsDisplayed()
  }

  /** 同じ日を読み直しただけ（天気が届いた、定期の読み直し）なら、スクロールの位置を保つ。 */
  @Test
  @Config(qualifiers = "w360dp-h640dp-xhdpi")
  fun reloadingSameDayKeepsScroll() {
    var day by mutableStateOf(FakeDays.normalDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    compose.onNode(hasScrollAction()).performScrollToNode(hasText("きょうの一言"))

    day = HeaderDays.weatherDay
    compose.onNodeWithText("きょうの一言").assertIsDisplayed()
    compose.onNodeWithText(Format.date(FakeDays.date)).assertDoesNotExist()
  }

  /** 画面を回して描き直したときは、戻したスクロールの位置を消さない。 */
  @Test
  @Config(qualifiers = "w360dp-h640dp-xhdpi")
  fun restoredScrollIsKept() {
    val restoration = StateRestorationTester(compose)
    restoration.setContent { ScreenContent { TodayScreen(FakeDays.state(FakeDays.normalDay), noTodayActions) } }
    compose.onNode(hasScrollAction()).performScrollToNode(hasText("きょうの一言"))

    restoration.emulateSavedInstanceStateRestore()
    compose.onNodeWithText("きょうの一言").assertIsDisplayed()
    compose.onNodeWithText(Format.date(FakeDays.date)).assertDoesNotExist()
  }

  /** #76：日を移ったら見出しはすぐ新しい日にし、中身は読み終えるまで前の日のものを薄く残す。 */
  @Test
  fun previousDayStaysUntilNewDayLoads() {
    var rowTaps = 0
    val actions = noTodayActions.copy(onRow = { rowTaps++ })
    var day by mutableStateOf(FakeDays.normalDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), actions) }
    compose.onNodeWithText("喫茶こもれび").assertIsDisplayed()

    val previous = FakeDays.date.minusDays(1)
    day = loadingDay(previous)
    compose.onNodeWithText(Format.date(previous)).assertIsDisplayed()
    compose.onNodeWithText(Format.date(FakeDays.date)).assertDoesNotExist()
    // 前の日の行は残すが、押しても前の日のシートを開かない
    compose.onNodeWithText("喫茶こもれび").assertIsDisplayed().performClick()
    assertEquals(0, rowTaps)

    // 読み終えたら、新しい日の中身に差し替える
    day = HeaderDays.holidayDay.copy(date = previous)
    compose.onNodeWithText("喫茶こもれび").assertDoesNotExist()
    compose.onNodeWithText("川沿いの広場").assertIsDisplayed().performClick()
    assertEquals(1, rowTaps)
  }

  @Test
  fun previousDayIsDroppedWhenNewDayFails() {
    var day by mutableStateOf(FakeDays.normalDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }

    day = loadingDay(FakeDays.date.minusDays(1)).copy(failed = true, weatherLoading = false, eventsLoading = false)
    compose.onNodeWithText("喫茶こもれび").assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp-xhdpi")
  fun headerKeepsItsHeightAfterScrollingAway() {
    val loaded = HeaderDays.weatherDay
    var day by mutableStateOf(loaded)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    val before = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    // 一覧の下（1 年前の行のあたり）まで送り、見出しが一覧から外れたところで日を移る
    compose.onNode(hasScrollAction()).performScrollToNode(hasText("きょうの一言"))
    compose.onNodeWithText("天気 Open-Meteo.com").assertDoesNotExist()
    day = loadingDay(FakeDays.date.minusYears(1))
    compose.onNode(hasScrollAction()).performScrollToIndex(0)
    val loading = compose.onNodeWithText("4時").getUnclippedBoundsInRoot().top

    assertEquals(before, loading)
  }

  @Test
  fun holidayNameComesFirst() {
    show(HeaderDays.holidayDay)

    compose.onNodeWithText("振替休日 · 快晴 最高22℃ 最低13℃").assertIsDisplayed()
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
