package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExercisesTest {
  private fun stay(
    from: Long,
    to: Long,
  ) = DayStay(Stay(from, to, 35.68, 139.76, emptyList()), place = null, steps = 0)

  private fun move(
    from: Long,
    to: Long,
    mode: MoveMode = MoveMode.WALK,
  ) = DayMove(Move(from, to, emptyList()), listOf(Leg(from, to, mode, emptyList(), 0)), steps = 0)

  /** 区切りを [legs]（始まり・終わり・手段）でつないだ移動。 */
  private fun trip(vararg legs: Triple<Long, Long, MoveMode>) =
    DayMove(
      Move(legs.first().first, legs.last().second, emptyList()),
      legs.map { (from, to, mode) -> Leg(from, to, mode, emptyList(), 0) },
      steps = 0,
    )

  private fun gap(
    from: Long,
    to: Long,
  ) = DayGap(Gap(from, to))

  private fun run(
    from: Long,
    to: Long,
    title: String? = null,
  ) = Exercise(ExerciseKind.RUNNING, title, from, to)

  private fun forDay(exercises: List<Exercise>) = Exercises.forDay(DAY, TOKYO, exercises)

  private fun covered(
    exercise: Exercise,
    vararg traces: DayTrace,
    date: java.time.LocalDate = DAY,
  ) = Exercises.covered(exercise, traces.toList(), DayClock.startOf(date, TOKYO), DayClock.endOf(date, TOKYO))

  /** [traces] を日の行として、運動を添えたときの書き方。 */
  private fun line(
    exercise: Exercise,
    vararg traces: DayTrace,
  ) = Exercises.line(PlacedExercise(exercise, covered(exercise, *traces)), DAY, TOKYO)?.text

  private fun attach(
    rows: List<DayTrace>,
    exercises: List<Exercise>,
  ) = Exercises.attach(rows, exercises, DayClock.startOf(DAY, TOKYO), DayClock.endOf(DAY, TOKYO))

  @Test
  fun `4時をまたぐ運動はどちらの日にも出す`() {
    val night = run(at(3, 30, DAY.plusDays(1)), at(4, 30, DAY.plusDays(1)))
    assertEquals(listOf(night), Exercises.forDay(DAY, TOKYO, listOf(night)))
    assertEquals(listOf(night), Exercises.forDay(DAY.plusDays(1), TOKYO, listOf(night)))
  }

  @Test
  fun `日の窓にかからない運動と長さのない運動は出さない`() {
    assertEquals(emptyList<Exercise>(), forDay(listOf(run(at(2), at(3)), run(at(3), at(4)), run(at(10), at(10)), run(at(11), at(10)))))
  }

  @Test
  fun `時刻の順に並べる`() {
    val late = run(at(18), at(18, 30))
    val early = run(at(7), at(7, 30))
    assertEquals(listOf(early, late), forDay(listOf(late, early)))
  }

  @Test
  fun `同じ種類で大きく重なる運動は 1 つにまとめ、両方を覆う時間にする`() {
    val watch = run(at(7), at(7, 40))
    val phone = run(at(7, 0) + 8_000, at(7, 40) + 5_000, title = "朝の一周")
    assertEquals(listOf(run(at(7), at(7, 40) + 5_000, "朝の一周")), forDay(listOf(watch, phone)))
  }

  @Test
  fun `元の種類が違えば、丸めた種類が同じでもまとめない`() {
    val tennis = Exercise(ExerciseKind.OTHER, null, at(10), at(11), type = 1)
    val dance = Exercise(ExerciseKind.OTHER, null, at(10), at(11), type = 2)
    assertEquals(listOf(tennis, dance), forDay(listOf(tennis, dance)))
  }

  @Test
  fun `一覧にある種類なら、元の種類が違ってもまとめる`() {
    val watch = Exercise(ExerciseKind.STRENGTH, null, at(10), at(11), type = 3)
    val phone = Exercise(ExerciseKind.STRENGTH, null, at(10) + 5_000, at(11), type = 4)
    assertEquals(listOf(watch), forDay(listOf(watch, phone)))
  }

  @Test
  fun `種類の名前と同じ題名は、まとめるときも題名なしとみなす`() {
    val plain = run(at(7), at(7, 40), title = "ランニング")
    val titled = run(at(7) + 5_000, at(7, 40), title = "朝の一周")
    assertEquals(listOf(run(at(7), at(7, 40), title = "朝の一周")), forDay(listOf(plain, titled)))
  }

  @Test
  fun `題名のない長い運動に入る題名つきの短い記録は、長い運動にまとめ、早いほうの題名を付ける`() {
    val long = run(at(7), at(8))
    val a = run(at(7), at(7, 10), title = "a")
    val b = run(at(7, 50), at(8), title = "b")
    assertEquals(listOf(run(at(7), at(8), title = "a")), forDay(listOf(long, a, b)))
  }

  @Test
  fun `題名がどちらにもあって違えば、同じ種類でもまとめない`() {
    val squat = Exercise(ExerciseKind.STRENGTH, "脚の日", at(10), at(11), type = 3)
    val bench = Exercise(ExerciseKind.STRENGTH, "胸の日", at(10, 10), at(11), type = 3)
    assertEquals(listOf(squat, bench), forDay(listOf(squat, bench)))
  }

  @Test
  fun `重なりが短いほうの半分に満たない運動と、種類の違う運動はまとめない`() {
    val first = run(at(7), at(8))
    val second = run(at(7, 45), at(8, 45))
    val walk = Exercise(ExerciseKind.WALKING, null, at(7, 10), at(8))
    assertEquals(listOf(first, walk, second), forDay(listOf(second, walk, first)))
  }

  @Test
  fun `重なりがいちばん長い行に添え、同じ長さなら早い行に添える`() {
    val longer = Exercise(ExerciseKind.STRENGTH, null, at(9, 30), at(10, 30))
    val even = Exercise(ExerciseKind.STRENGTH, null, at(11), at(13))
    val rows = listOf(stay(at(9), at(9, 45)), gap(at(9, 45), at(12)), stay(at(12), at(15)))
    assertEquals(listOf(emptyList(), listOf(longer, even), emptyList()), attach(rows, listOf(longer, even)).map { row -> row.map { it.exercise } })
  }

  @Test
  fun `行にした記録なしにも添える`() {
    val jog = run(at(7), at(7, 40))
    val rows = listOf(stay(at(5), at(6)), gap(at(6), at(8)), stay(at(8), at(9)))
    assertEquals(listOf(emptyList(), listOf(jog), emptyList()), attach(rows, listOf(jog)).map { row -> row.map { it.exercise } })
  }

  @Test
  fun `どの行にも重ならない運動は時刻のいちばん近い行に添える`() {
    val evening = run(at(20), at(20, 30))
    val rows = listOf(stay(at(9), at(12)), move(at(12), at(12, 30)), stay(at(12, 30), at(19)))
    assertEquals(listOf(emptyList(), emptyList(), listOf(evening)), attach(rows, listOf(evening)).map { row -> row.map { it.exercise } })
  }

  @Test
  fun `同じ手段の区切りが半分以上を覆う移動では、運動の行を足さない`() {
    val jog = run(at(7), at(7, 40))
    val ran = move(at(6, 50), at(7, 35), MoveMode.RUN)
    assertTrue(covered(jog, ran))
    assertNull(line(jog, ran))
  }

  @Test
  fun `移動で言い尽くされた運動も、題名があれば題名だけを添える`() {
    val jog = run(at(7), at(7, 40), title = "朝の一周")
    assertEquals("朝の一周", line(jog, move(at(6, 50), at(7, 35), MoveMode.RUN)))
  }

  @Test
  fun `手段の違う移動や、覆う時間が半分に満たない移動では運動の行を出す`() {
    val jog = run(at(7), at(8))
    assertFalse(covered(jog, move(at(7), at(8), MoveMode.WALK)))
    // 途中の 20 分だけのランは、端もそろわないので言い尽くされていない
    assertFalse(covered(jog, move(at(7, 20), at(7, 40), MoveMode.RUN)))
    assertFalse(covered(jog, stay(at(7), at(8))))
    assertFalse(covered(Exercise(ExerciseKind.SWIMMING, null, at(7), at(8)), move(at(7), at(8))))
    assertEquals("7:00〜8:00 ランニング", line(jog, move(at(7), at(8), MoveMode.WALK)))
  }

  @Test
  fun `4時をまたぐ運動は、その日の移動に入る分で言い尽くされているかを見る`() {
    val next = DAY.plusDays(1)
    val jog = run(at(3, 0, next), at(4, 20, next))
    // 次の日の窓で切られた移動は 4:00〜4:20 だけだが、その日に入る分はすべてランなので行を足さない
    assertTrue(covered(jog, move(at(4, 0, next), at(4, 20, next), MoveMode.RUN), date = next))
    assertTrue(covered(jog, move(at(3, 0, next), at(4, 0, next), MoveMode.RUN)))
  }

  @Test
  fun `途中で休んで移動が 2 つに割れても、同じ手段の区切りを足して判定する`() {
    val walking = Exercise(ExerciseKind.WALKING, null, at(8), at(8, 40))
    val first = move(at(8), at(8, 15))
    val rest = stay(at(8, 15), at(8, 27))
    val second = move(at(8, 27), at(8, 40))
    assertTrue(covered(walking, first, rest, second))
    assertNull(line(walking, first, rest, second))

    val hiking = Exercise(ExerciseKind.HIKING, "尾根歩き", at(9), at(15))
    val up = move(at(9), at(11, 30))
    val lunch = stay(at(11, 30), at(12, 30))
    val down = move(at(12, 30), at(15))
    assertTrue(covered(hiking, up, lunch, down))
    assertEquals("尾根歩き", line(hiking, up, lunch, down))
  }

  @Test
  fun `移動で言い尽くされた運動は、同じ手段がいちばん長く重なる移動の行に添える`() {
    // 滞在（25 分）のほうが長く重なっても、題名は同じ手段がいちばん長く重なる徒歩の行（20 分）に出す
    val walking = Exercise(ExerciseKind.WALKING, "朝の散歩", at(8), at(9))
    val rows = listOf(move(at(8), at(8, 20)), stay(at(8, 20), at(8, 45)), move(at(8, 45), at(9, 10)))
    val placed = attach(rows, listOf(walking))
    assertEquals(listOf(listOf(PlacedExercise(walking, covered = true)), emptyList(), emptyList()), placed)
  }

  @Test
  fun `同じ手段の区切りと始まりがそろう運動は、移動より長く続いても移動の行にまとめる`() {
    // 運動の記録は移動を終えて滞在に入ってからも続くことがある。始まりの数十秒のずれも同じとみなす
    val walking = Exercise(ExerciseKind.WALKING, null, at(14, 4), at(14, 22))
    val rows = listOf(stay(at(13), at(14, 4)), move(at(14, 4) + 40_000, at(14, 10)), stay(at(14, 10), at(15)))
    assertEquals(listOf(emptyList(), listOf(PlacedExercise(walking, covered = true)), emptyList()), attach(rows, listOf(walking)))
    assertNull(line(walking, *rows.toTypedArray()))
  }

  @Test
  fun `同じ手段の区切りと終わりがそろう運動も、移動の行にまとめる`() {
    val walking = Exercise(ExerciseKind.WALKING, null, at(13, 50), at(14, 10))
    val rows = listOf(stay(at(13), at(14, 2)), move(at(14, 2), at(14, 9) + 30_000), stay(at(14, 9) + 30_000, at(15)))
    assertTrue(covered(walking, *rows.toTypedArray()))
  }

  @Test
  fun `移動の一部だけが同じ手段でも、その区切りと端がそろえば移動の行にまとめる`() {
    val walking = Exercise(ExerciseKind.WALKING, null, at(14, 4), at(14, 22))
    val mixed = trip(Triple(at(14, 4), at(14, 8), MoveMode.WALK), Triple(at(14, 8), at(14, 12), MoveMode.UNKNOWN))
    assertTrue(covered(walking, stay(at(13), at(14, 4)), mixed, stay(at(14, 12), at(15))))
  }

  @Test
  fun `端のそろわない短い区切りしか重ならない運動は、移動にまとめない`() {
    val walking = Exercise(ExerciseKind.WALKING, null, at(14), at(15))
    assertFalse(covered(walking, stay(at(13), at(14, 30)), move(at(14, 30), at(14, 35)), stay(at(14, 35), at(16))))
  }

  @Test
  fun `手段の合わない長い移動には添えず、重なる滞在に添える`() {
    // 電車の長い移動の両端に徒歩がある。ウォーキングは移動と 3 時間重なるが、徒歩の区切りとは 20 分しか重ならない
    val walking = Exercise(ExerciseKind.WALKING, null, at(10), at(13, 30))
    val long =
      trip(
        Triple(at(10, 30), at(10, 40), MoveMode.WALK),
        Triple(at(10, 40), at(12, 50), MoveMode.TRAIN),
        Triple(at(12, 50), at(13), MoveMode.WALK),
      )
    val rows = listOf(stay(at(9), at(10, 30)), long, stay(at(13), at(14)))
    assertEquals(listOf(listOf(walking), emptyList(), emptyList()), attach(rows, listOf(walking)).map { row -> row.map { it.exercise } })
  }

  @Test
  fun `移動の手段を持たない運動は、移動には添えない`() {
    val swim = Exercise(ExerciseKind.SWIMMING, null, at(10), at(11))
    val rows = listOf(stay(at(9), at(10, 10)), move(at(10, 10), at(11), MoveMode.TRAIN), stay(at(12), at(13)))
    assertEquals(listOf(listOf(swim), emptyList(), emptyList()), attach(rows, listOf(swim)).map { row -> row.map { it.exercise } })
  }

  @Test
  fun `ハイキングとウォーキングは徒歩の移動で言い尽くされる`() {
    val walk = move(at(7), at(8), MoveMode.WALK)
    assertTrue(covered(Exercise(ExerciseKind.WALKING, null, at(7), at(8)), walk))
    assertTrue(covered(Exercise(ExerciseKind.HIKING, null, at(7), at(8)), walk))
    assertTrue(covered(Exercise(ExerciseKind.CYCLING, null, at(7), at(8)), move(at(7), at(8), MoveMode.BICYCLE)))
  }

  @Test
  fun `時刻と種類を 1 行で書く`() {
    assertEquals("7:00〜7:40 ランニング", line(run(at(7), at(7, 40))))
  }

  @Test
  fun `題名があれば種類のあとに添える`() {
    assertEquals("7:00〜7:40 ランニング · 朝の一周", line(run(at(7), at(7, 40), " 朝の一周 ")))
  }

  @Test
  fun `空の題名と種類と同じ題名は添えない`() {
    assertEquals("7:00〜7:40 ランニング", line(run(at(7), at(7, 40), "  ")))
    assertEquals("7:00〜7:40 ランニング", line(run(at(7), at(7, 40), "ランニング")))
  }

  @Test
  fun `日をまたぐ運動は日の外の側の時刻を省く`() {
    val night = run(at(3, 30, DAY.plusDays(1)), at(4, 30, DAY.plusDays(1)))
    assertEquals("27:30〜 ランニング", line(night))
    assertEquals("〜4:30 ランニング", Exercises.line(PlacedExercise(night), DAY.plusDays(1), TOKYO)?.text)
  }

  @Test
  fun `日をまるごと覆う運動は終日とする`() {
    assertEquals("終日 ランニング", line(run(at(3), at(5, date = DAY.plusDays(1)))))
  }

  @Test
  fun `種類ごとに日本語の名前がある`() {
    val labels = ExerciseKind.entries.map { it.label }
    assertEquals(labels.size, labels.toSet().size)
    assertEquals("運動", ExerciseKind.OTHER.label)
    assertEquals("筋トレ", ExerciseKind.STRENGTH.label)
  }
}
