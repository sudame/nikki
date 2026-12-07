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

  /** 徒歩・電車・徒歩の区切りのある移動と、路線を推測できなかった「乗り物」の移動。 */
  @Test
  fun moveLegs() = capture(FakeDays.legsDay, "move_legs")

  /** 区切りが 6 つあり、駅や路線の名前が長い移動。 */
  @Test
  fun manyLegs() = capture(FakeDays.manyLegsDay, "many_legs")

  /** 昼に何時間も記録が抜けた日。抜けた間は「記録なし」の控えめな行になり、その間を指す一言を添える。 */
  @Test
  fun gapDay() = capture(FakeDays.gapDay, "gap_day")

  @Test
  fun sleepDay() = capture(FakeDays.sleepDay, "sleep_day")

  /** 運動が移動・予定のある滞在に重なり、どの行にも重ならない運動は見出しの下に出る日。 */
  @Test
  fun exerciseDay() = capture(FakeDays.exerciseDay, "exercise_day")

  @Test
  fun sleepOnlyDay() = capture(FakeDays.sleepOnlyDay, "sleep_only_day")
}
