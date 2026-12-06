package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class YearsAgoTest {
  private fun ms(
    date: LocalDate,
    hour: Int,
    minute: Int = 0,
  ): Long = at(hour, minute, date)

  @Test
  fun `記録のある年だけを新しい順にさかのぼる`() {
    val earliest = ms(LocalDate.of(2024, 3, 10), 9)
    assertEquals(
      listOf(1 to LocalDate.of(2025, 12, 6), 2 to LocalDate.of(2024, 12, 6)),
      YearsAgo.dates(DAY, earliest, TOKYO),
    )
  }

  @Test
  fun `記録がなければさかのぼらない`() {
    assertEquals(emptyList<Pair<Int, LocalDate>>(), YearsAgo.dates(DAY, null, TOKYO))
    // 記録を始めたのが 1 年以内なら、1 年前の日はまだない
    assertEquals(emptyList<Pair<Int, LocalDate>>(), YearsAgo.dates(DAY, ms(LocalDate.of(2026, 1, 5), 9), TOKYO))
  }

  @Test
  fun `いちばん古い記録の日はその日に含める`() {
    val earliest = ms(LocalDate.of(2025, 12, 6), 23)
    assertEquals(listOf(1 to LocalDate.of(2025, 12, 6)), YearsAgo.dates(DAY, earliest, TOKYO))
  }

  @Test
  fun `いちばん古い記録の日は 4 時で区切って決める`() {
    // 12 月 7 日の 3 時の点は、12 月 6 日の記録である
    val earliest = ms(LocalDate.of(2025, 12, 7), 3)
    assertEquals(listOf(1 to LocalDate.of(2025, 12, 6)), YearsAgo.dates(DAY, earliest, TOKYO))
    // 4 時を過ぎた点なら 12 月 7 日なので、1 年前の 12 月 6 日には記録がない
    assertEquals(emptyList<Pair<Int, LocalDate>>(), YearsAgo.dates(DAY, ms(LocalDate.of(2025, 12, 7), 4), TOKYO))
  }

  @Test
  fun `2 月 29 日から見ると、閏年でない年は 2 月 28 日、閏年なら 2 月 29 日を出す`() {
    val earliest = ms(LocalDate.of(2023, 1, 1), 9)
    assertEquals(
      listOf(
        1 to LocalDate.of(2027, 2, 28),
        2 to LocalDate.of(2026, 2, 28),
        3 to LocalDate.of(2025, 2, 28),
        4 to LocalDate.of(2024, 2, 29),
        5 to LocalDate.of(2023, 2, 28),
      ),
      YearsAgo.dates(LocalDate.of(2028, 2, 29), earliest, TOKYO),
    )
  }

  @Test
  fun `閏年でない年の 2 月 28 日と 3 月 1 日からは、閏日を出さない`() {
    val earliest = ms(LocalDate.of(2024, 1, 1), 9)
    assertEquals(
      listOf(1 to LocalDate.of(2026, 2, 28), 2 to LocalDate.of(2025, 2, 28), 3 to LocalDate.of(2024, 2, 28)),
      YearsAgo.dates(LocalDate.of(2027, 2, 28), earliest, TOKYO),
    )
    assertEquals(
      listOf(1 to LocalDate.of(2026, 3, 1), 2 to LocalDate.of(2025, 3, 1), 3 to LocalDate.of(2024, 3, 1)),
      YearsAgo.dates(LocalDate.of(2027, 3, 1), earliest, TOKYO),
    )
  }

  @Test
  fun `見出しは何年前か`() {
    assertEquals("1年前", YearsAgo.label(1))
    assertEquals("3年前", YearsAgo.label(3))
  }

  private fun stayEntry(
    from: Long,
    to: Long,
    northM: Double = 0.0,
    photos: List<Photo> = emptyList(),
    place: KnownPlace? = null,
  ): StayEntry {
    val p = point(from, northM = northM)
    return StayEntry(Stay(from, to, p.latitude, p.longitude, listOf(p)), place, 0, photos, emptyList())
  }

  private fun moveEntry(
    from: Long,
    to: Long,
    photos: List<Photo> = emptyList(),
  ): MoveEntry =
    MoveEntry(Move(from, to, listOf(point(from), point(to))), listOf(Leg(from, to, MoveMode.WALK, listOf(point(from), point(to)), 0)), 0, photos, emptyList())

  private fun timeline(
    entries: List<Entry>,
    loose: List<Photo> = emptyList(),
  ): DayTimeline = DayTimeline(DAY, at(4), at(4, 0, DAY.plusDays(1)), 0, emptyList(), entries, loose, emptyList())

  @Test
  fun `主な滞在は、日の端にかからない長い滞在から 3 件を時刻順に選ぶ`() {
    val night = stayEntry(at(4), at(8))
    val cafe = stayEntry(at(9), at(9, 30), northM = 500.0)
    val office = stayEntry(at(10), at(17), northM = 1000.0)
    val shop = stayEntry(at(17, 30), at(17, 45), northM = 1500.0)
    val park = stayEntry(at(18), at(19), northM = 2000.0)
    val home = stayEntry(at(20), at(4, 0, DAY.plusDays(1)))
    val glance = YearsAgo.glance(1, timeline(listOf(night, cafe, office, shop, park, home)))!!
    assertEquals(listOf(cafe, office, park), glance.stays)
    assertEquals(DAY, glance.date)
    assertEquals(1, glance.years)
  }

  @Test
  fun `日の端にかかる滞在しかなければ、それを出す`() {
    val home = stayEntry(at(4), at(4, 0, DAY.plusDays(1)))
    assertEquals(listOf(home), YearsAgo.glance(2, timeline(listOf(home)))!!.stays)
  }

  @Test
  fun `同じ場所の滞在は 1 度だけ出す`() {
    val first = stayEntry(at(9), at(11))
    val other = stayEntry(at(11, 30), at(12), northM = 500.0)
    val again = stayEntry(at(13), at(16), northM = 20.0)
    assertEquals(listOf(other, again), YearsAgo.glance(1, timeline(listOf(first, other, again)))!!.stays)
  }

  @Test
  fun `同じ名前付きの場所の滞在も 1 度だけ出す`() {
    val place = KnownPlace(1, "見本の図書館", 0.0, 0.0)
    val first = stayEntry(at(9), at(10), place = place)
    val again = stayEntry(at(13), at(16), northM = 80.0, place = place)
    assertEquals(listOf(again), YearsAgo.glance(1, timeline(listOf(first, again)))!!.stays)
  }

  @Test
  fun `写真は 1 日の中からまんべんなく 4 枚まで選ぶ`() {
    val photos = (0 until 8).map { Photo(it.toLong(), at(9 + it)) }
    val glance =
      YearsAgo.glance(
        1,
        timeline(
          listOf(stayEntry(at(9), at(12), photos = photos.take(3)), moveEntry(at(12), at(13), photos = photos.slice(3..4))),
          loose = photos.drop(5),
        ),
      )!!
    assertEquals(listOf(0L, 2L, 4L, 6L), glance.photos.map { it.id })
  }

  @Test
  fun `写真が少なければ全部出す`() {
    val photos = listOf(Photo(1, at(10)), Photo(2, at(11)))
    assertEquals(photos, YearsAgo.glance(1, timeline(listOf(stayEntry(at(9), at(12), photos = photos))))!!.photos)
  }

  @Test
  fun `滞在も写真もない日は出さない`() {
    assertNull(YearsAgo.glance(1, timeline(emptyList())))
    assertNull(YearsAgo.glance(1, timeline(listOf(moveEntry(at(9), at(10))))))
  }

  @Test
  fun `滞在がなくても写真があれば出す`() {
    val glance = YearsAgo.glance(1, timeline(listOf(moveEntry(at(9), at(10), photos = listOf(Photo(1, at(9, 30)))))))!!
    assertTrue(glance.stays.isEmpty())
    assertEquals(1, glance.photos.size)
  }
}
