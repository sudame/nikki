package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.sudame.nikki.core.ShownOnly
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.YearMonth

/** 訪れた日の画面を押したときの動き。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class PlaceVisitsScreenTest {
  @get:Rule
  val compose = createComposeRule()

  private val months = mutableListOf<YearMonth>()
  private val dates = mutableListOf<LocalDate>()
  private val copied = mutableListOf<String>()
  private var backs = 0

  private fun show(
    state: VisitsState = FakeVisits.state(),
    place: net.sudame.nikki.core.KnownPlace = FakeVisits.place,
    fetched: ShownOnly? = null,
    today: LocalDate = FakeVisits.today,
  ) {
    compose.setScreen {
      PlaceVisitsScreen(
        place,
        fetched,
        placeNamesLoaded = true,
        state = state,
        today = today,
        zone = FakeDays.zone,
        actions =
          VisitsActions(
            onBack = { backs++ },
            onMonth = { months += it },
            onDate = { dates += it },
            onCopy = { copied += it },
            onRename = {},
            onDelete = {},
          ),
      )
    }
  }

  @Test
  fun showsCountAndDaysWithTimes() {
    show()

    compose.onNodeWithText("11日").assertIsDisplayed()
    compose.onNodeWithText("1日（月）").assertIsDisplayed()
    compose.onNodeWithText("8:40〜18:05").assertIsDisplayed()
    // 夜中に出た日は、その日の続きとして 24 を足して書く
    compose.onNodeWithText("9:00〜25:30").assertIsDisplayed()
  }

  @Test
  fun pressingDayOpensThatDay() {
    show()

    compose.onNodeWithText("2日（火）").performClick()

    assertEquals(listOf(LocalDate.of(2030, 4, 2)), dates)
  }

  @Test
  fun movesToPreviousMonthButNotPastThisMonth() {
    show()

    compose.onNodeWithText("‹").performClick()
    compose.onNodeWithText("›").assertIsNotEnabled()

    assertEquals(listOf(YearMonth.of(2030, 3)), months)
  }

  @Test
  fun nextMonthIsOpenFromPastMonth() {
    show(FakeVisits.state(month = YearMonth.of(2030, 2)))

    compose.onNodeWithText("›").performClick()

    assertEquals(listOf(YearMonth.of(2030, 3)), months)
  }

  @Test
  fun copyPutsMonthNameCountAndDays() {
    show(FakeVisits.state(FakeVisits.days.take(2)))

    compose.onNodeWithText("コピー").performClick()

    assertEquals(listOf("2030年4月 職場 2日\n1日（月）、2日（火）"), copied)
  }

  @Test
  fun copyLeavesOutNameFetchedFromGoogle() {
    show(FakeVisits.state(FakeVisits.days.take(1)), place = FakeVisits.place.copy(name = "", placeId = "fake-place-id"), fetched = ShownOnly("架空の喫茶店"))

    compose.onNodeWithText("架空の喫茶店").assertIsDisplayed()
    compose.onNodeWithText("コピー").performClick()

    assertEquals(listOf("2030年4月 1日\n1日（月）"), copied)
  }

  @Test
  fun emptyMonthSaysNoVisitsAndHasNoCopy() {
    show(FakeVisits.state(emptyList()))

    compose.onNodeWithText("この月に訪れた日はありません。").assertIsDisplayed()
    compose.onNodeWithText("0日").assertIsDisplayed()
    compose.onNodeWithText("コピー").assertDoesNotExist()
  }

  @Test
  fun ongoingStayTodayHasNoLeaveTime() {
    val today = FakeVisits.month.atDay(15)
    val visit = FakeVisits.visit(today, 9, 0, 13, 0)
    show(VisitsState(FakeVisits.place.id, FakeVisits.month, listOf(visit), false, visit.leaveMs + 60_000L, lastPointMs = visit.leaveMs), today = today)

    compose.onNodeWithText("9:00〜").assertIsDisplayed()
  }

  @Test
  fun overtimePastFourOClockIsStillOngoing() {
    // 9 時から職場にいて、いまは翌日の 5 時。4 時区切りのきょうは翌日だが、前の日の行が続いている
    val day = FakeVisits.month.atDay(15)
    val visit = FakeVisits.visit(day, 9, 0, 29, 0)
    show(
      VisitsState(FakeVisits.place.id, FakeVisits.month, listOf(visit), false, visit.leaveMs + 60_000L, lastPointMs = visit.leaveMs),
      today = day.plusDays(1),
    )

    compose.onNodeWithText("9:00〜").assertIsDisplayed()
  }

  @Test
  fun failedLoadSaysSoAndHasNoCopy() {
    show(VisitsState(FakeVisits.place.id, FakeVisits.month, emptyList(), loading = false, failed = true))

    compose.onNodeWithText("読み込めませんでした。開き直すと読み直します。").assertIsDisplayed()
    compose.onNodeWithText("0日").assertDoesNotExist()
    compose.onNodeWithText("この月に訪れた日はありません。").assertDoesNotExist()
    compose.onNodeWithText("コピー").assertDoesNotExist()
  }

  @Test
  fun leftPlaceTodayShowsLeaveTime() {
    // 出たあとに移動の点がある。最後の点から 20 分たっていなくても、出た時刻を出す
    val today = FakeVisits.month.atDay(15)
    val visit = FakeVisits.visit(today, 9, 0, 13, 0)
    show(
      VisitsState(FakeVisits.place.id, FakeVisits.month, listOf(visit), false, visit.leaveMs + 5 * 60_000L, lastPointMs = visit.leaveMs + 4 * 60_000L),
      today = today,
    )

    compose.onNodeWithText("9:00〜13:00").assertIsDisplayed()
  }

  @Test
  fun backReturnsToPlaceList() {
    show()

    // 名前の変更と削除は、ここから前と同じダイアログを開く。ダイアログは Robolectric の上で落ち着かないので開かない
    compose.onNodeWithText("名前を変える").assertIsDisplayed()

    compose.onNodeWithText("‹ 場所の一覧").performClick()

    assertEquals(1, backs)
  }
}
