package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 滞在の名前の読み上げの文。画面では折り返しを禁じる字を挟むが、読み上げでは素の名前を読む。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class StayNameSemanticsTest {
  @get:Rule
  val compose = createComposeRule()

  @Test
  fun `はじめて来た場所は、名前と「はじめて」を空白 1 つでつないだ 1 つの文で読む`() {
    compose.setScreen { TodayScreen(FakeDays.state(WrapDays.wrapDay), noTodayActions) }

    listOf(
      "みどり台総合運動公園管理事務所第二受付 はじめて",
      "喫茶 ☕️ ひだまりと🐈‍⬛のいる部屋 はじめて",
      "架空県立中央図書館北口分館臨時閲覧室 はじめて",
    ).forEach { compose.onAllNodesWithText(it, useUnmergedTree = true).assertCountEquals(1) }
    // 「はじめて」だけのノードはない
    compose.onAllNodesWithText("はじめて", useUnmergedTree = true).assertCountEquals(0)
  }

  @Test
  fun `はじめてでない場所は、名前だけを読む`() {
    compose.setScreen { TodayScreen(FakeDays.state(WrapDays.wrapDay), noTodayActions) }

    compose.onNodeWithText("自宅", useUnmergedTree = true).assertExists()
    compose.onAllNodesWithText("自宅 はじめて", useUnmergedTree = true).assertCountEquals(0)
  }
}
