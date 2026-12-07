package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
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

  /** 運動もある全部入りの日の上半分。ランの移動には題名だけを添え、体育館では予定と運動を時刻の順に並べる。 */
  @Test
  fun exerciseDayTop() = capture(FakeDays.exerciseDay, "exercise_day_top")

  /** 運動もある全部入りの日の下半分。夜の水泳は記録なしの行に添える。 */
  @Test
  fun exerciseDayBottom() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.exerciseDay), noTodayActions) }
    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("就寝", substring = true))
    compose.onRoot().captureRoboImage("today/today_exercise_day_bottom.png")
  }

  @Test
  fun sleepOnlyDay() = capture(FakeDays.sleepOnlyDay, "sleep_only_day")

  /** 記録が朝の 7 時から始まる日。それより前の日の出は、最初の行の上に並ぶ。 */
  @Test
  fun lateStartDay() = capture(FakeDays.lateStartDay, "late_start_day")

  /** 全部入りの日の上半分。日の出・雨の降り出し・起床は、朝の自宅の行の下に 1 つずつ細い行で並ぶ。 */
  @Test
  fun fullDayTop() = capture(FakeDays.fullDay, "full_day_top")

  /** 全部入りの日の下半分。夕方の雨と日の入りは公園の行の下に、就寝は夜の自宅の行の下に並ぶ。 */
  @Test
  fun fullDayBottom() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.fullDay), noTodayActions) }
    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("就寝", substring = true))
    compose.onRoot().captureRoboImage("today/today_full_day_bottom.png")
  }
}
