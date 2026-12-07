package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ExercisesTest {
  private fun stay(
    from: Long,
    to: Long,
  ) = DayStay(Stay(from, to, 35.68, 139.76, emptyList()), place = null, steps = 0)

  private fun move(
    from: Long,
    to: Long,
  ) = DayMove(Move(from, to, emptyList()), listOf(Leg(from, to, MoveMode.WALK, emptyList(), 0)), steps = 0)

  private fun gap(
    from: Long,
    to: Long,
  ) = DayGap(Gap(from, to))

  private fun run(
    from: Long,
    to: Long,
    title: String? = null,
  ) = Exercise(ExerciseKind.RUNNING, title, from, to)

  private fun arrange(
    exercises: List<Exercise>,
    traces: List<DayTrace> = emptyList(),
  ) = Exercises.arrange(DAY, TOKYO, exercises, traces)

  @Test
  fun `時刻が重なる滞在に添える`() {
    val gym = Exercise(ExerciseKind.STRENGTH, null, at(10), at(11))
    val result = arrange(listOf(gym), listOf(stay(at(9), at(12))))
    assertEquals(mapOf(at(9) to listOf(gym)), result.byRow)
    assertEquals(emptyList<Exercise>(), result.unmatched)
  }

  @Test
  fun `移動にも添える`() {
    val jog = run(at(7), at(7, 40))
    val result = arrange(listOf(jog), listOf(stay(at(4), at(6, 55)), move(at(6, 55), at(7, 45)), stay(at(7, 45), at(12))))
    assertEquals(mapOf(at(6, 55) to listOf(jog)), result.byRow)
  }

  @Test
  fun `行にした記録なしにも添える`() {
    val jog = run(at(7), at(7, 40))
    val result = arrange(listOf(jog), listOf(stay(at(5), at(6)), gap(at(6), at(8)), stay(at(8), at(9))))
    assertEquals(mapOf(at(6) to listOf(jog)), result.byRow)
  }

  @Test
  fun `重なりがいちばん長い行に添え、同じ長さなら早い行に添える`() {
    val longer = run(at(9, 30), at(10, 30))
    val even = run(at(11), at(13))
    val traces = listOf(stay(at(9), at(9, 45)), move(at(9, 45), at(12)), stay(at(12), at(15)))
    val result = arrange(listOf(longer, even), traces)
    assertEquals(mapOf(at(9, 45) to listOf(longer, even)), result.byRow)
  }

  @Test
  fun `重なる行がなければ見出しに回す`() {
    val jog = run(at(20), at(20, 30))
    val result = arrange(listOf(jog), listOf(stay(at(9), at(12))))
    assertEquals(emptyMap<Long, List<Exercise>>(), result.byRow)
    assertEquals(listOf(jog), result.unmatched)
  }

  @Test
  fun `行のない日はすべて見出しに回す`() {
    val jog = run(at(7), at(7, 40))
    assertEquals(listOf(jog), arrange(listOf(jog)).unmatched)
  }

  @Test
  fun `4時をまたぐ運動はどちらの日にも出す`() {
    val night = run(at(3, 30, DAY.plusDays(1)), at(4, 30, DAY.plusDays(1)))
    val today = Exercises.arrange(DAY, TOKYO, listOf(night), emptyList())
    val next = Exercises.arrange(DAY.plusDays(1), TOKYO, listOf(night), emptyList())
    assertEquals(listOf(night), today.unmatched)
    assertEquals(listOf(night), next.unmatched)
  }

  @Test
  fun `日の窓にかからない運動と長さのない運動は出さない`() {
    val before = run(at(2), at(3))
    val touching = run(at(3), at(4))
    val empty = run(at(10), at(10))
    val reversed = run(at(11), at(10))
    assertEquals(DayExercises(), arrange(listOf(before, touching, empty, reversed)))
  }

  @Test
  fun `同じ種類と時刻の運動は 1 つにまとめ、題名のあるものを残す`() {
    val plain = run(at(7), at(7, 40))
    val titled = run(at(7), at(7, 40), title = "朝の一周")
    val walk = Exercise(ExerciseKind.WALKING, null, at(7), at(7, 40))
    val result = arrange(listOf(plain, titled, walk))
    assertEquals(listOf(titled, walk), result.unmatched)
  }

  @Test
  fun `時刻の順に並べる`() {
    val late = run(at(18), at(18, 30))
    val early = run(at(7), at(7, 30))
    assertEquals(listOf(early, late), arrange(listOf(late, early)).unmatched)
  }

  @Test
  fun `時刻と種類を 1 行で書く`() {
    assertEquals("7:00〜7:40 ランニング", Exercises.text(run(at(7), at(7, 40)), DAY, TOKYO))
  }

  @Test
  fun `題名があれば種類のあとに添える`() {
    assertEquals("7:00〜7:40 ランニング · 朝の一周", Exercises.text(run(at(7), at(7, 40), " 朝の一周 "), DAY, TOKYO))
  }

  @Test
  fun `空の題名と種類と同じ題名は添えない`() {
    assertEquals("7:00〜7:40 ランニング", Exercises.text(run(at(7), at(7, 40), "  "), DAY, TOKYO))
    assertEquals("7:00〜7:40 ランニング", Exercises.text(run(at(7), at(7, 40), "ランニング"), DAY, TOKYO))
  }

  @Test
  fun `日をまたぐ運動は日の外の側の時刻を省く`() {
    val night = run(at(3, 30, DAY.plusDays(1)), at(4, 30, DAY.plusDays(1)))
    assertEquals("27:30〜 ランニング", Exercises.text(night, DAY, TOKYO))
    assertEquals("〜4:30 ランニング", Exercises.text(night, DAY.plusDays(1), TOKYO))
  }

  @Test
  fun `日をまるごと覆う運動は終日とする`() {
    val long = run(at(3), at(5, date = DAY.plusDays(1)))
    assertEquals("終日 ランニング", Exercises.text(long, DAY, TOKYO))
  }

  @Test
  fun `種類ごとに日本語の名前がある`() {
    val labels = ExerciseKind.entries.map { it.label }
    assertEquals(labels.size, labels.toSet().size)
    assertEquals("運動", ExerciseKind.OTHER.label)
    assertEquals("筋トレ", ExerciseKind.STRENGTH.label)
  }
}
