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

/** 訪れた日の画面のスクリーンショット。基準の画像は app/src/test/screenshots/places/ にある。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class PlaceVisitsScreenshotTest {
  @get:Rule
  val compose = createComposeRule()

  private fun capture(
    state: VisitsState,
    name: String,
  ) {
    compose.setScreen {
      PlaceVisitsScreen(
        FakeVisits.place,
        null,
        placeNamesLoaded = true,
        state = state,
        today = FakeVisits.today,
        zone = FakeDays.zone,
        actions = VisitsActions({}, {}, {}, {}, {}, {}),
      )
    }
    compose.onRoot().captureRoboImage("places/places_visits_$name.png")
  }

  /** 平日に通った月。夜中まで残った日もある。 */
  @Test
  fun month() = capture(FakeVisits.state(), "month")

  /** 訪れた日のない月。 */
  @Test
  fun empty() = capture(FakeVisits.state(emptyList()), "empty")
}
