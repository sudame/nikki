package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.sudame.nikki.core.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「きょう」の画面を押したときの動き。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayScreenTest {
  @get:Rule
  val compose = createComposeRule()

  @Test
  fun tappingStayPassesThatEntry() {
    var opened: Entry? = null
    compose.setScreen {
      TodayScreen(FakeDays.state(FakeDays.normalDay), noTodayActions.copy(onEntry = { opened = it }))
    }

    compose.onNodeWithText("喫茶こもれび").performClick()

    assertEquals(FakeDays.cafe, opened)
  }

  @Test
  fun moveWithLegsShowsEachLegAndStations() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    // 区切りごとに、始まりの時刻と手段を並べる
    compose.onAllNodesWithText("徒歩", useUnmergedTree = true).assertCountEquals(2)
    compose.onNodeWithText("電車", useUnmergedTree = true).assertIsDisplayed()
    // 電車の区切りには、乗った駅・路線・降りた駅を順に並べる
    listOf("みなみ台駅", "さくら線", "きた浜駅").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
  }

  /**
   * 区切りの境目に秒の端数があっても、区切りの時刻に時間を足すと次の区切りの時刻になり、時間の和は合計と合う。
   * 境目は 8:22:50 と 8:43:10、終わりは 8:52:10 で、画面の時刻は 8:10・8:22・8:43・8:52 になる。
   */
  @Test
  fun legClocksAndDurationsAgree() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    listOf("8:22", "8:43", "〜17:30 · 8時間38分 · 400歩").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    // 移動は 8:10 から 8:52 までの 42 分で、区切りは 12 分・21 分・9 分
    listOf("42分 · 10km · 2,200歩", "12分 · 860m · 1,300歩", "21分 · 8.6km", "9分 · 570m · 900歩").forEach {
      compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed()
    }
  }

  @Test
  fun vehicleWithoutRailShowsVehicleOnly() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    compose.onNodeWithText("乗り物").assertIsDisplayed()
    compose.onNodeWithText("25分", substring = true).assertIsDisplayed()
  }

  /**
   * 長い駅名と路線名を省略せずに出す。
   * 表示されているかだけでなく、それぞれの文字が移動の行の中に収まり、次の滞在より上にあることを確かめる。
   */
  @Test
  fun longStationAndLineNamesAreShownInFull() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.manyLegsDay), noTodayActions) }

    val texts =
      listOf(
        "ひがしやまなみ高原中央公園前駅",
        "ひがしやまなみ高原鉄道本線",
        "みなとみらいかわら駅・かわらまち海浜公園駅",
        "にしかわらまち臨海線",
        "にしかわらまち臨海総合運動場前駅",
        "バス",
        "自転車",
        "25分 · 5.7km",
      )
    val row = compose.onNodeWithText("自転車").fetchSemanticsNode().boundsInRoot
    val nextStay = compose.onNodeWithText("みなと公園").fetchSemanticsNode().boundsInRoot
    texts.forEach { text ->
      val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
      val bottom = node.positionInRoot.y + node.size.height
      assertTrue("$text が移動の行からはみ出している", node.positionInRoot.y >= row.top && bottom <= row.bottom)
      assertTrue("$text が次の滞在に重なっている", bottom <= nextStay.top)
    }
  }

  /** 移動を押すとシートを開き、題に区切りをつないで出す。 */
  @OptIn(ExperimentalRoborazziApi::class)
  @Test
  fun tappingMoveOpensSheetWithLegsTitle() {
    val state = FakeDays.state(FakeDays.legsDay)
    compose.setScreen {
      var openEntry by remember { mutableStateOf<Entry?>(null) }
      TodayScreen(state, noTodayActions.copy(onEntry = { openEntry = it }))
      openEntry?.let { entry ->
        EntrySheet(entry, null, CandidatesState(), state.day.date, state.zone, onDismiss = { openEntry = null }) { _, _ -> }
      }
    }

    compose.onNodeWithText("みなみ台駅", useUnmergedTree = true).performClick()

    compose.onNodeWithText("徒歩 → 電車（さくら線） → 徒歩").assertIsDisplayed()
    captureScreenRoboImage("today/today_move_sheet.png")
  }

  /** MainActivity と同じく、押した区間のシートを開く。シートは別の窓に出るので、画面全体を撮る。 */
  @OptIn(ExperimentalRoborazziApi::class)
  @Test
  fun tappingStayOpensSheet() {
    val state = FakeDays.state(FakeDays.normalDay)
    compose.setScreen {
      var openEntry by remember { mutableStateOf<Entry?>(null) }
      TodayScreen(state, noTodayActions.copy(onEntry = { openEntry = it }))
      openEntry?.let { entry ->
        EntrySheet(entry, state.day.names[entry.startMs], CandidatesState(), state.day.date, state.zone, onDismiss = { openEntry = null }) { _, _ -> }
      }
    }

    compose.onNodeWithText("喫茶こもれび").performClick()

    compose.onNodeWithText("この場所の名前").assertIsDisplayed()
    captureScreenRoboImage("today/today_stay_sheet.png")
  }
}
