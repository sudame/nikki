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
    compose.onNodeWithText("8:22").assertIsDisplayed()
    compose.onNodeWithText("8:43").assertIsDisplayed()
    compose.onAllNodesWithText("徒歩", useUnmergedTree = true).assertCountEquals(2)
    compose.onNodeWithText("電車").assertIsDisplayed()
    // 電車の区切りには、乗った駅・路線・降りた駅を順に並べる
    listOf("みなみ台駅", "さくら線", "きた浜駅").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    // 区切りの時間の和は、合計の行の時間と同じになる
    compose.onNodeWithText("42分 · ", substring = true).assertIsDisplayed()
    compose.onNodeWithText("12分", substring = true).assertIsDisplayed()
    compose.onNodeWithText("21分", substring = true).assertIsDisplayed()
    compose.onNodeWithText("9分", substring = true).assertIsDisplayed()
  }

  @Test
  fun vehicleWithoutRailShowsVehicleOnly() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    compose.onNodeWithText("乗り物").assertIsDisplayed()
    compose.onNodeWithText("25分", substring = true).assertIsDisplayed()
  }

  @Test
  fun longStationAndLineNamesAreShownInFull() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.manyLegsDay), noTodayActions) }

    // 長い名前も省略せず、駅と路線を 1 語ずつ出す
    listOf(
      "ひがしやまなみ高原中央公園前駅",
      "ひがしやまなみ高原鉄道本線",
      "みなとみらいかわら駅・かわらまち海浜公園駅",
      "にしかわらまち臨海線",
      "にしかわらまち臨海総合運動場前駅",
    ).forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    compose.onNodeWithText("バス").assertIsDisplayed()
    compose.onNodeWithText("自転車").assertIsDisplayed()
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
