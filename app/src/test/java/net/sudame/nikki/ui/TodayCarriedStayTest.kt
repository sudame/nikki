package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.sudame.nikki.core.MoveMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 前後の日にまたがる滞在。行の時刻は 4 時の窓で切るが、長さは前後の日からの通しで出す。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayCarriedStayTest {
  @get:Rule
  val compose = createComposeRule()

  private val dayMs = 24 * 3_600_000L

  /** 前の日の 21:30 から家にいて、最後の点は 10:00。行は窓の頭の 4:00 から始まる。 */
  private val home = FakeDays.stay(FakeDays.at(4), FakeDays.at(10), place = FakeDays.known("自宅")).copy(wholeStartMs = FakeDays.at(21, 30) - dayMs)

  /** いまは 10:12:30。 */
  private val nowMs = FakeDays.at(10, 12) + 30_000L

  @Test
  fun carriedOngoingStayCountsFromPreviousDay() {
    showToday()

    // 4:00 からの 6時間12分ではなく、前の日の 21:30 からの長さを出す
    compose.onNodeWithText("〜いま · 12時間42分").assertIsDisplayed()
  }

  @Test
  fun carriedOngoingStayScreenshot() {
    showToday()
    compose.onRoot().captureRoboImage("today/today_carried_stay.png")
  }

  @Test
  fun stayIntoNextDayCountsUntilItEnds() {
    // 22:10 に家に着き、次の日の 7:40 まで家にいた。行は窓の終わりの 28:00 で切る
    val night = FakeDays.stay(FakeDays.at(22, 10), FakeDays.at(28), place = FakeDays.known("自宅")).copy(wholeEndMs = FakeDays.at(31, 40))
    val walk = FakeDays.move(FakeDays.at(21, 50), FakeDays.at(22, 10), MoveMode.WALK, 0.01)
    val day = DayState(date = FakeDays.date, timeline = FakeDays.timeline(listOf(walk, night)), dayNoteLoaded = true)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }

    compose.onNodeWithText("〜28:00 · 9時間30分").assertIsDisplayed()
  }

  private fun showToday() {
    val day = DayState(date = FakeDays.date, timeline = FakeDays.timeline(listOf(home)), dayNoteLoaded = true)
    // 表示する日をきょうにする。許可はそろえて、許可の案内を出さない
    val state = FakeDays.state(day).copy(today = FakeDays.date, setup = Setup(location = true, background = true, notifications = true))
    compose.setScreen {
      CompositionLocalProvider(LocalClock provides { nowMs }) { TodayScreen(state, noTodayActions) }
    }
  }
}
