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

/** 「きょう」の画面の、天気・祝日・日の出と日の入りのある見出しのスクリーンショット。 */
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
}
