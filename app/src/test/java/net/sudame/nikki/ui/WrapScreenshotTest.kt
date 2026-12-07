package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 長い名前と長いまとめの行の折り返し。幅 360dp のほか、文字を大きくした設定でも撮る。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class WrapScreenshotTest {
  @get:Rule
  val compose = createComposeRule()

  private fun capture(
    name: String,
    day: DayState = WrapDays.wrapDay,
  ) {
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    compose.onRoot().captureRoboImage("today/today_$name.png")
  }

  @Test
  fun wrapDay() = capture("wrap_day")

  @Test
  fun wrapDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("wrap_day_large_font")
  }

  /** 日の出・起床・日の入り・就寝が 1 つの滞在に入る日。点と点の間でだけ折り返し、行の頭に「·」が来ないかを見る。 */
  @Test
  fun marksDay() = capture("marks_day", FakeDays.homeDay)

  @Test
  fun marksDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("marks_day_large_font", FakeDays.homeDay)
  }
}
