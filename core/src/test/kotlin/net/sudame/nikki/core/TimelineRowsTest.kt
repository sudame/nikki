package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineRowsTest {
  private val dayStart = DayClock.startOf(DAY, TOKYO)
  private val dayEnd = DayClock.endOf(DAY, TOKYO)

  private fun stay(
    from: Long,
    to: Long,
  ) = DayStay(Stay(from, to, 35.68, 139.76, emptyList()), null, 0)

  private fun move(
    from: Long,
    to: Long,
  ) = DayMove(Move(from, to, emptyList()), listOf(Leg(from, to, MoveMode.WALK, emptyList(), 0)), 0)

  private fun gap(
    from: Long,
    to: Long,
  ) = DayGap(Gap(from, to))

  private fun timeline(
    vararg traces: DayTrace,
    photos: List<Photo> = emptyList(),
    notes: List<Note> = emptyList(),
  ) = DayTimeline(DAY, dayStart, dayEnd, 0, List(24) { 0L }, traces.toList(), photos, notes)

  private fun note(
    id: Long,
    atMs: Long,
  ) = Note(id, atMs, null, "一言 $id")

  @Test
  fun `日の始まりと終わりの記録なしは行にしない`() {
    val home = stay(at(7), at(8))
    val walk = move(at(8), at(8, 30))
    val rows = TimelineRows.of(timeline(gap(dayStart, at(7)), home, walk, gap(at(8, 30), dayEnd)), emptyList()).rows
    assertEquals(listOf(home, walk), rows.map { it.trace })
  }

  @Test
  fun `滞在と移動に挟まれた記録なしは、30 分以上なら行にし、短ければ行にしない`() {
    val longGap = gap(at(9), at(11))
    val shortGap = gap(at(12), at(12, 29))
    val traces = listOf(stay(dayStart, at(9)), longGap, stay(at(11), at(12)), shortGap, stay(at(12, 29), dayEnd))
    val shown = TimelineRows.shown(traces)
    assertTrue(longGap in shown)
    assertTrue(shortGap !in shown)
    assertEquals(4, shown.size)
  }

  @Test
  fun `記録なしだけの日は行を作らず、できごとはどこにも添えない`() {
    val photos = listOf(Photo(1, at(9)))
    val notes = listOf(note(1, at(9)))
    val sleep = listOf(SleepMark(at(7), SleepMarkKind.WAKE, 6 * 60 * MINUTE))
    val rows = TimelineRows.of(timeline(gap(dayStart, dayEnd), photos = photos, notes = notes), sleep)
    assertTrue(rows.rows.isEmpty())
    assertEquals(photos, rows.loosePhotos)
    assertEquals(notes, rows.looseNotes)
    assertEquals(sleep, rows.looseMarks)
  }

  @Test
  fun `運動は時刻の重なる行に添え、行のない日はどこにも出さない`() {
    val home = stay(dayStart, at(7))
    val walk = move(at(7), at(8))
    val gym = stay(at(8), dayEnd)
    val yoga = Exercise(ExerciseKind.YOGA, null, at(9), at(10))
    val rows = TimelineRows.of(timeline(home, walk, gym), emptyList(), listOf(yoga)).rows
    assertEquals(listOf(emptyList(), emptyList(), listOf(PlacedExercise(yoga))), rows.map { it.exercises })

    val empty = TimelineRows.of(timeline(gap(dayStart, dayEnd)), emptyList(), listOf(yoga))
    assertTrue(empty.rows.isEmpty())
  }

  @Test
  fun `写真と一言と就寝起床を、時刻を含む行に添える`() {
    val home = stay(dayStart, at(9))
    val walk = move(at(9), at(9, 20))
    val office = stay(at(9, 20), dayEnd)
    val photos = listOf(Photo(1, at(9, 10)), Photo(2, at(11)))
    val notes = listOf(note(1, at(8)))
    val sleep = listOf(SleepMark(at(7), SleepMarkKind.WAKE, 6 * 60 * MINUTE))
    val rows = TimelineRows.of(timeline(home, walk, office, photos = photos, notes = notes), sleep).rows

    assertEquals(listOf(emptyList(), listOf(1L), listOf(2L)), rows.map { row -> row.photos.map { it.id } })
    assertEquals(listOf(listOf(1L), emptyList(), emptyList()), rows.map { row -> row.notes.map { it.id } })
    assertEquals(sleep, rows[0].marksBelow)
    assertEquals(home.startMs, rows[0].startMs)
    assertEquals(home.endMs, rows[0].endMs)
  }

  @Test
  fun `滞在の途中の日の出や起床は、滞在を 2 行に割らずに、その行のすぐ下に時刻の順に並べる`() {
    val home = stay(dayStart, at(9))
    val walk = move(at(9), at(9, 20))
    val office = stay(at(9, 20), dayEnd)
    val wake = SleepMark(at(7), SleepMarkKind.WAKE, 6 * 60 * MINUTE)
    val sunrise = SunMark(at(6, 30), SunMarkKind.SUNRISE)
    val sunset = SunMark(at(16, 30), SunMarkKind.SUNSET)
    val rain = RainMark(at(9, 10), RainMarkKind.START)
    val rows = TimelineRows.of(timeline(home, walk, office), listOf(wake, sunset, rain, sunrise)).rows

    assertEquals(listOf(home, walk, office), rows.map { it.trace })
    assertEquals(listOf(listOf(sunrise, wake), listOf(rain), listOf(sunset)), rows.map { it.marksBelow })
    assertTrue(rows.all { it.marksAbove.isEmpty() })
  }

  @Test
  fun `乗り換えのある移動の途中の点は、その時刻以前に始まる最後の区切りの後に並べる`() {
    val home = stay(dayStart, at(12, 50))
    val legs =
      listOf(
        Leg(at(12, 50), at(13, 3), MoveMode.WALK, emptyList(), 0),
        Leg(at(13, 3), at(13, 10), MoveMode.TRAIN, emptyList(), 0),
        Leg(at(13, 10), at(13, 30), MoveMode.WALK, emptyList(), 0),
      )
    val trip = DayMove(Move(at(12, 50), at(13, 30), emptyList()), legs, 0)
    val office = stay(at(13, 30), dayEnd)
    val rain = RainMark(at(13), RainMarkKind.START)
    // 境目ちょうどのものは、その時刻に始まる区切りの後に置く
    val sunset = SunMark(at(13, 3), SunMarkKind.SUNSET)
    val last = SunMark(at(13, 10), SunMarkKind.SUNSET)
    val stop = RainMark(at(13, 20), RainMarkKind.STOP)
    val rows = TimelineRows.of(timeline(home, trip, office), listOf(stop, last, sunset, rain)).rows

    assertEquals(listOf(listOf(rain), listOf(sunset)), rows[1].marksBetweenLegs)
    assertEquals(listOf(last, stop), rows[1].marksBelow)
    // 乗り換えのない移動と滞在では、区切りの間に分けない
    val walk = move(at(12, 50), at(13, 30))
    val single = TimelineRows.of(timeline(home, walk, office), listOf(rain)).rows
    assertTrue(single.all { it.marksBetweenLegs.isEmpty() })
    assertEquals(listOf(rain), single[1].marksBelow)
  }

  @Test
  fun `境目ちょうどの点は、その時刻に始まる行の下に並べる`() {
    val home = stay(dayStart, at(9))
    val walk = move(at(9), at(10))
    val office = stay(at(10), dayEnd)
    val sunrise = SunMark(at(9), SunMarkKind.SUNRISE)
    val sunset = SunMark(at(10), SunMarkKind.SUNSET)
    val rows = TimelineRows.of(timeline(home, walk, office), listOf(sunrise, sunset)).rows
    assertEquals(listOf(emptyList(), listOf(sunrise), listOf(sunset)), rows.map { it.marksBelow })
  }

  @Test
  fun `行にしなかった記録なしの点は、時刻の順が崩れない側に置く`() {
    val home = stay(at(7), at(8))
    val walk = move(at(8), at(8, 30))
    val office = stay(at(8, 50), at(18))
    // 日の頭の記録の前は最初の行の上、行と行の間の短い記録なしは前の行の下、日の終わりの記録の後は最後の行の下
    val sunrise = SunMark(at(5, 30), SunMarkKind.SUNRISE)
    val wake = SleepMark(at(6, 50), SleepMarkKind.WAKE, null)
    val rain = RainMark(at(8, 40), RainMarkKind.STOP)
    val bed = SleepMark(at(23), SleepMarkKind.BED)
    val traces = listOf(gap(dayStart, at(7)), home, walk, gap(at(8, 30), at(8, 50)), office, gap(at(18), dayEnd))
    val rows = TimelineRows.of(timeline(*traces.toTypedArray()), listOf(bed, rain, wake, sunrise)).rows

    assertEquals(listOf(home, walk, office), rows.map { it.trace })
    assertEquals(listOf(listOf(sunrise, wake), emptyList(), emptyList()), rows.map { it.marksAbove })
    assertEquals(listOf(emptyList(), listOf(rain), listOf(bed)), rows.map { it.marksBelow })
  }

  @Test
  fun `行にした記録なしの間の点は、記録なしの行の下に並べる`() {
    val lost = gap(at(9), at(12))
    val sunset = SunMark(at(10), SunMarkKind.SUNSET)
    val rows = TimelineRows.of(timeline(stay(dayStart, at(9)), lost, stay(at(12), dayEnd)), listOf(sunset)).rows
    assertEquals(listOf(emptyList(), listOf(sunset), emptyList()), rows.map { it.marksBelow })
  }

  @Test
  fun `境目ちょうどのできごとは、その時刻に始まる行に添える`() {
    val rows = listOf(stay(dayStart, at(9)), move(at(9), at(10)), stay(at(10), dayEnd))
    val placed = TimelineRows.attach(rows, listOf(Photo(1, at(9)), Photo(2, at(10))))
    assertEquals(listOf(emptyList(), listOf(1L), listOf(2L)), placed.map { list -> list.map { it.id } })
  }

  @Test
  fun `行にしなかった記録なしのできごとは、時刻のいちばん近い行に添える`() {
    val home = stay(at(7), at(8))
    val walk = move(at(8), at(8, 30))
    val photos = listOf(Photo(1, at(5)), Photo(2, at(20)))
    val rows = TimelineRows.of(timeline(gap(dayStart, at(7)), home, walk, gap(at(8, 30), dayEnd), photos = photos), emptyList()).rows
    assertEquals(listOf(listOf(1L), listOf(2L)), rows.map { row -> row.photos.map { it.id } })
  }

  @Test
  fun `行にした記録なしの間のできごとは、記録なしの行に添える`() {
    val lost = gap(at(9), at(12))
    val notes = listOf(note(1, at(10)))
    val rows = TimelineRows.of(timeline(stay(dayStart, at(9)), lost, stay(at(12), dayEnd), notes = notes), emptyList()).rows
    assertEquals(listOf(emptyList(), listOf(1L), emptyList()), rows.map { row -> row.notes.map { it.id } })
  }

  @Test
  fun `一言は指す時刻で添えるので、区切り方が変わっても指す時刻を含む足どりに付いていく`() {
    // 滞在のシートで 10 時の滞在の始まりに書いた一言。あとで判定が変わり、その時刻が移動の途中になった
    val written = note(1, at(10))
    val before = TimelineRows.of(timeline(stay(dayStart, at(10)), stay(at(10), dayEnd), notes = listOf(written)), emptyList()).rows
    val after =
      TimelineRows.of(timeline(stay(dayStart, at(9, 50)), move(at(9, 50), at(10, 30)), stay(at(10, 30), dayEnd), notes = listOf(written)), emptyList()).rows

    assertEquals(listOf(emptyList(), listOf(1L)), before.map { row -> row.notes.map { it.id } })
    assertEquals(listOf(emptyList(), listOf(1L), emptyList()), after.map { row -> row.notes.map { it.id } })
  }

  @Test
  fun `足どりが 1 日をすき間なく埋めていなければ、タイムラインを作れない`() {
    assertThrows(IllegalArgumentException::class.java) { timeline() }
    assertThrows(IllegalArgumentException::class.java) { timeline(stay(at(5), dayEnd)) }
    assertThrows(IllegalArgumentException::class.java) { timeline(stay(dayStart, at(9)), stay(at(10), dayEnd)) }
    assertThrows(IllegalArgumentException::class.java) { timeline(stay(dayStart, at(10)), stay(at(9), dayEnd)) }
    assertThrows(IllegalArgumentException::class.java) { timeline(stay(dayStart, dayStart), stay(dayStart, dayEnd)) }
  }

  @Test
  fun `行のシートで書き換える一言は、その行の始まりを指す一言だけ`() {
    // 日の始まりの隠れた記録なしを指す一言は最初の行に添うが、その行を指す一言ではない
    val home = stay(at(7), at(8))
    val early = note(1, at(5))
    val own = note(2, at(7))
    val rows = TimelineRows.of(timeline(gap(dayStart, at(7)), home, gap(at(8), dayEnd), notes = listOf(early, own)), emptyList()).rows
    assertEquals(listOf(early, own), rows.single().notes)
    assertEquals(own, rows.single().ownNote)

    val onlyEarly = TimelineRows.of(timeline(gap(dayStart, at(7)), home, gap(at(8), dayEnd), notes = listOf(early)), emptyList()).rows
    assertEquals(null, onlyEarly.single().ownNote)
  }
}
