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

  /**
   * 1 分ずつの滞在を 199 件並べ、200 件目（最初の区切りの最後）の徒歩を、次の電車の始まりより 1 分あとまで続けた書き出しを取り込む。
   * 徒歩と電車の間には、経路だけの区間を [paths] 件はさむ。[sameStart] なら、経路の前に徒歩と同じ時刻に始まる滞在を置く。
   * 3:19 からの知らせを返す。
   */
  private fun importOverlapping(
    paths: Int,
    sameStart: Boolean = false,
  ): List<Pair<Long, ActivityKind>> {
    fun time(minute: Int) = "2026-01-10T%02d:%02d:00.000+09:00".format(minute / 60, minute % 60)
    val spot = """{ "latLng": "35.6800000°, 139.7600000°" }"""
    val latLng = "35.6800000°, 139.7600000°"

    fun activity(
      from: Int,
      to: Int,
      type: String,
    ) = """{ "startTime": "${time(from)}", "endTime": "${time(to)}", "activity": { "start": $spot, "end": $spot, "topCandidate": { "type": "$type" } } }"""

    fun visit(minute: Int) = """{ "startTime": "${time(minute)}", "endTime": "${time(minute + 1)}", "visit": { "topCandidate": { "placeLocation": $spot } } }"""

    fun path(minute: Int) =
      """{ "startTime": "${time(minute)}", "endTime": "${time(minute + 1)}", "timelinePath": [ { "point": "$latLng", "time": "${time(minute)}" } ] }"""
    val sameTime =
      if (sameStart) {
        listOf("""{ "startTime": "${time(199)}", "endTime": "${time(210)}", "visit": { "topCandidate": { "placeLocation": $spot } } }""")
      } else {
        emptyList()
      }
    val segments = (0 until 199).map(::visit) + activity(199, 211, "WALKING") + sameTime + List(paths) { path(200) } + activity(210, 240, "IN_TRAIN")
    val json = """{ "semanticSegments": [ ${segments.joinToString(",")} ] }"""

    val result = TimelineImporter(repository).import(json.byteInputStream())

    assertEquals(201 + paths + sameTime.size, result.segments)
    return repository.activities(ms("2026-01-10T03:19:00+09:00"), Long.MAX_VALUE).drop(1).map { it.timeMs to it.kind }
  }

  private val notClosedEarly =
    listOf(
      ms("2026-01-10T03:19:00+09:00") to ActivityKind.WALKING,
      ms("2026-01-10T03:30:00+09:00") to ActivityKind.IN_TRAIN,
      ms("2026-01-10T04:00:00+09:00") to ActivityKind.STILL,
    )

  @Test
  fun `読む区切りをまたいで重なる移動でも、次の区間の途中に止まっていた知らせを入れない`() {
    assertEquals(notClosedEarly, importOverlapping(paths = 0))
  }

  @Test
  fun `間に経路だけの区切りがあっても、その次の区切りの始まりまで待って閉じるかを決める`() {
    assertEquals(notClosedEarly, importOverlapping(paths = 200))
  }

  @Test
  fun `次の区切りの最初の区間が前の移動と同じ時刻に始まっても、その後ろの重なった区間を見落とさない`() {
    val expected = listOf(notClosedEarly[0], ms("2026-01-10T03:19:00+09:00") to ActivityKind.STILL) + notClosedEarly.drop(1)
    assertEquals(expected, importOverlapping(paths = 0, sameStart = true))
  }

  @Test
  fun `次の区切りの始まりがどれも前の移動の始まり以前なら、その次の区切りまで待って閉じるかを決める`() {
    // 2 つ目の区切りは、徒歩と同じ時刻に始まる滞在 1 件と、経路 199 件。電車は 3 つ目の区切りで始まる
    val expected = listOf(notClosedEarly[0], ms("2026-01-10T03:19:00+09:00") to ActivityKind.STILL) + notClosedEarly.drop(1)
    assertEquals(expected, importOverlapping(paths = 199, sameStart = true))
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
