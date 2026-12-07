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

  private fun line(
    exercise: Exercise,
    trace: DayTrace = stay(at(4), at(23)),
  ) = Exercises.line(exercise, trace, DAY, TOKYO)?.text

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
  fun `重なりが短いほうの半分に満たない運動と、種類の違う運動はまとめない`() {
    val first = run(at(7), at(8))
    val second = run(at(7, 45), at(8, 45))
    val walk = Exercise(ExerciseKind.WALKING, null, at(7, 10), at(8))
    assertEquals(listOf(first, walk, second), forDay(listOf(second, walk, first)))
  }

  @Test
  fun `重なりがいちばん長い行に添え、同じ長さなら早い行に添える`() {
    val longer = run(at(9, 30), at(10, 30))
    val even = run(at(11), at(13))
    val rows = listOf(stay(at(9), at(9, 45)), move(at(9, 45), at(12)), stay(at(12), at(15)))
    assertEquals(listOf(emptyList(), listOf(longer, even), emptyList()), Exercises.attach(rows, listOf(longer, even)))
  }

  @Test
  fun `行にした記録なしにも添える`() {
    val jog = run(at(7), at(7, 40))
    val rows = listOf(stay(at(5), at(6)), gap(at(6), at(8)), stay(at(8), at(9)))
    assertEquals(listOf(emptyList(), listOf(jog), emptyList()), Exercises.attach(rows, listOf(jog)))
  }

  @Test
  fun `どの行にも重ならない運動は時刻のいちばん近い行に添える`() {
    val evening = run(at(20), at(20, 30))
    val rows = listOf(stay(at(9), at(12)), move(at(12), at(12, 30)), stay(at(12, 30), at(19)))
    assertEquals(listOf(emptyList(), emptyList(), listOf(evening)), Exercises.attach(rows, listOf(evening)))
  }

  @Test
  fun `同じ手段の区切りが半分以上を覆う移動では、運動の行を足さない`() {
    val jog = run(at(7), at(7, 40))
    val ran = move(at(6, 50), at(7, 35), MoveMode.RUN)
    assertTrue(Exercises.covered(jog, ran, DAY, TOKYO))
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
    assertFalse(Exercises.covered(jog, move(at(7), at(8), MoveMode.WALK), DAY, TOKYO))
    assertFalse(Exercises.covered(jog, move(at(7), at(7, 20), MoveMode.RUN), DAY, TOKYO))
    assertFalse(Exercises.covered(jog, stay(at(7), at(8)), DAY, TOKYO))
    assertFalse(Exercises.covered(Exercise(ExerciseKind.SWIMMING, null, at(7), at(8)), move(at(7), at(8)), DAY, TOKYO))
    assertEquals("7:00〜8:00 ランニング", line(jog, move(at(7), at(8), MoveMode.WALK)))
  }

  @Test
  fun `4時をまたぐ運動は、その日の移動に入る分で言い尽くされているかを見る`() {
    val next = DAY.plusDays(1)
    val jog = run(at(3, 0, next), at(4, 20, next))
    // 次の日の窓で切られた移動は 4:00〜4:20 だけだが、その日に入る分はすべてランなので行を足さない
    assertTrue(Exercises.covered(jog, move(at(4, 0, next), at(4, 20, next), MoveMode.RUN), next, TOKYO))
    assertTrue(Exercises.covered(jog, move(at(3, 0, next), at(4, 0, next), MoveMode.RUN), DAY, TOKYO))
  }

  @Test
  fun `ハイキングとウォーキングは徒歩の移動で言い尽くされる`() {
    val walk = move(at(7), at(8), MoveMode.WALK)
    assertTrue(Exercises.covered(Exercise(ExerciseKind.WALKING, null, at(7), at(8)), walk, DAY, TOKYO))
    assertTrue(Exercises.covered(Exercise(ExerciseKind.HIKING, null, at(7), at(8)), walk, DAY, TOKYO))
    assertTrue(Exercises.covered(Exercise(ExerciseKind.CYCLING, null, at(7), at(8)), move(at(7), at(8), MoveMode.BICYCLE), DAY, TOKYO))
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
    assertEquals("〜4:30 ランニング", Exercises.line(night, stay(at(4), at(23)), DAY.plusDays(1), TOKYO)?.text)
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
