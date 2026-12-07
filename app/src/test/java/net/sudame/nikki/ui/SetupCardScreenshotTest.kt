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

/** 記録の許可の一覧のスクリーンショット。基準の画像は app/src/test/screenshots/setup/ にある。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class SetupCardScreenshotTest {
  @get:Rule
  val compose = createComposeRule()

  /** Health Connect のある端末で、歩数と睡眠は許可し、運動はまだ許可していない。 */
  @Test
  fun healthItems() {
    val setup = Setup(location = true, background = true, notifications = true, stepsAvailable = true, steps = true, sleep = true)
    compose.setScreen { SetupCard(setup, noTodayActions.setup) }
    compose.onRoot().captureRoboImage("setup/setup_card_health.png")
  }
}
