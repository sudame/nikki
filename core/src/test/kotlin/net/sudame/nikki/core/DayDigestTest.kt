package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DayDigestTest {
  private fun stay(
    from: Long,
    to: Long,
    northM: Double,
    place: KnownPlace? = null,
  ): StayEntry {
    val p = point(from, northM = northM)
    return StayEntry(Stay(from, to, p.latitude, p.longitude, listOf(p, point(to, northM = northM))), place, 0, emptyList(), emptyList())
  }

  private fun leg(
    from: Long,
    to: Long,
    fromNorthM: Double,
    toNorthM: Double,
    mode: MoveMode,
  ): Leg = Leg(from, to, mode, listOf(point(from, northM = fromNorthM), point(to, northM = toNorthM)), 0)

  /** 手段が 1 つだけの移動。 */
  private fun move(
    from: Long,
    to: Long,
    fromNorthM: Double,
    toNorthM: Double,
    mode: MoveMode,
  ): MoveEntry = moveOf(leg(from, to, fromNorthM, toNorthM, mode))

  /** 区切りを順につないだ移動。 */
  private fun moveOf(vararg legs: Leg): MoveEntry =
    MoveEntry(Move(legs.first().startMs, legs.last().endMs, legs.flatMap { it.path }), legs.toList(), 0, emptyList(), emptyList())

  private fun day(
    entries: List<Entry>,
    steps: Long = 0,
  ) = DayTimeline(DAY, at(4), at(4, date = DAY.plusDays(1)), steps, emptyList(), entries, emptyList(), emptyList())

  @Test
  fun `歩数・移動の距離・電車の時間・場所の数をまとめる`() {
    val timeline =
      day(
        listOf(
          stay(at(7), at(8), 0.0),
          move(at(8), at(8, 10), 0.0, 800.0, MoveMode.WALK),
          stay(at(8, 10), at(8, 20), 800.0),
          move(at(8, 20), at(9, 5), 800.0, 12_000.0, MoveMode.TRAIN),
          stay(at(9, 5), at(18), 12_000.0),
          move(at(18), at(18, 40), 12_000.0, 800.0, MoveMode.TRAIN),
          stay(at(18, 40), at(18, 50), 800.0),
          move(at(18, 50), at(19), 800.0, 0.0, MoveMode.WALK),
          stay(at(19), at(23), 0.0),
        ),
        steps = 8432,
      )
    val digest = DayDigests.of(timeline)
    assertEquals(8432L, digest.steps)
    assertEquals(24_000.0, digest.moveDistanceM, 50.0)
    assertEquals(85 * MINUTE, digest.trainMs)
    // 同じ場所に戻った滞在は 1 か所と数える
    assertEquals(3, digest.places)
    assertEquals("8,432歩 · 移動 24km · 電車 1時間25分 · 3か所", DayDigests.text(digest))
  }

  @Test
  fun `電車の時間には、駅までの歩きや待ちを入れず、電車の区切りだけを足す`() {
    val commute =
      moveOf(
        leg(at(8), at(8, 10), 0.0, 700.0, MoveMode.WALK),
        leg(at(8, 10), at(8, 40), 700.0, 15_000.0, MoveMode.TRAIN),
        leg(at(8, 40), at(8, 50), 15_000.0, 15_600.0, MoveMode.WALK),
      )
    val digest = DayDigests.of(day(listOf(stay(at(7), at(8), 0.0), commute, stay(at(8, 50), at(18), 15_600.0))))
    assertEquals(30 * MINUTE, digest.trainMs)
    assertEquals(15_600.0, digest.moveDistanceM, 50.0)
  }

  @Test
  fun `電車の時間は、区切りの行に出す時刻の差と合わせる`() {
    // 8:22:40 から 8:43:10 まで。行には「8:22」「8:43」と出るので、21 分とする（経った時間の 20 分半を切り捨てない）
    val ride = moveOf(leg(at(8, 22) + 40_000, at(8, 43) + 10_000, 0.0, 8_000.0, MoveMode.TRAIN))
    assertEquals(21 * MINUTE, DayDigests.of(day(listOf(ride))).trainMs)
  }

  @Test
  fun `名前付きの場所は、離れた滞在でも 1 か所と数える`() {
    val home = KnownPlace(1, "自宅", 0.0, 0.0, radiusM = 30.0)
    val timeline =
      day(
        listOf(
          stay(at(7), at(8), 0.0, home),
          move(at(8), at(8, 10), 0.0, 500.0, MoveMode.WALK),
          stay(at(8, 10), at(9), 500.0, home),
        ),
      )
    assertEquals(1, DayDigests.of(timeline).places)
  }

  @Test
  fun `ないものは書かない`() {
    val digest = DayDigests.of(day(listOf(stay(at(7), at(23), 0.0)), steps = 120))
    assertEquals("120歩 · 1か所", DayDigests.text(digest))
    // 50m に満たない移動と 1 分に満たない電車は書かない
    assertEquals("0歩", DayDigests.text(DayDigest(steps = 0, moveDistanceM = 30.0, trainMs = 30_000L, places = 0)))
  }
}
