package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.sudame.nikki.sources.DeviceCalendar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 設定の画面のスクリーンショット。基準の画像は app/src/test/screenshots/places/ にある。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class PlacesScreenshotTest {
  @get:Rule
  val compose = createComposeRule()

  private fun capture(
    calendars: List<DeviceCalendar>,
    chosen: Set<String>?,
    name: String,
  ) {
    compose.setScreen {
      PlacesScreen(emptyList(), emptyMap(), true, { _, _ -> }, {}) {
        CalendarChoiceCard(calendars, chosen) { _, _ -> }
      }
    }
    compose.onRoot().captureRoboImage("places/places_$name.png")
  }

  /** まだ一度も選んでいないので、すべてにチェックが付いている。 */
  @Test
  fun calendarChoiceAll() = capture(FakeCalendars.list, null, "calendar_choice_all")

  /** 家族のカレンダーだけを選んだところ。 */
  @Test
  fun calendarChoiceSome() = capture(FakeCalendars.list, setOf(FakeCalendars.family.key), "calendar_choice_some")

  /** カレンダーの許可はあるが、表示中のカレンダーがない。 */
  @Test
  fun calendarChoiceEmpty() = capture(emptyList(), null, "calendar_choice_empty")
}
