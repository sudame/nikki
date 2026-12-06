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

  private fun move(
    from: Long,
    to: Long,
    fromNorthM: Double,
    toNorthM: Double,
    mode: MoveMode,
  ): MoveEntry = MoveEntry(Move(from, to, listOf(point(from, northM = fromNorthM), point(to, northM = toNorthM))), mode, 0, emptyList(), emptyList())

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
