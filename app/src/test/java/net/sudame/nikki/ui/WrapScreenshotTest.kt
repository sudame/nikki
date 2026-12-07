package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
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

  /** 記録が遅く始まる日を、文字を大きくして撮る。時刻の列が広がり、「12時ごろ」が折り返さないかを見る。 */
  @Test
  fun lateStartDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("late_start_day_large_font", FakeDays.lateStartDay)
  }

  /** 乗り換えのある移動の途中の雨。区切りの間に細い行が挟まり、左の時刻の列は時刻の順のまま。 */
  @Test
  fun legMarksDay() = capture("leg_marks_day", FakeDays.legMarksDay)

  /** 同じ日を文字を大きくして撮る。「4時ごろ」「13時ごろ」「25時ごろ」が時刻の列で折り返さないかを見る。 */
  @Test
  fun legMarksDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("leg_marks_day_large_font", FakeDays.legMarksDay)
  }

  /** 1 年前の行の長い施設名。語の途中で折り返さず、同じ名前は 1 回だけ出る。 */
  @Test
  fun yearsAgoLongName() = capture("years_ago_long_name", FakeDays.yearsAgoLongNameDay)

  @Test
  fun yearsAgoLongNameLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("years_ago_long_name_large_font", FakeDays.yearsAgoLongNameDay)
  }

  /** カタカナの続く名前。連なりの途中で折り返さない。 */
  @Test
  fun katakanaDay() = capture("katakana_day", WrapDays.katakanaDay)

  @Test
  fun katakanaDayLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    capture("katakana_day_large_font", WrapDays.katakanaDay)
  }

  /**
   * 今いる滞在のカタカナの名前。名前の欄は「いまここ」の分だけ狭い。
   * ふつうの文字なら連なりは 1 行に入るのでつなぐ。文字を大きくすると入らないので、ICU の切れ目で折り返す。
   */
  private fun captureNow(name: String) {
    val state = FakeDays.state(WrapDays.katakanaNowDay).copy(today = FakeDays.date, setup = Setup(location = true, background = true, notifications = true))
    compose.setScreen {
      CompositionLocalProvider(LocalClock provides { FakeDays.at(10, 5) }) { TodayScreen(state, noTodayActions) }
    }
    compose.onRoot().captureRoboImage("today/today_$name.png")
  }

  @Test
  fun katakanaNow() = captureNow("katakana_now")

  @Test
  fun katakanaNowLargeFont() {
    RuntimeEnvironment.setFontScale(1.3f)
    captureNow("katakana_now_large_font")
  }
}
