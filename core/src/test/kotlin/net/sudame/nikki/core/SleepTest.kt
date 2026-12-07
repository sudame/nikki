package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTest {
  private val next = DAY.plusDays(1)
  private val dayStart = DayClock.startOf(DAY, TOKYO)
  private val dayEnd = DayClock.endOf(DAY, TOKYO)
  private val nextEnd = DayClock.endOf(next, TOKYO)

  private fun span(
    from: Long,
    to: Long,
  ) = SleepSpan(from, to)

  private fun segment(
    from: Long,
    to: Long,
    status: SleepStatus = SleepStatus.SUCCESSFUL,
  ) = SleepSegment(from, to, status)

  private fun bed(t: Long) = SleepMark(t, SleepMarkKind.BED)

  private fun wake(
    t: Long,
    sleptMs: Long,
  ) = SleepMark(t, SleepMarkKind.WAKE, sleptMs)

  @Test
  fun `就寝と起床は、それぞれの時刻を含む日にだけ出す`() {
    // 0:40 に寝て 7:10 に起きた。0:40 は 4 時より前なので前の日に入る
    val health = listOf(span(at(0, 40, next), at(7, 10, next)))
    assertEquals(listOf(bed(at(0, 40, next))), Sleep.marks(health, emptyList(), dayStart, dayEnd))
    assertEquals(listOf(wake(at(7, 10, next), 390 * MINUTE)), Sleep.marks(health, emptyList(), dayEnd, nextEnd))
  }

  @Test
  fun `複数のアプリが書いた同じ夜は 1 つにまとめ、眠った長さは重なりを二重に数えない`() {
    val health =
      listOf(
        span(at(23, 0), at(6, 0, next)),
        span(at(23, 30), at(6, 30, next)),
      )
    assertEquals(
      listOf(bed(at(23, 0)), wake(at(6, 30, next), 450 * MINUTE)),
      Sleep.marks(health, emptyList(), dayStart, nextEnd),
    )
  }

  @Test
  fun `夜中に少し起きただけなら同じ眠りとし、長く起きていたら別の眠りとする`() {
    val short =
      listOf(
        span(at(23, 0), at(2, 0, next)),
        span(at(2, 40, next), at(6, 0, next)),
      )
    assertEquals(
      listOf(bed(at(23, 0)), wake(at(6, 0, next), 380 * MINUTE)),
      Sleep.marks(short, emptyList(), dayStart, nextEnd),
    )

    val long =
      listOf(
        span(at(23, 0), at(2, 0, next)),
        span(at(3, 30, next), at(6, 0, next)),
      )
    assertEquals(
      listOf(bed(at(23, 0)), wake(at(2, 0, next), 180 * MINUTE), bed(at(3, 30, next)), wake(at(6, 0, next), 150 * MINUTE)),
      Sleep.marks(long, emptyList(), dayStart, nextEnd),
    )
  }

  @Test
  fun `昼寝も出すが、30 分に満たないうたた寝は出さない`() {
    val health =
      listOf(
        span(at(13, 0), at(14, 0)),
        span(at(16, 0), at(16, 20)),
      )
    assertEquals(
      listOf(bed(at(13, 0)), wake(at(14, 0), 60 * MINUTE)),
      Sleep.marks(health, emptyList(), dayStart, dayEnd),
    )
  }

  @Test
  fun `Health Connect と重なる Sleep API の眠りは使わず、Health Connect のない夜だけ使う`() {
    val health = listOf(span(at(23, 0), at(6, 0, next)))
    val device =
      listOf(
        // Health Connect と同じ夜
        segment(at(22, 50), at(6, 20, next)),
        // Health Connect のない、その前の夜
        segment(at(0, 30), at(7, 0)),
      )
    assertEquals(
      listOf(wake(at(7, 0), 390 * MINUTE), bed(at(23, 0))),
      Sleep.marks(health, device, dayStart, dayEnd),
    )
  }

  @Test
  fun `Health Connect の眠りと 60 分以内に隣り合う Sleep API の眠りは、同じ夜とみなして使わない`() {
    val health = listOf(span(at(23, 0), at(6, 0, next)))
    val device = listOf(segment(at(6, 20, next), at(7, 30, next)), segment(at(9, 0, next), at(10, 30, next)))
    assertEquals(
      listOf(bed(at(23, 0)), wake(at(6, 0, next), 420 * MINUTE), bed(at(9, 0, next)), wake(at(10, 30, next), 90 * MINUTE)),
      Sleep.marks(health, device, dayStart, nextEnd),
    )
  }

  @Test
  fun `すき間がちょうど 60 分ならつなぎ、ほかの記録にすっぽり入る記録は長さを増やさない`() {
    val health =
      listOf(
        span(at(23, 0), at(2, 0, next)),
        span(at(0, 0, next), at(1, 0, next)),
        span(at(3, 0, next), at(6, 0, next)),
      )
    assertEquals(
      listOf(bed(at(23, 0)), wake(at(6, 0, next), 360 * MINUTE)),
      Sleep.marks(health, emptyList(), dayStart, nextEnd),
    )
  }

  @Test
  fun `ちょうど 4 時の起床は次の日に出す`() {
    val health = listOf(span(at(22, 0), at(4, 0, next)))
    assertEquals(listOf(bed(at(22, 0))), Sleep.marks(health, emptyList(), dayStart, dayEnd))
    assertEquals(listOf(wake(at(4, 0, next), 360 * MINUTE)), Sleep.marks(health, emptyList(), dayEnd, nextEnd))
  }

  @Test
  fun `Health Connect に 30 分に満たない記録しかない夜は、Sleep API の眠りを使う`() {
    val device = listOf(segment(at(23, 0), at(6, 0, next)))
    val short = listOf(span(at(23, 30), at(23, 59)))
    assertEquals(
      listOf(bed(at(23, 0)), wake(at(6, 0, next), 420 * MINUTE)),
      Sleep.marks(short, device, dayStart, nextEnd),
    )
    // 30 分あれば Health Connect の眠りとして出し、Sleep API の眠りは使わない
    val enough = listOf(span(at(23, 30), at(0, 0, next)))
    assertEquals(
      listOf(bed(at(23, 30)), wake(at(0, 0, next), 30 * MINUTE)),
      Sleep.marks(enough, device, dayStart, nextEnd),
    )
  }

  @Test
  fun `Sleep API は成功の区間だけ使う`() {
    val device =
      listOf(
        segment(at(0, 30), at(7, 0), SleepStatus.MISSING_DATA),
        segment(at(23, 0), at(6, 0, next), SleepStatus.NOT_DETECTED),
      )
    assertTrue(Sleep.marks(emptyList(), device, dayStart, nextEnd).isEmpty())
  }

  @Test
  fun `始まりより前に終わる記録は捨てる`() {
    assertTrue(Sleep.marks(listOf(span(at(7, 0), at(6, 0))), emptyList(), dayStart, dayEnd).isEmpty())
  }

  @Test
  fun `就寝と起床は時刻と長さを添え、日の出と日の入りと合わせて 1 行に書く`() {
    val marks = listOf(wake(at(7, 10), 390 * MINUTE), bed(at(0, 40, next)))
    assertEquals("起床 7:10（6時間30分） · 就寝 24:40", Format.marks(marks, DAY, TOKYO))
    val sun = listOf(SunMark(at(6, 41), SunMarkKind.SUNRISE), SunMark(at(16, 28), SunMarkKind.SUNSET))
    assertEquals("日の出 6:41 · 日の入り 16:28", Format.marks(sun, DAY, TOKYO))
    assertEquals("日の出 6:41 · 起床 7:10（6時間30分）", Format.marks(listOf(sun[0], marks[0]), DAY, TOKYO))
    assertEquals("", Format.marks(emptyList(), DAY, TOKYO))
  }
}
