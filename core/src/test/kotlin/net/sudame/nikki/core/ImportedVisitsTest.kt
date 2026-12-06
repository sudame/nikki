package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportedVisitsTest {
  private val stay = StayDetector.segments(still(at(9), at(10))).single() as Stay
  private val here = point(0)
  private val far = point(0, northM = 500.0)

  private fun visit(
    from: Long,
    to: Long,
    at: LocationPoint,
    id: String,
  ) = ImportedVisit(from, to, at.latitude, at.longitude, id)

  @Test
  fun `時間が重なり地点が近い滞在の場所 ID を選ぶ`() {
    assertEquals("a", ImportedVisits.placeIdFor(stay, listOf(visit(at(9), at(10), here, "a"))))
  }

  @Test
  fun `いちばん長く重なった滞在を選ぶ`() {
    val visits = listOf(visit(at(8), at(9, 10), here, "short"), visit(at(9, 10), at(11), here, "long"))
    assertEquals("long", ImportedVisits.placeIdFor(stay, visits))
  }

  @Test
  fun `遠い滞在や、時間の重ならない滞在は選ばない`() {
    assertNull(ImportedVisits.placeIdFor(stay, listOf(visit(at(9), at(10), far, "far"))))
    assertNull(ImportedVisits.placeIdFor(stay, listOf(visit(at(11), at(12), here, "later"))))
    assertNull(ImportedVisits.placeIdFor(stay, emptyList()))
  }

  @Test
  fun `取り込みは場所 ID のある滞在を残す`() {
    val records =
      GoogleTimeline.convert(
        listOf(
          TimelineSegment.Visit(at(9), at(10), here.latitude, here.longitude, null, "a"),
          TimelineSegment.Visit(at(11), at(12), here.latitude, here.longitude, null, null),
        ),
        beforeMs = at(11, 30),
      )
    assertEquals(listOf("a"), records.visits.map { it.placeId })
  }
}
