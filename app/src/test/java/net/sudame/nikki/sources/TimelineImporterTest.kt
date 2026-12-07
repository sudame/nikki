package net.sudame.nikki.sources

import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.OffsetDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TimelineImporterTest {
  private val repository = Repository(Db(ApplicationProvider.getApplicationContext(), name = null))

  // 座標は架空のもの。書き出しの形だけを写している
  private val sample =
    """
    {
      "semanticSegments": [
        {
          "startTime": "2026-01-10T07:00:00.000+09:00",
          "endTime": "2026-01-10T09:00:00.000+09:00",
          "startTimeTimezoneUtcOffsetMinutes": 540,
          "visit": {
            "hierarchyLevel": 0,
            "probability": 0.9,
            "topCandidate": {
              "placeId": "place-home",
              "semanticType": "HOME",
              "probability": 0.9,
              "placeLocation": { "latLng": "35.6800000°, 139.7600000°" }
            }
          }
        },
        {
          "startTime": "2026-01-10T09:00:00.000+09:00",
          "endTime": "2026-01-10T09:30:00.000+09:00",
          "activity": {
            "start": { "latLng": "35.6800000°, 139.7600000°" },
            "end": { "latLng": "35.7000000°, 139.7600000°" },
            "distanceMeters": 2200.5,
            "probability": 0.9,
            "topCandidate": { "type": "IN_TRAIN", "probability": 0.8 }
          }
        },
        {
          "startTime": "2026-01-10T08:00:00.000+09:00",
          "endTime": "2026-01-10T10:00:00.000+09:00",
          "timelinePath": [
            { "point": "35.6900000°, 139.7600000°", "time": "2026-01-10T09:15:00.000+09:00" }
          ]
        },
        {
          "startTime": "2026-01-09T09:00:00.000+09:00",
          "endTime": "2026-01-11T18:00:00.000+09:00",
          "timelineMemory": { "trip": { "distanceFromOriginKms": 300, "destinations": [] } }
        },
        { "startTime": "壊れた区間", "endTime": "x", "visit": { "topCandidate": { "placeLocation": { "latLng": "1°, 2°" } } } }
      ],
      "rawSignals": [ { "position": { "LatLng": "1°, 2°" } } ],
      "userLocationProfile": {
        "frequentPlaces": [
          { "placeId": "a", "placeLocation": "35.6800000°, 139.7600000°", "label": "HOME" },
          { "placeId": "b", "placeLocation": "35.7000000°, 139.7600000°", "label": "WORK" },
          { "placeId": "c", "placeLocation": "35.7100000°, 139.7600000°" }
        ]
      }
    }
    """.trimIndent()

  private fun ms(text: String) = OffsetDateTime.parse(text).toInstant().toEpochMilli()

  @Test
  fun `滞在・移動・経路を点と動きの知らせにして保存する`() {
    val result = TimelineImporter(repository).import(sample.byteInputStream())

    // 壊れた区間と旅行のまとめは飛ばす
    assertEquals(3, result.segments)
    val points = repository.points(0, Long.MAX_VALUE)
    // 滞在 7:00〜9:00 の 13 点、移動の両端の 2 点（9:00 は滞在の終わりと重なる）、経路の 1 点
    assertEquals(13 + 1 + 1, points.size)
    assertEquals(ms("2026-01-10T07:00:00+09:00"), result.fromMs)
    assertEquals(ms("2026-01-10T09:30:00+09:00"), result.toMs)
    val activities = repository.activities(0, Long.MAX_VALUE)
    // 移動のあとに次の区間がないので、移動の終わりに止まっていた知らせを足す
    assertEquals(listOf(ActivityKind.STILL, ActivityKind.IN_TRAIN, ActivityKind.STILL), activities.map { it.kind })
    assertTrue(activities.all { it.imported })
    // 場所 ID のある滞在は、施設の名前を引くために残す
    assertEquals(listOf("place-home"), repository.importedVisits(0, Long.MAX_VALUE).map { it.placeId })
  }

  @Test
  fun `自宅と職場を名前付きの場所に足す`() {
    val result = TimelineImporter(repository).import(sample.byteInputStream())
    assertEquals(listOf("自宅", "職場"), result.addedPlaces)
    assertEquals(setOf("自宅", "職場"), repository.places().map { it.name }.toSet())
  }

  @Test
  fun `近くに名前付きの場所があれば足さない`() {
    repository.addPlace("家", 35.6801, 139.7600)
    val result = TimelineImporter(repository).import(sample.byteInputStream())
    assertEquals(listOf("職場"), result.addedPlaces)
  }

  @Test
  fun `取り込み直すと前に取り込んだ分を入れ替える`() {
    TimelineImporter(repository).import(sample.byteInputStream())
    TimelineImporter(repository).import(sample.byteInputStream())
    assertEquals(15, repository.points(0, Long.MAX_VALUE).size)
    assertEquals(3, repository.activities(0, Long.MAX_VALUE).size)
  }

  @Test
  fun `区間のないファイルを選んでも、前に取り込んだ分は消えない`() {
    TimelineImporter(repository).import(sample.byteInputStream())
    for (other in listOf("{}", """{"timelineObjects": []}""", """{"semanticSegments": [{"startTime": "x"}]}""")) {
      assertThrows(NoSegmentsException::class.java) { TimelineImporter(repository).import(other.byteInputStream()) }
    }
    assertEquals(15, repository.points(0, Long.MAX_VALUE).size)
  }

  @Test
  fun `取り込み直したときは、消した自宅や職場を足し直さない`() {
    TimelineImporter(repository).import(sample.byteInputStream())
    repository.places().first { it.name == "自宅" }.let { repository.deletePlace(it.id) }

    val result = TimelineImporter(repository).import(sample.byteInputStream())
    assertTrue(result.addedPlaces.isEmpty())
    assertEquals(listOf("職場"), repository.places().map { it.name })
  }

  @Test
  fun `自分で記録を始めた時刻より後は取り込まない`() {
    repository.addPoint(LocationPoint(ms("2026-01-10T09:00:00+09:00"), 35.68, 139.76, 10f))
    TimelineImporter(repository).import(sample.byteInputStream())

    val (count, _, to) = repository.importedSummary()
    assertEquals(12, count)
    assertTrue(to!! < ms("2026-01-10T09:00:00+09:00"))
  }
}
