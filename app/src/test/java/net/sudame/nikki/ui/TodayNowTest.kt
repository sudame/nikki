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

/** きょうの、いまも続いている滞在の「〜いま」。長さは最後の点ではなく、いまの時刻まで伸ばす。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayNowTest {
  @get:Rule
  val compose = createComposeRule()

  /** 9:05 から喫茶店にいて、最後の点は 10:00。 */
  private val cafe = FakeDays.stay(FakeDays.at(9, 5), FakeDays.at(10), dLat = 0.03, dLon = 0.02)

  private val day =
    DayState(
      date = FakeDays.date,
      timeline = FakeDays.timeline(listOf(FakeDays.home, FakeDays.move(FakeDays.at(8, 10), FakeDays.at(9, 5), MoveMode.WALK, 0.03), cafe)),
      dayNoteLoaded = true,
    )

  /** 表示する日をきょうにした状態。許可はそろえて、許可の案内を出さない。 */
  private val state = FakeDays.state(day).copy(today = FakeDays.date, setup = Setup(location = true, background = true, notifications = true))

  /** いまは 10:12:30。 */
  private var nowMs = FakeDays.at(10, 12) + 30_000L

  private fun show() =
    compose.setScreen {
      CompositionLocalProvider(LocalClock provides { nowMs }) { TodayScreen(state, noTodayActions) }
    }

  @Test
  fun ongoingStayLastsUntilNow() {
    show()

    // 最後の点の 10:00 までの 55分ではなく、いまの 10:12 までの長さを出す
    compose.onNodeWithText("〜いま · 1時間7分").assertIsDisplayed()
    compose.onNodeWithText("いまここ").assertIsDisplayed()
  }

  @Test
  fun ongoingStayGrowsWhileScreenIsOpen() {
    show()
    compose.onNodeWithText("〜いま · 1時間7分").assertIsDisplayed()

    // 画面を開いたまま 1 分たつ
    nowMs += 60_000L
    compose.mainClock.advanceTimeBy(60_000L)

    compose.onNodeWithText("〜いま · 1時間8分").assertIsDisplayed()
  }

  @Test
  fun ongoingStayScreenshot() {
    show()
    compose.onRoot().captureRoboImage("today/today_ongoing_stay.png")
  }
}
