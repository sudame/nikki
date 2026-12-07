package net.sudame.nikki.ui

import android.net.Uri
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.job
import net.sudame.nikki.NikkiApp
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.LocationPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.ZoneId

/** MainViewModel の、日を移ったときの読み込み。本物の ViewModel と DB を Robolectric の上で動かす。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelDayTest {
  private val zone = ZoneId.systemDefault()

  /** 架空のきょう。いまは、その日の終わり（翌日の 4 時）の 10 分前。 */
  private val today = LocalDate.of(2030, 4, 6)
  private val nowMs = DayClock.endOf(today, zone) - 10 * 60_000L

  private val app = ApplicationProvider.getApplicationContext<NikkiApp>()
  private val viewModel = MainViewModel(app) { nowMs }
  private val day get() = viewModel.state.value.day

  /**
   * [daysAgo] 日前の 9 時から 12 時まで、その日だけの架空の場所にいた点を入れ、場所の名前を返す。
   * 本人が名前を付けた場所なので、名前を引きに外へ問い合わせない。
   */
  private fun stayOn(daysAgo: Int): String {
    val date = today.minusDays(daysAgo.toLong())
    val name = "架空の場所 $daysAgo"
    val latitude = 35.0 + daysAgo * 0.01
    app.repository.addPlace(name, latitude, 139.0)
    val start = DayClock.startOf(date, zone) + 5 * 3_600_000L
    for (i in 0..18) app.repository.addPoint(LocationPoint(start + i * 10 * 60_000L, latitude, 139.0, 10f))
    return name
  }

  /** いま出ている日の滞在の名前。 */
  private fun shownStays(state: DayState = day): List<String> =
    state.timeline
      ?.stays
      .orEmpty()
      .mapNotNull { it.place?.name }

  /**
   * 選んだ日を覚えから出していない。覚えから出すと、予定まで読み終えた中身がすぐ出る。
   * 裏の読み込みが先に終わると withContext が待たずに戻り、選んだその場でタイムラインまで読み終えることもあるので、予定をまだ読んでいないことで見分ける。
   */
  private fun assertNotFromCache() = assertTrue(day.timeline == null || day.eventsLoading)

  /** 出ている中身が、見出しの日のものか。 */
  private fun assertConsistent(state: DayState) {
    val timeline = state.timeline ?: return
    assertEquals(DayClock.startOf(state.date, zone), timeline.startMs)
  }

  @Test
  fun rapidPrevPressesShowOnlyTheLastDay() {
    val names = (1..5).associateWith { stayOn(it) }
    viewModel.refresh()
    waitUntil { day.timeline != null }

    // 「‹」を続けて押す。読み終える前に次の日へ移るものも、少し読んでから移るものもある
    for (daysAgo in 1..5) {
      viewModel.selectDate(today.minusDays(daysAgo.toLong()))
      repeat(daysAgo % 3) {
        shadowOf(Looper.getMainLooper()).idle()
        assertConsistent(day)
        Thread.sleep(5)
      }
      assertConsistent(day)
    }

    val last = today.minusDays(5)
    assertEquals(last, day.date)
    repeat(100) {
      shadowOf(Looper.getMainLooper()).idle()
      assertConsistent(day)
      Thread.sleep(10)
    }
    assertEquals(last, day.date)
    assertEquals(listOf(names.getValue(5)), shownStays())
    assertTrue(day.dayNoteLoaded)
    assertTrue(!day.eventsLoading)
  }

  @Test
  fun dayReadOnceShowsAtOnceWhenComingBack() {
    val first = stayOn(1)
    val second = stayOn(2)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.selectDate(today.minusDays(2))
    // 初めて開く日は、読み終えるまで中身がない（画面は前の日を薄く残す）。
    // 裏の読み込みが先に終わると、withContext が待たずに戻り、選んだその場で読み終えていることもある
    assertTrue(day.timeline == null || shownStays() == listOf(second))
    waitUntil { day.timeline != null && !day.eventsLoading }

    // 一度読んだ日は、読み直しを待たずにすぐ出す
    viewModel.selectDate(today.minusDays(1))
    assertEquals(today.minusDays(1), day.date)
    assertNotNull(day.timeline)
    assertEquals(listOf(first), shownStays())

    // 裏で読み直しても、同じ日の中身のまま
    waitUntil { false }
    assertEquals(listOf(first), shownStays())
  }

  @Test
  fun writingForgetsDaysReadBefore() {
    stayOn(1)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.selectDate(today.minusDays(2))
    waitUntil { day.timeline != null }

    // 一言や場所を変えたら、覚えた日の中身はほかの日の分も古くなる
    viewModel.saveDayNote("見本の一言")
    waitUntil { app.repository.dayNote(today.minusDays(2)) == "見本の一言" }
    waitUntil { false }
    viewModel.selectDate(today.minusDays(1))
    assertNotFromCache()
  }

  @Test
  fun choosingCalendarsForgetsDaysReadBefore() {
    stayOn(1)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.selectDate(today.minusDays(2))
    waitUntil { day.timeline != null && !day.eventsLoading }

    // 予定を出すカレンダーを選び直したら、覚えた日の予定は合わなくなる
    viewModel.showCalendar("見本の鍵", shown = false)
    viewModel.selectDate(today.minusDays(1))
    assertNotFromCache()
  }

  @Test
  fun importingForgetsDaysReadBefore() {
    stayOn(1)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.selectDate(today.minusDays(2))
    waitUntil { day.timeline != null && !day.eventsLoading }

    val uri = Uri.parse("content://nikki.test/timeline.json")
    shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream("""{"semanticSegments": []}""".toByteArray()))
    viewModel.importTimeline(uri)
    waitUntil { viewModel.state.value.importing.message != null }
    assertNotNull(viewModel.state.value.importing.message)

    viewModel.selectDate(today.minusDays(1))
    assertNotFromCache()
  }

  @Test
  fun yearsAgoNamingAskedBeforeDayIsReadStillRuns() {
    stayOn(1)
    // 1 年前の同じ日にも、本人が名前を付けた場所にいた
    val past = today.minusDays(1).minusYears(1)
    app.repository.addPlace("架空の公園", 35.5, 139.5)
    val start = DayClock.startOf(past, zone) + 6 * 3_600_000L
    for (i in 0..12) app.repository.addPoint(LocationPoint(start + i * 10 * 60_000L, 35.5, 139.5, 10f))

    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.yearsAgo.isNotEmpty() }
    val glance = day.yearsAgo.single()
    viewModel.selectDate(today.minusDays(2))
    waitUntil { day.timeline != null && !day.eventsLoading }
    viewModel.showCalendar("見本の鍵", shown = false)

    // その日を読み終える前に行が画面に出た。名前引きは読み終えるまで待ち、そのあとで引く
    viewModel.selectDate(today.minusDays(1))
    viewModel.nameYearsAgo(glance)
    assertTrue(glance !in day.yearsAgoNamed)
    waitUntil { glance in day.yearsAgoNamed }
    assertTrue(glance in day.yearsAgoNamed)
  }

  /**
   * 読み込みを途中で止めたまま終わるテストがあるので、残った仕事を取り消し、片付けが済むまでメインのスレッドを回す。
   * 裏の読み込みが次のテストまで走り続けて、そのテストの待ち時間を狂わせないためである。
   */
  @After
  fun cancelLeftovers() {
    val job = viewModel.viewModelScope.coroutineContext.job
    job.cancel()
    repeat(300) {
      shadowOf(Looper.getMainLooper()).idle()
      if (job.isCompleted) return
      Thread.sleep(10)
    }
  }

  /** 1 年前の同じ日に、本人が名前を付けた場所にいた点を入れる。 */
  private fun stayYearAgo(daysAgo: Int) {
    val past = today.minusDays(daysAgo.toLong()).minusYears(1)
    app.repository.addPlace("架空の公園", 35.5, 139.5)
    val start = DayClock.startOf(past, zone) + 6 * 3_600_000L
    for (i in 0..12) app.repository.addPoint(LocationPoint(start + i * 10 * 60_000L, 35.5, 139.5, 10f))
  }

  @Test
  fun yearsAgoNamingIsDroppedWhenPassingThrough() {
    stayOn(1)
    stayYearAgo(1)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.yearsAgo.isNotEmpty() && !day.eventsLoading }
    val glance = day.yearsAgo.single()
    viewModel.selectDate(today.minusDays(2))
    waitUntil { day.timeline != null && !day.eventsLoading }

    // 覚えた日へ戻り、ふり返りの行が出た。名前引きは、その日を読み終えるまで待つ
    viewModel.selectDate(today.minusDays(1))
    viewModel.nameYearsAgo(glance)
    stepUntil(rounds = 2) { false }
    assertTrue(glance !in day.yearsAgoNamed)

    // 読み終える前に、まだ開いていない日へ移る
    viewModel.selectDate(today.minusDays(3))
    waitUntil { day.timeline != null && !day.eventsLoading }
    assertNotNull(day.timeline)
    waitUntil { false }

    // 素通りした日のふり返りは、移った先で名前を引かない
    assertTrue(day.yearsAgoNamed.isEmpty())
  }

  @Test
  fun dayIsNotKeptBeforeRebuiltTimelineArrives() {
    stayOn(1)
    stayYearAgo(1)
    stayOn(2)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.yearsAgo.isNotEmpty() && !day.eventsLoading }
    // ふり返りの行はまだ画面に出ていないので、名前は引いていない
    waitUntil { false }
    val glance = day.yearsAgo.single()
    assertTrue(glance !in day.yearsAgoNamed)
    val place = app.repository.places().single { it.name == "架空の場所 1" }

    // ふり返りの行が出たのと同時に、場所の名前を変えた。組み直したタイムラインが届く前に、ふり返りの名前を引き終える
    viewModel.nameYearsAgo(glance)
    viewModel.renamePlace(place, "架空の場所 新")
    stepUntil { glance in day.yearsAgoNamed }
    assertTrue(glance in day.yearsAgoNamed)
    assertEquals(listOf("架空の場所 1"), shownStays())

    // 届く前に別の日へ移って戻っても、名前を変える前の中身は出ない（その場で読み終えたなら、変えたあとの中身が出る）
    viewModel.selectDate(today.minusDays(2))
    viewModel.selectDate(today.minusDays(1))
    assertTrue(day.timeline == null || shownStays() == listOf("架空の場所 新"))
  }

  @Test
  fun rebuiltDayIsNotKeptBeforeEventsAreRead() {
    stayOn(1)
    stayOn(2)
    viewModel.selectDate(today.minusDays(1))
    waitUntil { day.timeline != null && !day.eventsLoading }
    waitUntil { false }
    val place = app.repository.places().single { it.name == "架空の場所 1" }

    // 場所の名前を変えた。組み直したタイムラインが届いた直後、予定を読み終える前に別の日へ移る
    viewModel.renamePlace(place, "架空の場所 新")
    stepUntil { shownStays() == listOf("架空の場所 新") }
    assertEquals(listOf("架空の場所 新"), shownStays())
    viewModel.selectDate(today.minusDays(2))

    // 予定は選び直す前のものが残っているかもしれないので、戻ったときに覚えから出さない
    viewModel.selectDate(today.minusDays(1))
    assertNotFromCache()
  }

  /**
   * 裏の読み込みが終わるのを待ってから、メインのスレッドにたまった仕事を 1 つずつ回し、[condition] になったらすぐ止める。
   * 待って回すのを 1 回として、[rounds] 回まで繰り返す。
   * 名前引きと組み直しのどちらが先に画面へ届くかを、テストの側で決めるためである。
   */
  private fun stepUntil(
    rounds: Int = 30,
    condition: () -> Boolean,
  ) {
    val looper = shadowOf(Looper.getMainLooper())
    repeat(rounds) {
      Thread.sleep(200)
      while (!condition() && !looper.isIdle) looper.runOneTask()
      if (condition()) return
    }
  }

  private fun waitUntil(condition: () -> Boolean) {
    repeat(300) {
      shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      Thread.sleep(10)
    }
  }
}
