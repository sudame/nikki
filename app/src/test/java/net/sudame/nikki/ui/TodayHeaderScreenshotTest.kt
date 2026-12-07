package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「きょう」の画面の、天気と祝日のある見出しのスクリーンショット。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayHeaderScreenshotTest {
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
  fun weatherDay() = capture(HeaderDays.weatherDay, "weather_day")

  @Test
  fun holidayDay() = capture(HeaderDays.holidayDay, "holiday_day")

  @Test
  fun longHolidayDay() = capture(HeaderDays.longHolidayDay, "long_holiday_day")

  /** 日を移った直後。見出しは新しい日で、天気の行の場所を空け、中身は読み終えるまで前の日を薄く残す。 */
  @Test
  fun loadingPreviousDay() {
    var day by mutableStateOf(HeaderDays.weatherDay)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions) }
    day = loadingDay(FakeDays.date.minusDays(1))
    compose.onRoot().captureRoboImage("today/today_loading_previous_day.png")
  }
}
