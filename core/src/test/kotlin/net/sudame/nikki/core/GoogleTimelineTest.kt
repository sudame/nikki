package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleTimelineTest {
  private val home = 35.68 to 139.76
  private val office = 35.70 to 139.76

  @Test
  fun `度の記号つきの緯度経度を読む`() {
    assertEquals(35.1234567 to 139.7654321, GoogleTimeline.parseLatLng("35.1234567°, 139.7654321°"))
    assertEquals(-33.5 to -70.25, GoogleTimeline.parseLatLng("-33.5°, -70.25°"))
    assertNull(GoogleTimeline.parseLatLng("どこか"))
  }

  @Test
  fun `時差つきの時刻を読む`() {
    assertEquals(at(9, 5), GoogleTimeline.parseTime("2026-12-06T09:05:00.000+09:00"))
  }

  @Test
  fun `移動の手段を動きの種類に読み替える`() {
    assertEquals(ActivityKind.WALKING, GoogleTimeline.activityKind("WALKING"))
    assertEquals(ActivityKind.RUNNING, GoogleTimeline.activityKind("RUNNING"))
    assertEquals(ActivityKind.ON_BICYCLE, GoogleTimeline.activityKind("CYCLING"))
    assertEquals(ActivityKind.IN_TRAIN, GoogleTimeline.activityKind("IN_TRAIN"))
    assertEquals(ActivityKind.IN_TRAIN, GoogleTimeline.activityKind("IN_SUBWAY"))
    assertEquals(ActivityKind.IN_TRAIN, GoogleTimeline.activityKind("IN_TRAM"))
    assertEquals(ActivityKind.IN_BUS, GoogleTimeline.activityKind("IN_BUS"))
    assertEquals(ActivityKind.IN_CAR, GoogleTimeline.activityKind("IN_PASSENGER_VEHICLE"))
    assertEquals(ActivityKind.IN_VEHICLE, GoogleTimeline.activityKind("IN_VEHICLE"))
    assertEquals(ActivityKind.IN_VEHICLE, GoogleTimeline.activityKind("FLYING"))
    assertNull(GoogleTimeline.activityKind(null))
    assertNull(GoogleTimeline.activityKind("UNKNOWN_ACTIVITY_TYPE"))
  }

  @Test
  fun `滞在は 10 分おきの点と、止まった知らせになる`() {
    val records = GoogleTimeline.convert(listOf(TimelineSegment.Visit(at(9), at(9, 25), home.first, home.second, "HOME")))
    assertEquals(listOf(at(9), at(9, 10), at(9, 20), at(9, 25)), records.points.map { it.timeMs })
    assertEquals(listOf(ActivityEvent(at(9), ActivityKind.STILL, imported = true)), records.activities)
  }

  @Test
  fun `移動は両端の点と、手段の知らせと、終わりの知らせになる`() {
    val records = GoogleTimeline.convert(listOf(TimelineSegment.Activity(at(9), at(9, 20), home, office, "IN_TRAIN")))
    assertEquals(listOf(at(9), at(9, 20)), records.points.map { it.timeMs })
    assertEquals(
      listOf(ActivityEvent(at(9), ActivityKind.IN_TRAIN, imported = true), ActivityEvent(at(9, 20), ActivityKind.STILL, imported = true)),
      records.activities,
    )
  }

  @Test
  fun `手段の分からない移動は、手段の分からない動きの知らせになる`() {
    val records = GoogleTimeline.convert(listOf(TimelineSegment.Activity(at(9), at(9, 20), home, office, null)))
    assertEquals(listOf(ActivityKind.MOVING, ActivityKind.STILL), records.activities.map { it.kind })
  }

  @Test
  fun `経路は点になり、同じ時刻と場所の点は 1 つにする`() {
    val path = TimelineSegment.Path(listOf(at(9, 5) to home, at(9, 15) to office, at(9, 15) to office))
    assertEquals(listOf(at(9, 5), at(9, 15)), GoogleTimeline.convert(listOf(path)).points.map { it.timeMs })
  }

  @Test
  fun `自分で記録を始めた時刻より後は取り込まない`() {
    val segments =
      listOf(
        TimelineSegment.Visit(at(9), at(9, 20), home.first, home.second, null),
        TimelineSegment.Activity(at(9, 20), at(9, 40), home, office, "WALKING"),
      )
    val records = GoogleTimeline.convert(segments, beforeMs = at(9, 20))
    assertEquals(listOf(at(9), at(9, 10)), records.points.map { it.timeMs })
    assertEquals(listOf(ActivityKind.STILL), records.activities.map { it.kind })
  }

  @Test
  fun `記録を始めた時刻をまたぐ区間は、その時刻より前の分だけを残す`() {
    val segments =
      listOf(
        TimelineSegment.Visit(at(9), at(9, 30), home.first, home.second, null),
        TimelineSegment.Activity(at(9, 10), at(9, 40), home, office, "WALKING"),
      )
    val records = GoogleTimeline.convert(segments, beforeMs = at(9, 15))
    assertEquals(listOf(at(9), at(9, 10)), records.points.map { it.timeMs })
    // 移動の始まりの知らせは残り、記録を始めた時刻で閉じる。始まったあとのことは、nikki 自身の記録が引き継ぐ
    assertEquals(listOf(ActivityKind.STILL, ActivityKind.WALKING, ActivityKind.STILL), records.activities.map { it.kind })
    assertEquals(at(9, 15), records.activities.last().timeMs)
  }

  @Test
  fun `取り込んだ記録から、滞在と移動のタイムラインが組み立てられる`() {
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9), home.first, home.second, "HOME"),
        TimelineSegment.Activity(at(9), at(9, 30), home, office, "IN_TRAIN"),
        TimelineSegment.Visit(at(9, 30), at(12), office.first, office.second, "WORK"),
      )
    val records = GoogleTimeline.convert(segments)
    val timeline = Timeline.build(DAY, TOKYO, DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), records.activities))

    val recorded = timeline.traces.filter { it !is DayGap }
    assertEquals(listOf(DayStay::class, DayMove::class, DayStay::class), recorded.map { it::class })
    assertEquals(MoveMode.TRAIN, timeline.moves.single().mode)
    assertEquals(at(9), recorded[0].endMs)
    assertEquals(at(9, 30), recorded[2].startMs)
  }

  @Test
  fun `自宅と職場だけに名前を付ける`() {
    val places =
      listOf(
        FrequentPlace("HOME", 35.0, 139.0),
        FrequentPlace("WORK", 35.1, 139.1),
        FrequentPlace(null, 35.2, 139.2),
      )
    assertEquals(listOf(Triple("自宅", 35.0, 139.0), Triple("職場", 35.1, 139.1)), GoogleTimeline.namedPlaces(places))
  }

  @Test
  fun `経路の点のない長い乗り物の移動は、記録なしにせず移動のまま残す`() {
    // 9:00 から 10:30 まで電車で 50km。書き出しに経路の点がなく、両端の点しかない
    val far = 35.68 + 50_000 / 111_320.0 to 139.76
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9), home.first, home.second, "HOME"),
        TimelineSegment.Activity(at(9), at(10, 30), home, far, "IN_TRAIN"),
        TimelineSegment.Visit(at(10, 30), at(12), far.first, far.second, null),
      )
    val records = GoogleTimeline.convert(segments)
    val timeline = Timeline.build(DAY, TOKYO, DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), records.activities))

    val recorded = timeline.traces.filter { it !is DayGap }
    assertEquals(listOf(DayStay::class, DayMove::class, DayStay::class), recorded.map { it::class })
    assertEquals(MoveMode.TRAIN, timeline.moves.single().mode)
    assertEquals(50_000.0, timeline.moves.single().distanceM, 500.0)
    assertEquals(90 * MINUTE, DayDigests.of(timeline).trainMs)
  }

  @Test
  fun `手段の分からない取り込んだ移動も、経路の点がなくても移動のまま残す`() {
    val far = 35.68 + 30_000 / 111_320.0 to 139.76
    val segments =
      listOf(
        TimelineSegment.Visit(at(8), at(9), home.first, home.second, "HOME"),
        TimelineSegment.Activity(at(9), at(10, 30), home, far, "UNKNOWN_ACTIVITY_TYPE"),
        TimelineSegment.Visit(at(10, 30), at(12), far.first, far.second, null),
      )
    val records = GoogleTimeline.convert(segments)
    val timeline = Timeline.build(DAY, TOKYO, DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), records.activities))

    assertEquals(listOf(DayStay::class, DayMove::class, DayStay::class), timeline.traces.filter { it !is DayGap }.map { it::class })
    assertEquals(30_000.0, timeline.moves.single().distanceM, 300.0)
  }

  @Test
  fun `取り込んだ移動の終わりに次の区間がなければ、終わりの知らせを足し、知らせはどれも取り込んだものとする`() {
    val segments =
      listOf(
        TimelineSegment.Visit(at(7), at(9), home.first, home.second, "HOME"),
        TimelineSegment.Activity(at(9), at(9, 30), home, office, "IN_TRAIN"),
        TimelineSegment.Visit(at(12), at(13), office.first, office.second, "WORK"),
      )
    val activities = GoogleTimeline.convert(segments).activities
    assertEquals(
      listOf(at(7) to ActivityKind.STILL, at(9) to ActivityKind.IN_TRAIN, at(9, 30) to ActivityKind.STILL, at(12) to ActivityKind.STILL),
      activities.map { it.timeMs to it.kind },
    )
    assertTrue(activities.all { it.imported })
  }

  private fun kindsOf(records: ImportedRecords) = records.activities.map { it.timeMs to it.kind }

  @Test
  fun `自分で記録を始めた時刻をまたぐ移動は、その時刻で閉じる`() {
    val segments = listOf(TimelineSegment.Activity(at(9), at(10), home, office, "IN_TRAIN"))
    val records = GoogleTimeline.convert(segments, beforeMs = at(9, 30))
    assertEquals(listOf(at(9) to ActivityKind.IN_TRAIN, at(9, 30) to ActivityKind.STILL), kindsOf(records))
  }

  @Test
  fun `長さのない移動の区間も閉じる`() {
    val segments =
      listOf(
        TimelineSegment.Activity(at(9), at(9), home, home, "WALKING"),
        TimelineSegment.Visit(at(12), at(13), office.first, office.second, null),
      )
    val records = GoogleTimeline.convert(segments)
    assertEquals(listOf(at(9) to ActivityKind.WALKING, at(9) to ActivityKind.STILL, at(12) to ActivityKind.STILL), kindsOf(records))
  }

  @Test
  fun `区間の終わりが次の区間の始まりより後にずれていたら、次の区間を優先して終わりを捨てる`() {
    val segments =
      listOf(
        TimelineSegment.Activity(at(9), at(9, 31), home, office, "WALKING"),
        TimelineSegment.Activity(at(9, 30), at(11), office, home, "IN_TRAIN"),
        TimelineSegment.Visit(at(11), at(12), home.first, home.second, null),
      )
    val records = GoogleTimeline.convert(segments)
    assertEquals(
      listOf(at(9) to ActivityKind.WALKING, at(9, 30) to ActivityKind.IN_TRAIN, at(11) to ActivityKind.STILL),
      kindsOf(records),
    )
  }

  /** 移動の区間が次の区間の始まりより 1 分あとまで続き、間に経路の点が挟まる。 */
  private val overlapping =
    listOf(
      TimelineSegment.Visit(at(7), at(9), home.first, home.second, "HOME"),
      TimelineSegment.Activity(at(9), at(9, 31), home, office, "WALKING"),
      TimelineSegment.Path(listOf(at(9, 10) to home, at(9, 20) to office)),
      TimelineSegment.Activity(at(9, 30), at(11), office, home, "IN_TRAIN"),
      TimelineSegment.Visit(at(11), at(12), home.first, home.second, null),
    )

  /** 次の区切りの最初の区間が、前の区切りの最後の移動と同じ時刻に始まり、重なる区間がその後ろにある。 */
  private val sameStart =
    listOf(
      TimelineSegment.Activity(at(9), at(9, 40), home, office, "WALKING"),
      TimelineSegment.Visit(at(9), at(9, 30), office.first, office.second, null),
      TimelineSegment.Activity(at(9, 30), at(10), office, home, "IN_TRAIN"),
      TimelineSegment.Visit(at(10), at(11), home.first, home.second, null),
    )

  /** 区間が始まりの順に並んでいない。 */
  private val unordered =
    listOf(
      TimelineSegment.Activity(at(9, 30), at(10), office, home, "IN_TRAIN"),
      TimelineSegment.Path(listOf(at(9, 10) to home)),
      TimelineSegment.Activity(at(9), at(9, 40), home, office, "WALKING"),
      TimelineSegment.Activity(at(9, 20), at(9, 20), home, home, null),
      TimelineSegment.Visit(at(10), at(11), home.first, home.second, null),
    )

  private fun sorted(events: List<ActivityEvent>) = events.sortedWith(compareBy({ it.timeMs }, { it.kind }))

  @Test
  fun `区切りをまたいで重なる移動も、前後の区切りの始まりを渡せば、まとめて変換したのと同じ知らせになる`() {
    for ((name, segments) in listOf("重なり" to overlapping, "同じ時刻の始まり" to sameStart, "順不同" to unordered)) {
      val whole = sorted(GoogleTimeline.convert(segments).activities)
      for (cut in 1 until segments.size) {
        val head = segments.subList(0, cut)
        val tail = segments.subList(cut, segments.size)
        val split =
          GoogleTimeline.convert(head, otherStartsMs = GoogleTimeline.startsMs(tail)).activities +
            GoogleTimeline.convert(tail, otherStartsMs = GoogleTimeline.startsMs(head)).activities
        assertEquals("$name を $cut 件目で区切ったとき", whole, sorted(split))
      }
    }
  }

  @Test
  fun `ほかの区切りの始まりを渡さなければ、区切りの最後の移動は終わりで閉じる`() {
    val head = overlapping.subList(0, 3)
    assertEquals(at(9, 31) to ActivityKind.STILL, kindsOf(GoogleTimeline.convert(head)).last())
    assertEquals(at(9) to ActivityKind.WALKING, kindsOf(GoogleTimeline.convert(head, otherStartsMs = listOf(at(9, 30)))).last())
  }

  @Test
  fun `記録を始めた時刻ちょうどに次の区間が始まっても、記録を始めた時刻で閉じる`() {
    // 次の区間は記録を始めた時刻から後なので取り込まない。前の移動は、記録を始めた時刻で閉じる
    val moving = listOf(TimelineSegment.Activity(at(8), at(10), home, office, "IN_TRAIN"))
    val expected = listOf(at(8) to ActivityKind.IN_TRAIN, at(9, 30) to ActivityKind.STILL)
    assertEquals(expected, kindsOf(GoogleTimeline.convert(moving, beforeMs = at(9, 30), otherStartsMs = listOf(at(9, 30)))))
    val within = moving + TimelineSegment.Visit(at(9, 30), at(11), office.first, office.second, null)
    assertEquals(expected, kindsOf(GoogleTimeline.convert(within, beforeMs = at(9, 30))))
  }

  @Test
  fun `区切りの始まりは、経路を飛ばして滞在か移動から取る`() {
    assertEquals(listOf(at(9, 30), at(11)), GoogleTimeline.startsMs(overlapping.subList(2, overlapping.size)))
    assertEquals(emptyList<Long>(), GoogleTimeline.startsMs(listOf(overlapping[2])))
  }
}
