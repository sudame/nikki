package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

  @Test
  fun sleepMarksAppearInsideTheStaysAtThoseTimes() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.sleepDay), noTodayActions) }

    compose.onNodeWithText("起床 7:10（6時間30分）").assertIsDisplayed()
    compose.onNodeWithText("就寝 24:40").assertExists()
  }

  @Test
  fun sleepMarksWithoutAnyStayAppearOnTheirOwnLine() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.sleepOnlyDay), noTodayActions) }

    compose.onNodeWithText("起床 7:10（6時間30分） · 就寝 24:40").assertIsDisplayed()
  }
}
