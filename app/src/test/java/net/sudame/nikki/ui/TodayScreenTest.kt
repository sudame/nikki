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
import org.junit.Assert.assertNull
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

  /** ViewModel と同じ開け閉め（[withEventsToggled]）で、押した結果を画面に戻す。 */
  private fun showWithToggle(
    day: DayState,
    onEntry: (Entry) -> Unit = {},
  ) {
    compose.setScreen {
      var state by remember { mutableStateOf(FakeDays.state(day)) }
      TodayScreen(
        state,
        noTodayActions.copy(
          onEntry = onEntry,
          onToggleEvents = { key -> state = state.copy(day = state.day.withEventsToggled(key)) },
        ),
      )
    }
  }

  @Test
  fun threeEventsAreShownWithoutFolding() {
    showWithToggle(FakeDays.eventsDay)

    compose.onNodeWithText("9:00〜9:30 朝会").assertIsDisplayed()
    compose.onNodeWithText("11:30〜11:45 昼前の確認").assertIsDisplayed()
    // 畳むのは 6 件の滞在と見出しの下だけ
    compose.onAllNodesWithText("ほか", substring = true).assertCountEquals(2)
  }

  @Test
  fun moreThanThreeEventsFoldAndOpenOnTap() {
    var opened: Entry? = null
    showWithToggle(FakeDays.eventsDay) { opened = it }

    compose.onNodeWithText("勉強会 3", substring = true).assertIsDisplayed()
    compose.onAllNodesWithText("勉強会 4", substring = true).assertCountEquals(0)

    compose.onNodeWithText("ほか 3 件").performClick()

    compose.onNodeWithText("勉強会 6", substring = true).assertIsDisplayed()
    compose.onAllNodesWithText("ほか 3 件").assertCountEquals(0)
    // 開け閉めを押しても、滞在のシートは開かない
    assertNull(opened)

    compose.onNodeWithText("たたむ").performClick()

    compose.onAllNodesWithText("勉強会 4", substring = true).assertCountEquals(0)
    compose.onNodeWithText("ほか 3 件").assertIsDisplayed()
  }

  @Test
  fun headerEventsFoldAndOpenOnTap() {
    showWithToggle(FakeDays.eventsDay)

    compose.onNodeWithText("終日 資源ごみの日").assertIsDisplayed()
    compose.onNodeWithText("18:00〜18:15 夕方の電話").assertIsDisplayed()
    compose.onAllNodesWithText("日記を書く", substring = true).assertCountEquals(0)

    compose.onNodeWithText("ほか 2 件").performClick()

    compose.onNodeWithText("20:30〜20:45 日記を書く").assertIsDisplayed()
    // 見出しを開いても、滞在の予定は畳んだまま
    compose.onNodeWithText("ほか 3 件").assertIsDisplayed()
  }

  @Test
  fun toggleEventsReportsStayStartAndHeaderKey() {
    val toggled = mutableListOf<Long>()
    compose.setScreen {
      TodayScreen(FakeDays.state(FakeDays.eventsDay), noTodayActions.copy(onToggleEvents = { toggled += it }))
    }

    compose.onNodeWithText("ほか 3 件").performClick()
    compose.onNodeWithText("ほか 2 件").performClick()

    assertEquals(listOf(FakeDays.library.startMs, HEADER_EVENTS), toggled)
  }
}
