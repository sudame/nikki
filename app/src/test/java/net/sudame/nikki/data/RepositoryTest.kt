package net.sudame.nikki.data

import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.core.ActivityEvent
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RepositoryTest {
  // 名前を null にすると、メモリ上だけの DB になる
  private val repository = Repository(Db(ApplicationProvider.getApplicationContext(), name = null))

  @Test
  fun `範囲の点を時刻順に読む`() {
    repository.addPoint(LocationPoint(300, 35.0, 139.0, 10f))
    repository.addPoint(LocationPoint(100, 35.1, 139.1, 20f))
    repository.addPoint(LocationPoint(900, 35.2, 139.2, 5f))

    assertEquals(listOf(100L, 300L), repository.points(0, 500).map { it.timeMs })
    assertEquals(900L, repository.lastPoint()?.timeMs)
  }

  @Test
  fun `動きの知らせは範囲の直前の 1 件も読む`() {
    repository.addActivity(ActivityEvent(100, ActivityKind.STILL))
    repository.addActivity(ActivityEvent(200, ActivityKind.WALKING))
    repository.addActivity(ActivityEvent(600, ActivityKind.IN_VEHICLE))

    assertEquals(listOf(ActivityKind.WALKING, ActivityKind.IN_VEHICLE), repository.activities(300, 1000).map { it.kind })
  }

  @Test
  fun `場所を足して名前を変えて消す`() {
    val id = repository.addPlace("自宅", 35.0, 139.0)
    val place = repository.places().single()
    assertEquals(id, place.id)

    repository.updatePlace(place.copy(name = "家"))
    assertEquals("家", repository.places().single().name)

    repository.deletePlace(id)
    assertEquals(0, repository.places().size)
  }

  @Test
  fun `一言は書き換えられ、空にすると消える`() {
    repository.saveNote(null, 100, "  朝ごはん  ")
    val note = repository.notes(0, 1000).single()
    assertEquals("朝ごはん", note.text)

    repository.saveNote(note.id, note.timeMs, "昼ごはん")
    assertEquals("昼ごはん", repository.notes(0, 1000).single().text)

    repository.saveNote(note.id, note.timeMs, " ")
    assertEquals(0, repository.notes(0, 1000).size)
  }

  @Test
  fun `空の一言は新しく書かない`() {
    repository.saveNote(null, 100, "")
    assertEquals(0, repository.notes(0, 1000).size)
  }

  @Test
  fun `1 日の一言は日付ごとに 1 つ`() {
    val date = LocalDate.of(2026, 12, 6)
    repository.saveDayNote(date, "いい日")
    repository.saveDayNote(date, "とてもいい日")
    assertEquals("とてもいい日", repository.dayNote(date))
    assertEquals(setOf(date), repository.dayNoteDates(date.minusDays(1), date.plusDays(1)))

    repository.saveDayNote(date, "")
    assertEquals("", repository.dayNote(date))
  }

  @Test
  fun `地名をしまって読む`() {
    assertNull(repository.geocoded("1,2"))
    repository.saveGeocoded("1,2", "東京駅")
    assertEquals("東京駅", repository.geocoded("1,2"))
  }
}
