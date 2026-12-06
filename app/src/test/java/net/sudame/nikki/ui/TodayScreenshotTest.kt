package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 「きょう」の画面のスクリーンショット。基準の画像は app/src/test/screenshots/today/ にある。
 * mise run test で基準と比べ、見た目を変えたら mise run screenshot:record で作り直す。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayScreenshotTest {
  @get:Rule
  val compose = createComposeRule()

  private fun capture(
    day: DayState,
    name: String,
  ) {
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    compose.onRoot().captureRoboImage("today/today_$name.png")
  }

  @Test
  fun normalDay() = capture(FakeDays.normalDay, "normal_day")

  @Test
  fun busyDay() = capture(FakeDays.busyDay, "busy_day")

  @Test
  fun longNames() = capture(FakeDays.longNamesDay, "long_names")

  @Test
  fun emptyDay() = capture(FakeDays.emptyDay, "empty_day")

  @Test
  fun eventsFolded() = capture(FakeDays.eventsDay, "events_folded")

  /** 6 件の滞在と見出しの下を開いたところ。 */
  @Test
  fun eventsOpen() = capture(FakeDays.eventsDay.copy(openEvents = setOf(FakeDays.library.startMs, HEADER_EVENTS)), "events_open")
}
