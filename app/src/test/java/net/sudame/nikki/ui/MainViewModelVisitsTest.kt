package net.sudame.nikki.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.NikkiApp
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** MainViewModel の、場所を訪れた日の一覧。本物の ViewModel と DB を Robolectric の上で動かす。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelVisitsTest {
  private val zone = ZoneId.systemDefault()

  /** 架空のきょうは 4 月の最後の日。いまは 5 月 1 日の 2 時で、4 時区切りではまだ 4 月 30 日。 */
  private val today = LocalDate.of(2030, 4, 30)
  private val nowMs = DayClock.endOf(today, zone) - 2 * 3_600_000L

  private val app = ApplicationProvider.getApplicationContext<NikkiApp>()
  private val viewModel = MainViewModel(app) { nowMs }
  private val visits get() = viewModel.state.value.visits

  private fun at(
    date: LocalDate,
    hour: Int,
  ) = DayClock.startOf(date, zone) + (hour - 4) * 3_600_000L

  /** 架空の場所を足し、4 月 10 日の 9 時から 18 時まで 10 分おきにそこにいた点を入れる。 */
  private fun placeWithVisit(): Long {
    val id = app.repository.addPlace("架空の職場", 35.0, 139.0)
    val day = LocalDate.of(2030, 4, 10)
    for (t in at(day, 9)..at(day, 18) step 10 * 60_000L) app.repository.addPoint(LocationPoint(t, 35.0, 139.0, 10f))
    return id
  }

  private fun open(id: Long) {
    viewModel.openVisits(app.repository.places().single { it.id == id })
  }

  @Test
  fun opensThisMonthByFourOClockDay() {
    val id = placeWithVisit()

    open(id)
    waitUntil { visits?.loading == false }

    assertEquals(YearMonth.of(2030, 4), visits?.month)
    assertEquals(listOf(LocalDate.of(2030, 4, 10)), visits?.visits?.map { it.date })
  }

  @Test
  fun movingMonthKeepsOnlyThatMonth() {
    val id = placeWithVisit()
    open(id)

    viewModel.visitsMonth(YearMonth.of(2030, 3))
    waitUntil { visits?.loading == false }

    assertEquals(YearMonth.of(2030, 3), visits?.month)
    assertEquals(emptyList<LocalDate>(), visits?.visits?.map { it.date })
  }

  @Test
  fun deletingOpenPlaceClosesList() {
    val id = placeWithVisit()
    open(id)
    waitUntil { visits?.loading == false }

    viewModel.deletePlace(app.repository.places().single { it.id == id })
    waitUntil { visits == null }

    assertNull(visits)
  }

  private fun waitUntil(condition: () -> Boolean) {
    repeat(500) {
      shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      Thread.sleep(10)
    }
  }
}
