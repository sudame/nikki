package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** 取り込んだ日の、1 年前の今日の主な滞在。乗り換えの駅での短い滞在は、日の画面と同じく前後の移動とまとめてから選ぶ。 */
class YearsAgoTransferTest {
  private fun spot(
    northM: Double,
    eastM: Double = 0.0,
  ) = point(0, northM = northM, eastM = eastM).let { it.latitude to it.longitude }

  /** 北へ 3km の「見本中央」駅で、南北の見本線から東西の見本横線に乗り換えられる、架空の路線網。 */
  private val crossing =
    RailFixture()
      .apply {
        val line = line("見本線", listOf(0.0 to 0.0, 10_000.0 to 0.0))
        station("見本南", line, 0.0, 0.0)
        station("見本中央", line, 3_000.0, 0.0)
        station("見本北", line, 6_000.0, 0.0)
        val cross = line("見本横線", listOf(3_000.0 to -3_000.0, 3_000.0 to 3_000.0))
        station("見本中央", cross, 3_000.0, 0.0)
      }.build()

  /** どの駅にも見本線しか止まらない路線網。見本中央は同じ路線の途中の駅になる。 */
  private val single =
    RailFixture()
      .apply {
        val line = line("見本線", listOf(0.0 to 0.0, 10_000.0 to 0.0))
        station("見本南", line, 0.0, 0.0)
        station("見本中央", line, 3_000.0, 0.0)
        station("見本北", line, 6_000.0, 0.0)
      }.build()

  private val home = spot(0.0)
  private val transfer = spot(3_000.0)
  private val office = spot(6_000.0)
  private val shop = spot(6_000.0, eastM = 500.0)
  private val park = spot(6_000.0, eastM = -500.0)

  private fun visit(
    from: Long,
    to: Long,
    at: Pair<Double, Double>,
  ) = TimelineSegment.Visit(from, to, at.first, at.second, null)

  private fun ride(
    from: Long,
    to: Long,
    start: Pair<Double, Double>,
    end: Pair<Double, Double>,
    kind: String = "IN_TRAIN",
  ) = TimelineSegment.Activity(from, to, start, end, kind)

  /**
   * 取り込んだ通勤の日。家から見本中央で 13 分待って職場まで電車で行き、帰りに店（15 分）と公園（10 分）に寄って、また見本中央で 13 分待って帰る。
   * 日の窓の端にかかる家を除くと、駅の待ちのほうが公園より長い。
   */
  private val records =
    GoogleTimeline.convert(
      listOf(
        visit(at(4), at(8), home),
        ride(at(8), at(8, 20), home, transfer),
        visit(at(8, 20), at(8, 33), transfer),
        ride(at(8, 33), at(9), transfer, office),
        visit(at(9), at(17), office),
        ride(at(17), at(17, 10), office, shop, "WALKING"),
        visit(at(17, 10), at(17, 25), shop),
        ride(at(17, 25), at(17, 35), shop, park, "WALKING"),
        visit(at(17, 35), at(17, 45), park),
        ride(at(17, 45), at(17, 50), park, office, "WALKING"),
        ride(at(17, 50), at(18, 15), office, transfer),
        visit(at(18, 15), at(18, 28), transfer),
        ride(at(18, 28), at(18, 50), transfer, home),
        visit(at(18, 50), at(4, 0, DAY.plusDays(1)), home),
      ),
    )

  /** 1 年前の今日として組んだ日の、主な滞在の中心。 */
  private fun mainStays(
    activities: List<ActivityEvent>,
    railways: RailNetwork?,
  ): List<Pair<Double, Double>> {
    val input = DayInput(records.points, emptyList(), emptyList(), emptyList(), emptyList(), activities, railways)
    val glance = YearsAgo.glance(1, Timeline.build(DAY, TOKYO, input))!!
    return glance.stays.map { spot(it.trace) }
  }

  /** 滞在の中心を、比べやすいよう [spot] の座標に寄せる。どれも 1m より近くに置いた点から判定した滞在である。 */
  private fun spot(stay: Stay): Pair<Double, Double> =
    listOf(home, transfer, office, shop, park).minBy { Geo.distanceM(it.first, it.second, stay.latitude, stay.longitude) }

  @Test
  fun `乗り換えの駅での短い滞在は主な滞在に選ばず、空いた枠にほかの滞在が入る`() {
    assertEquals(listOf(office, shop, park), mainStays(records.activities, crossing))
  }

  @Test
  fun `動きの知らせと路線網がなければ、乗り換えの駅の滞在が主な滞在に入る`() {
    // 1 年前の今日を組むときに、知らせと路線網を渡していなかったころの選び方
    assertEquals(listOf(transfer, office, shop), mainStays(emptyList(), null))
  }

  @Test
  fun `同じ路線の途中の駅での短い滞在は、主な滞在に残す`() {
    assertEquals(listOf(transfer, office, shop), mainStays(records.activities, single))
  }
}
