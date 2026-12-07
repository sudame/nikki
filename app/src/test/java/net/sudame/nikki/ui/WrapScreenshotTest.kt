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

  /** 日の出・起床・日の入り・就寝が 1 つの滞在の途中にある日。滞在の行の下に、時刻の細い行が 4 つ並ぶ。 */
  @Test
  fun marksDay() = capture("marks_day", FakeDays.homeDay)

  @Test
  fun marksDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("marks_day_large_font", FakeDays.homeDay)
  }

  /** 全部入りの日の上半分を、文字を大きくして撮る。「6時ごろ」などの時刻が時刻の列に収まるかを見る。 */
  @Test
  fun fullDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("full_day_large_font", FakeDays.fullDay)
  }

  /** 記録が遅く始まる日を、文字を大きくして撮る。「12時ごろ」が時刻の列に入らなければ「ごろ」の前で折り返すかを見る。 */
  @Test
  fun lateStartDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("late_start_day_large_font", FakeDays.lateStartDay)
  }
}
