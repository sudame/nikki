package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.sudame.nikki.core.CalendarEvent
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.DayGap
import net.sudame.nikki.core.DayMove
import net.sudame.nikki.core.Exercise
import net.sudame.nikki.core.ExerciseKind
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.TraceRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/** 「きょう」の画面を押したときの動き。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TodayScreenTest {
  @get:Rule
  val compose = createComposeRule()

  @Test
  fun tappingStayPassesThatRow() {
    var opened: TraceRow? = null
    compose.setScreen {
      TodayScreen(FakeDays.state(FakeDays.normalDay), noTodayActions.copy(onRow = { opened = it }))
    }

    compose.onNodeWithText("喫茶こもれび").performClick()

    assertEquals(FakeDays.cafe, opened?.trace)
    // 一言は指す時刻を含む行に添えて渡す
    assertEquals(listOf(FakeDays.cafeNote), opened?.notes)
  }

  @Test
  fun moveWithLegsShowsEachLegAndStations() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    // 区切りごとに、始まりの時刻と手段を並べる
    compose.onAllNodesWithText("徒歩", useUnmergedTree = true).assertCountEquals(2)
    compose.onNodeWithText("電車", useUnmergedTree = true).assertIsDisplayed()
    // 電車の区切りには、乗った駅・路線・降りた駅を順に並べる
    listOf("みなみ台駅", "さくら線", "きた浜駅").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
  }

  /**
   * 区切りの境目に秒の端数があっても、区切りの時刻に時間を足すと次の区切りの時刻になり、時間の和は合計と合う。
   * 境目は 8:22:50 と 8:43:10、終わりは 8:52:10 で、画面の時刻は 8:10・8:22・8:43・8:52 になる。
   */
  @Test
  fun legClocksAndDurationsAgree() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    listOf("8:22", "8:43", "〜17:30 · 8時間38分 · 400歩").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    // 移動は 8:10 から 8:52 までの 42 分で、区切りは 12 分・21 分・9 分
    listOf("42分 · 10km · 2,200歩", "12分 · 860m · 1,300歩", "21分 · 8.6km", "9分 · 570m · 900歩").forEach {
      compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed()
    }
  }

  @Test
  fun vehicleWithoutRailShowsVehicleOnly() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legsDay), noTodayActions) }

    compose.onNodeWithText("乗り物").assertIsDisplayed()
    compose.onNodeWithText("25分", substring = true).assertIsDisplayed()
  }

  /**
   * 長い駅名と路線名を省略せずに出す。
   * 表示されているかだけでなく、それぞれの文字が移動の行の中に収まり、次の滞在より上にあることを確かめる。
   */
  @Test
  fun longStationAndLineNamesAreShownInFull() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.manyLegsDay), noTodayActions) }

    val texts =
      listOf(
        "ひがしやまなみ高原中央公園前駅",
        "ひがしやまなみ高原鉄道本線",
        "みなとみらいかわら駅・かわらまち海浜公園駅",
        "にしかわらまち臨海線",
        "にしかわらまち臨海総合運動場前駅",
        "バス",
        "自転車",
        "25分 · 5.7km",
      )
    val row = compose.onNodeWithText("自転車").fetchSemanticsNode().boundsInRoot
    val nextStay = compose.onNodeWithText("みなと公園").fetchSemanticsNode().boundsInRoot
    texts.forEach { text ->
      val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
      val bottom = node.positionInRoot.y + node.size.height
      assertTrue("$text が移動の行からはみ出している", node.positionInRoot.y >= row.top && bottom <= row.bottom)
      assertTrue("$text が次の滞在に重なっている", bottom <= nextStay.top)
    }
  }

  /** 移動を押すとシートを開き、題に区切りをつないで出す。 */
  @OptIn(ExperimentalRoborazziApi::class)
  @Test
  fun tappingMoveOpensSheetWithLegsTitle() {
    val state = FakeDays.state(FakeDays.legsDay)
    compose.setScreen {
      var openRow by remember { mutableStateOf<TraceRow?>(null) }
      TodayScreen(state, noTodayActions.copy(onRow = { openRow = it }))
      openRow?.let { row ->
        TraceSheet(row, null, CandidatesState(), state.day.date, state.zone, onDismiss = { openRow = null }) { _, _ -> }
      }
    }

    compose.onNodeWithText("みなみ台駅", useUnmergedTree = true).performClick()

    compose.onNodeWithText("徒歩 → 電車（さくら線） → 徒歩").assertIsDisplayed()
    captureScreenRoboImage("today/today_move_sheet.png")
  }

  /** MainActivity と同じく、押した行のシートを開く。シートは別の窓に出るので、画面全体を撮る。 */
  @OptIn(ExperimentalRoborazziApi::class)
  @Test
  fun tappingStayOpensSheet() {
    val state = FakeDays.state(FakeDays.normalDay)
    compose.setScreen {
      var openRow by remember { mutableStateOf<TraceRow?>(null) }
      TodayScreen(state, noTodayActions.copy(onRow = { openRow = it }))
      openRow?.let { row ->
        TraceSheet(row, state.day.names[row.startMs], CandidatesState(), state.day.date, state.zone, onDismiss = { openRow = null }) { _, _ -> }
      }
    }

    compose.onNodeWithText("喫茶こもれび").performClick()

    compose.onNodeWithText("この場所の名前").assertIsDisplayed()
    captureScreenRoboImage("today/today_stay_sheet.png")
  }

  /** ViewModel と同じ開け閉め（[withEventsToggled]）で、押した結果を画面に戻す。 */
  private fun showWithToggle(
    day: DayState,
    onRow: (TraceRow) -> Unit = {},
  ) {
    compose.setScreen {
      var state by remember { mutableStateOf(FakeDays.state(day)) }
      TodayScreen(
        state,
        noTodayActions.copy(
          onRow = onRow,
          onToggleEvents = { key -> state = state.copy(day = state.day.withEventsToggled(key)) },
        ),
      )
    }
  }

  @Test
  fun threeEventsAreShownWithoutFolding() {
    showWithToggle(FakeDays.eventsDay)

    compose.onNodeWithText("9:00〜9:30 朝会").assertIsDisplayed()
    compose.onNodeWithText("11:30〜11:45 昼前の確認").assertIsDisplayed()
    // 畳むのは 6 件の滞在と見出しの下だけ
    compose.onAllNodesWithText("ほか", substring = true).assertCountEquals(2)
  }

  @Test
  fun moreThanThreeEventsFoldAndOpenOnTap() {
    var opened: TraceRow? = null
    showWithToggle(FakeDays.eventsDay) { opened = it }

    compose.onNodeWithText("勉強会 3", substring = true).assertIsDisplayed()
    compose.onAllNodesWithText("勉強会 4", substring = true).assertCountEquals(0)

    compose.onNodeWithText("ほか 3 件").performClick()

    compose.onNodeWithText("勉強会 6", substring = true).assertIsDisplayed()
    compose.onAllNodesWithText("ほか 3 件").assertCountEquals(0)
    // 開け閉めを押しても、滞在のシートは開かない
    assertNull(opened)

    compose.onNodeWithText("たたむ").performClick()

    compose.onAllNodesWithText("勉強会 4", substring = true).assertCountEquals(0)
    compose.onNodeWithText("ほか 3 件").assertIsDisplayed()
  }

  @Test
  fun headerEventsFoldAndOpenOnTap() {
    showWithToggle(FakeDays.eventsDay)

    compose.onNodeWithText("終日 資源ごみの日").assertIsDisplayed()
    compose.onNodeWithText("18:00〜18:15 夕方の電話").assertIsDisplayed()
    compose.onAllNodesWithText("日記を書く", substring = true).assertCountEquals(0)

    compose.onNodeWithText("ほか 2 件").performClick()

    compose.onNodeWithText("20:30〜20:45 日記を書く").assertIsDisplayed()
    // 見出しを開いても、滞在の予定は畳んだまま
    compose.onNodeWithText("ほか 3 件").assertIsDisplayed()
  }

  @Test
  fun toggleEventsReportsStayStartAndHeaderKey() {
    val toggled = mutableListOf<Long>()
    compose.setScreen {
      TodayScreen(FakeDays.state(FakeDays.eventsDay), noTodayActions.copy(onToggleEvents = { toggled += it }))
    }

    compose.onNodeWithText("ほか 3 件").performClick()
    compose.onNodeWithText("ほか 2 件").performClick()

    assertEquals(listOf(FakeDays.library.startMs, HEADER_EVENTS), toggled)
  }

  @Test
  fun toggleCanBeTappedOutsideItsText() {
    var opened: TraceRow? = null
    showWithToggle(FakeDays.eventsDay) { opened = it }

    // 文字は小さいまま、押せる高さは指の大きさだけ取る。文字から外れた、押せる範囲の上の端を押しても開く
    val toggle = compose.onNodeWithText("ほか 3 件")
    toggle.assertHeightIsAtLeast(48.dp)
    toggle.performTouchInput { click(Offset(centerX, 2f)) }

    compose.onNodeWithText("たたむ").assertIsDisplayed()
    assertNull(opened)
  }

  /** 開いた予定は、一覧の外へ流れて戻ってきても開いたまま。画面を低くして、滞在の行を一度描かれない所まで離す。 */
  @Config(qualifiers = "w360dp-h400dp-xhdpi")
  @Test
  fun openEventsStayOpenAfterScrollingAway() {
    showWithToggle(FakeDays.eventsDay)
    val list = compose.onNode(hasScrollAction())

    list.performScrollToNode(hasText("ほか 3 件"))
    compose.onNodeWithText("ほか 3 件").performClick()
    compose.onNodeWithText("たたむ").assertIsDisplayed()

    list.performScrollToIndex(0)
    // 滞在の行は画面の外で、描かれていない
    compose.onAllNodesWithText("勉強会 6", substring = true).assertCountEquals(0)

    list.performScrollToNode(hasText("勉強会 6", substring = true))
    compose.onNodeWithText("たたむ").assertIsDisplayed()
  }

  @Test
  fun sleepMarksAppearAsTheirOwnLines() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.sleepDay), noTodayActions) }

    compose.onNodeWithText("7:10 起床（6時間30分）").assertIsDisplayed()
    compose.onNodeWithText("24:40 就寝").assertExists()
  }

  /**
   * 点のできごとは滞在の行の中に入れず、行のすぐ下に時刻の細い行として 1 つずつ並べる。滞在は割らない。
   * 並びは、朝の自宅、日の出、雨の降り出し、起床、次の移動の順になる。見出しには出さない。
   */
  @Test
  fun marksStandAsTheirOwnLinesBelowTheMorningStay() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.fullDay), noTodayActions) }

    // 滞在の行（押せるまとまり）の中には、点のできごとの言葉が入らない
    compose.onNode(hasClickAction() and hasText("〜8:10 · 4時間10分")).assert(!hasText("日の出", substring = true))
    compose.onAllNodes(hasClickAction() and hasText("日の出", substring = true)).assertCountEquals(0)
    compose.onAllNodes(hasClickAction() and hasText("起床", substring = true)).assertCountEquals(0)

    val stay = compose.onNodeWithText("〜8:10 · 4時間10分").top()
    val sunrise = compose.onNode(hasText("日の出", substring = true)).top()
    val rain = compose.onNodeWithText("6時ごろ 雨が降り出す").top()
    val wake = compose.onNodeWithText("7:10 起床（6時間30分）").top()
    val move = compose.onAllNodesWithText("8:10").onFirst().top()
    assertTrue("$stay $sunrise $rain $wake $move", stay < sunrise && sunrise < rain && rain < wake && wake < move)
    // 日の出は 1 か所だけに出て、見出しには出ない
    compose.onAllNodesWithText("日の出", substring = true).assertCountEquals(1)
  }

  /**
   * 雨の降り始めとやみも、ほかの点と同じく細い行で出す。8 時の 1 時間だけの晴れ間は、雨の続きとしてまとめる。
   * 降り始めのすぐ後にやみが続けば 1 行にまとめ、日の入りとは別の行にする。
   */
  @Test
  fun rainMarksStandAsTheirOwnLines() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.fullDay), noTodayActions) }

    compose.onNodeWithText("天気 Open-Meteo.com").assertIsDisplayed()
    compose.onNodeWithText("6時ごろ 雨が降り出す").assertIsDisplayed()
    compose.onNodeWithText("〜8:10 · 4時間10分").assertIsDisplayed()
    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("10時ごろ 雨がやむ"))
    compose.onNodeWithText("10時ごろ 雨がやむ").assertIsDisplayed()
    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("日の入り", substring = true))
    val rain = compose.onNodeWithText("17時ごろ 雨（18時ごろまで）").top()
    val sunset = compose.onNode(hasText("日の入り", substring = true)).top()
    assertTrue("$rain $sunset", rain < sunset)
  }

  /** 乗り換えのある移動の途中の雨は、降り出した時刻に進んでいた区切りの後ろ、次の区切りの前に並べる。どちらの区切りを押しても移動のシートを開く。 */
  @Test
  fun marksInsideAMoveStandBetweenItsLegs() {
    var opened: TraceRow? = null
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legMarksDay), noTodayActions.copy(onRow = { opened = it })) }

    val walk = compose.onNodeWithText("13分 · 860m · 1,100歩").top()
    val rain = compose.onNodeWithText("13時ごろ 雨が降り出す").top()
    val train = compose.onNodeWithText("13:03").top()
    assertTrue("$walk $rain $train", walk < rain && rain < train)
    compose.onNodeWithText("13:03").performClick()
    assertTrue(opened?.trace is DayMove)
  }

  /** 記録が始まる前の日の出は、最初の行の上に並べる。時刻の順を崩さない。 */
  @Test
  fun marksBeforeTheFirstRecordStandAboveTheFirstRow() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.lateStartDay), noTodayActions) }

    val sunrise = compose.onNode(hasText("日の出", substring = true)).top()
    val stay = compose.onNodeWithText("7:00").top()
    val wake = compose.onNodeWithText("7:10 起床（6時間30分）").top()
    assertTrue("$sunrise $stay $wake", sunrise < stay && stay < wake)
  }

  @Test
  fun exercisesAppearInTheOverlappingRowsWithoutRepeatingTheMove() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.exerciseDay), noTodayActions) }

    // ランの移動に重なるランは、題名だけを添える。徒歩に重なるウォーキングは何も出さない
    compose.onNodeWithText("朝の一周").assertIsDisplayed()
    compose.onAllNodesWithText("ランニング", substring = true).assertCountEquals(0)
    compose.onAllNodesWithText("ウォーキング", substring = true).assertCountEquals(0)
    // 体育館では予定と運動を時刻の順に並べる
    val list = compose.onNode(hasScrollToIndexAction())
    list.performScrollToNode(hasText("10:30〜11:30 体験レッスン"))
    val first =
      compose
        .onNodeWithText("9:20〜9:30 受付で会員証を受け取る", useUnmergedTree = true)
        .fetchSemanticsNode()
        .positionInRoot.y
    val gym =
      compose
        .onNodeWithText("9:30〜10:15 筋トレ", useUnmergedTree = true)
        .fetchSemanticsNode()
        .positionInRoot.y
    val last =
      compose
        .onNodeWithText("10:30〜11:30 体験レッスン", useUnmergedTree = true)
        .fetchSemanticsNode()
        .positionInRoot.y
    assertTrue(first < gym && gym < last)
    // 夜の水泳は記録なしの行に添える
    list.performScrollToNode(hasText("20:00〜20:45 水泳"))
    compose.onNodeWithText("20:00〜20:45 水泳").assertIsDisplayed()
  }

  /** 見出しでは、終日の予定を時刻のある予定より先に出す。終日の予定は UTC の 0 時を持つので、時刻で並べ直すと間に入ってしまう。 */
  @Test
  fun headerKeepsAllDayEventsFirst() {
    val utcMidnight =
      FakeDays.date
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()
    val events =
      DayEvents(
        allDay = listOf(CalendarEvent(ShownOnly("町内の清掃"), utcMidnight, utcMidnight + 86_400_000L, allDay = true)),
        unmatched = listOf(CalendarEvent(ShownOnly("朝の電話"), FakeDays.at(6), FakeDays.at(6, 15))),
      )
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.eventsDay.copy(events = events)), noTodayActions) }

    val allDay =
      compose
        .onNodeWithText("終日 町内の清掃", useUnmergedTree = true)
        .fetchSemanticsNode()
        .positionInRoot.y
    val timed =
      compose
        .onNodeWithText("6:00〜6:15 朝の電話", useUnmergedTree = true)
        .fetchSemanticsNode()
        .positionInRoot.y
    assertTrue(allDay < timed)
  }

  /** 予定と運動を合わせて 4 件になる滞在は、3 件まで出して残りを「ほか 1 件」と畳み、押すと開く。 */
  @Test
  fun eventsAndExercisesFoldTogether() {
    val yoga = Exercise(ExerciseKind.YOGA, null, FakeDays.at(11, 40), FakeDays.at(12, 10))
    val day = FakeDays.exerciseDay.let { it.copy(exercises = it.exercises + yoga) }
    val gym = FakeDays.at(9, 15)
    val toggled = mutableListOf<Long>()
    var open by mutableStateOf(false)
    compose.setScreen {
      val shown = if (open) day.copy(openEvents = setOf(gym)) else day
      TodayScreen(FakeDays.state(shown), noTodayActions.copy(onToggleEvents = { toggled += it }))
    }
    val list = compose.onNode(hasScrollToIndexAction())

    list.performScrollToNode(hasText("ほか 1 件"))
    compose.onAllNodesWithText("11:40〜12:10 ヨガ").assertCountEquals(0)
    compose.onNodeWithText("ほか 1 件").performClick()
    assertEquals(listOf(gym), toggled)

    open = true
    list.performScrollToNode(hasText("たたむ"))
    compose.onNodeWithText("11:40〜12:10 ヨガ", useUnmergedTree = true).assertExists()
  }

  @Test
  fun exerciseDuringAShownGapAppearsInTheGapRow() {
    val walk = Exercise(ExerciseKind.WALKING, null, FakeDays.at(11), FakeDays.at(12))
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.gapDay.copy(exercises = listOf(walk))), noTodayActions) }

    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("11:00〜12:00 ウォーキング"))
    compose.onNodeWithText("11:00〜12:00 ウォーキング").assertIsDisplayed()
  }

  /** 乗り換えのある移動に添えた運動は、区切りの間に点の細い行を挟んでも 1 回だけ、最後の区切りの後ろに出す。 */
  @Test
  fun exerciseOnAMoveWithMarksBetweenLegsAppearsOnceAfterTheLastLeg() {
    val walk = Exercise(ExerciseKind.WALKING, null, FakeDays.at(13, 2), FakeDays.at(13, 12))
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.legMarksDay.copy(exercises = listOf(walk))), noTodayActions) }

    compose.onAllNodesWithText("13:02〜13:12 ウォーキング", substring = true).assertCountEquals(1)
    val rain = compose.onNodeWithText("13時ごろ 雨が降り出す").top()
    val lastLeg = compose.onNodeWithText("13:10", useUnmergedTree = true).top()
    val exercise = compose.onNodeWithText("13:02〜13:12 ウォーキング", substring = true, useUnmergedTree = true).top()
    assertTrue("$rain $lastLeg $exercise", rain < lastLeg && lastLeg < exercise)
  }

  @Test
  fun sleepMarksWithoutAnyStayAppearOnTheirOwnLines() {
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.sleepOnlyDay), noTodayActions) }

    compose.onNodeWithText("7:10 起床（6時間30分）").assertIsDisplayed()
    compose.onNodeWithText("24:40 就寝").assertIsDisplayed()
  }

  /** 何時間も記録が抜けた間は、移動ではなく「記録なし」の控えめな行で出し、その間を指す一言を添える。日の終わりの記録なしは行にしない。 */
  @Test
  fun gapShowsAsQuietRowWithItsNote() {
    var opened: TraceRow? = null
    compose.setScreen { TodayScreen(FakeDays.state(FakeDays.gapDay), noTodayActions.copy(onRow = { opened = it })) }

    compose.onNodeWithText("記録なし · 2時間25分").assertIsDisplayed()
    compose.onAllNodesWithText("記録なし", substring = true).assertCountEquals(1)
    compose.onNodeWithText("電池が切れていた").assertIsDisplayed()

    // 行の真ん中は添えた一言（押すと一言のシート）なので、行の上の端を押す
    compose.onNodeWithText("記録なし · 2時間25分").performTouchInput { click(Offset(centerX, 4f)) }
    assertEquals(
      FakeDays.gapDay.timeline!!
        .traces
        .first { it is DayGap },
      opened?.trace,
    )
  }

  /** 記録なしの行を押すと、題を「記録なし」にしたシートを開き、一言だけを書ける。 */
  @OptIn(ExperimentalRoborazziApi::class)
  @Test
  fun tappingGapOpensSheetForNote() {
    val state = FakeDays.state(FakeDays.gapDay)
    compose.setScreen {
      var openRow by remember { mutableStateOf<TraceRow?>(null) }
      TodayScreen(state, noTodayActions.copy(onRow = { openRow = it }))
      openRow?.let { row ->
        TraceSheet(row, null, CandidatesState(), state.day.date, state.zone, onDismiss = { openRow = null }) { _, _ -> }
      }
    }

    // 行の真ん中は添えた一言（押すと一言のシート）なので、行の上の端を押す
    compose.onNodeWithText("記録なし · 2時間25分").performTouchInput { click(Offset(centerX, 4f)) }

    compose.onNodeWithText("10:40〜13:05").assertIsDisplayed()
    compose.onAllNodesWithText("この場所の名前").assertCountEquals(0)
    // 行に添えた一言と、シートの一言の欄の 2 か所に出る
    compose.onAllNodesWithText("電池が切れていた").assertCountEquals(2)
  }

  /** 足どりが記録なしだけの日も、空の日のカードを押せば 1 日まるごとの記録なしのシートを開き、一言を書ける。 */
  @Test
  fun emptyDayCardOpensWholeDayGap() {
    var opened: TraceRow? = null
    val note = Note(3, FakeDays.at(9), null, "家で寝ていた")
    val day = DayState(FakeDays.date, timeline = FakeDays.timeline(emptyList(), notes = listOf(note)), dayNoteLoaded = true)
    compose.setScreen { TodayScreen(FakeDays.state(day), noTodayActions.copy(onRow = { opened = it })) }

    compose.onNodeWithText("この日の位置の記録はありません。").performClick()

    assertTrue(opened?.trace is DayGap)
    assertEquals(listOf(note), opened?.notes)
  }

  /** 添えた一言を押すと、行のシートではなく、その一言だけのシートを開く。行のない日の一言も同じ。 */
  @Test
  fun tappingNoteOpensThatNote() {
    var row: TraceRow? = null
    var note: Note? = null
    compose.setScreen {
      TodayScreen(FakeDays.state(FakeDays.normalDay), noTodayActions.copy(onRow = { row = it }, onNote = { note = it }))
    }

    compose.onNodeWithText("窓ぎわの席で本を読んだ").performClick()

    assertEquals(FakeDays.cafeNote, note)
    assertNull(row)
  }

  /** 行のシートの一言の欄には、その行の始まりを指す一言だけを入れる。ほかの時刻を指す一言は書き換えない。 */
  @Test
  fun traceSheetEditsOnlyItsOwnNote() {
    val other = Note(4, FakeDays.at(5), null, "朝早くの一言")
    val row = TraceRow(FakeDays.home, notes = listOf(other))
    val state = FakeDays.state(FakeDays.normalDay)
    compose.setScreen { TraceSheet(row, null, CandidatesState(), state.day.date, state.zone, onDismiss = {}) { _, _ -> } }

    compose.onNodeWithText("一言").assertIsDisplayed()
    compose.onAllNodesWithText("朝早くの一言").assertCountEquals(0)
  }

  /** 一言のシートは、押した一言を欄に入れて開く。 */
  @Test
  fun noteSheetShowsThatNote() {
    compose.setScreen { NoteSheet(FakeDays.cafeNote, FakeDays.date, FakeDays.zone, onDismiss = {}) {} }

    compose.onNodeWithText("9:05の一言").assertIsDisplayed()
    compose.onNodeWithText("窓ぎわの席で本を読んだ").assertIsDisplayed()
  }
}

/** ノードの上端の位置。並びの順を比べるのに使う。 */
private fun SemanticsNodeInteraction.top() = getUnclippedBoundsInRoot().top
