package net.sudame.nikki.data

import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.core.ActivityEvent
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.FirstVisit
import net.sudame.nikki.core.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    // 自分で記録した知らせは、取り込んだものとして扱わない
    assertTrue(repository.activities(0, 1000).none { it.imported })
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
    repository.saveNote(null, 100, "  朝ごはん  ", writtenMs = 5_000)
    val note = repository.notes(0, 1000).single()
    assertEquals("朝ごはん", note.text)
    assertEquals(100L, note.atMs)
    assertEquals(5_000L, note.writtenMs)

    // 書き換えても、指す時刻と書いた時刻は変わらない
    repository.saveNote(note.id, note.atMs, "昼ごはん", writtenMs = 9_000)
    assertEquals(note.copy(text = "昼ごはん"), repository.notes(0, 1000).single())

    repository.saveNote(note.id, note.atMs, " ")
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
  fun `いちばん古い点は取り込んだ分も含める`() {
    assertNull(repository.firstPointTime())
    repository.addPoint(LocationPoint(500, 35.0, 139.0, 10f))
    repository.replaceImported { it.points(listOf(LocationPoint(200, 35.0, 139.0, 10f))) }
    assertEquals(200L, repository.firstPointTime())
    assertEquals(500L, repository.firstRecordedTime())
  }

  @Test
  fun `前に近くの点があれば来たことがある`() {
    // 架空の地点から北へ 30m と 80m
    repository.addPoint(LocationPoint(100, 35.00027, 139.0, 10f))
    repository.addPoint(LocationPoint(100, 35.00072, 139.0, 10f))
    val probe = FirstVisit.Probe(35.0, 139.0, FirstVisit.NEAR_M, beforeMs = 1000)
    assertTrue(repository.visitedBefore(probe))
    // その点より前までしか見なければ、来たことはない
    assertFalse(repository.visitedBefore(probe.copy(beforeMs = 100)))
    // 遠い点だけなら、来たことはない
    assertFalse(repository.visitedBefore(probe.copy(latitude = 35.0012)))
  }

  @Test
  fun `精度の悪い点では来たことにしない`() {
    repository.addPoint(LocationPoint(100, 35.0, 139.0, 150f))
    assertFalse(repository.visitedBefore(FirstVisit.Probe(35.0, 139.0, FirstVisit.NEAR_M, beforeMs = 1000)))
  }

  @Test
  fun `地名をしまって読む`() {
    assertNull(repository.geocoded("1,2"))
    repository.saveGeocoded("1,2", "東京駅")
    assertEquals("東京駅", repository.geocoded("1,2"))
  }

  @Test
  fun `同じ時刻の知らせは、入れた順に並べる`() {
    // 取り込みを区切って入れると、前の区間の終わりと次の区間の始まりが同じ時刻になる。あとで入れた始まりを効かせる
    repository.replaceImported { sink ->
      sink.activities(listOf(ActivityEvent(100, ActivityKind.IN_TRAIN, imported = true), ActivityEvent(500, ActivityKind.STILL, imported = true)))
      sink.activities(listOf(ActivityEvent(500, ActivityKind.WALKING, imported = true)))
    }
    assertEquals(listOf(ActivityKind.IN_TRAIN, ActivityKind.STILL, ActivityKind.WALKING), repository.activities(0, 1000).map { it.kind })
    // 範囲の頭の知らせの前に、直前の 1 件が付く
    assertEquals(listOf(ActivityKind.IN_TRAIN, ActivityKind.STILL, ActivityKind.WALKING), repository.activities(500, 1000).map { it.kind })
    assertEquals(ActivityKind.WALKING, repository.activities(600, 1000).single().kind)
  }
}
