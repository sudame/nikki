package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPlaceTest {
  private val center = point(0)
  private val long = 90 * MINUTE
  private val short = 15 * MINUTE

  private fun shop(
    id: String,
    northM: Double,
    types: List<String> = listOf("cafe", "food_store", "point_of_interest", "establishment"),
    primaryType: String? = "cafe",
  ): PlaceCandidate {
    val at = point(0, northM = northM)
    return PlaceCandidate(ShownOnly("見本の$id"), at.latitude, at.longitude, placeId = id, types = types, primaryType = primaryType)
  }

  private fun station(
    id: String,
    northM: Double,
  ) = shop(id, northM, types = listOf("train_station", "transit_station", "point_of_interest"), primaryType = "train_station")

  private fun decide(
    candidates: List<PlaceCandidate>,
    durationMs: Long = long,
  ) = AutoPlace.decide(center.latitude, center.longitude, candidates, durationMs)

  private fun ask(
    candidates: List<PlaceCandidate>,
    durationMs: Long = long,
  ) = decide(candidates, durationMs) as AutoPick.Ask

  @Test
  fun `候補がなければ当てない`() {
    assertEquals(AutoPick.Decided(null), decide(emptyList()))
  }

  @Test
  fun `候補が 1 つなら Jev に問わず、それを当てる`() {
    val cafe = shop("cafe", 30.0)
    assertEquals(AutoPick.Decided(cafe), decide(listOf(cafe, shop("far", 100.0))))
  }

  @Test
  fun `場所 ID のない施設と同じ施設の重なりは候補に数えない`() {
    val cafe = shop("cafe", 30.0)
    val noId = shop("noid", 10.0).copy(placeId = null)
    assertEquals(AutoPick.Decided(cafe), decide(listOf(cafe, noId, cafe.copy(name = ShownOnly("")))))
  }

  @Test
  fun `駅の近くの短い滞在は、乗り換えとみなして駅を当てる`() {
    val st = station("st", 120.0)
    assertEquals(AutoPick.Decided(st), decide(listOf(shop("kiosk", 5.0), st), durationMs = short))
  }

  @Test
  fun `駅の近くの長い滞在は Jev に問う。答えが使えなければ駅`() {
    val st = station("st", 120.0)
    val picked = ask(listOf(shop("kiosk", 5.0), st))
    assertEquals(st, picked.fallback)
    assertEquals(listOf("kiosk", "st"), picked.options.map { it.candidate.placeId })
  }

  @Test
  fun `いちばん近い施設がはっきり近ければ Jev に問わない`() {
    val near = shop("near", 10.0)
    assertEquals(AutoPick.Decided(near), decide(listOf(near, shop("next", 45.0))))
  }

  @Test
  fun `近い施設が並んでいれば Jev に問う`() {
    val near = shop("near", 10.0)
    assertEquals(near, ask(listOf(near, shop("next", 30.0))).fallback)
    // いちばん近くても 20m より遠ければ、滞在の中心のずれで入れ替わりうる
    assertEquals(2, ask(listOf(shop("a", 25.0), shop("b", 58.0))).options.size)
  }

  @Test
  fun `候補は近い順に上限まで、駅は遠くても残す`() {
    val shops = (1..12).map { shop("s$it", it * 4.0) }
    val picked = ask(shops + station("st", 140.0))
    assertEquals(AutoPlace.MAX_OPTIONS, picked.options.size)
    assertEquals(
      "st",
      picked.options
        .last()
        .candidate.placeId,
    )
    assertEquals(
      "s1",
      picked.options
        .first()
        .candidate.placeId,
    )
    // 60m より遠い施設と 150m より遠い駅は入れない
    val far = ask(listOf(shop("a", 10.0), shop("b", 20.0), shop("far", 80.0), station("farst", 200.0)))
    assertEquals(listOf("a", "b"), far.options.map { it.candidate.placeId })
  }

  @Test
  fun `最後の点から間もない滞在は、まだ続いているとみなす`() {
    assertTrue(AutoPlace.isOngoing(at(12), at(12, 19)))
    assertFalse(AutoPlace.isOngoing(at(12), at(12, 20)))
  }

  @Test
  fun `駅のそばでも短い滞在なら近くの施設を探さない`() {
    assertFalse(AutoPlace.wantsNearbyBesideStation(short))
    assertTrue(AutoPlace.wantsNearbyBesideStation(long))
  }

  private val facts =
    StayFacts(
      startMs = at(12, 10),
      endMs = at(13, 32),
      zone = TOKYO,
      past = PastStays(3, sortedMapOf(TimeBand.MIDDAY to 2, TimeBand.EVENING to 1)),
    )

  @Test
  fun `問いには種類・距離・駅かどうかと滞在の様子だけを入れ、名前・場所 ID・座標は入れない`() {
    val picked = ask(listOf(shop("cafe", 12.0), station("st", 118.0), shop("plain", 33.0, types = listOf("point_of_interest"), primaryType = null)))
    val body = AutoPlace.request(picked, facts)
    val expected =
      """{"model":"jev-1.14.0","state":{"stay":{"weekday":"日曜日","start":"12時台（昼）","duration_min":80},""" +
        """"past_stays_here":{"days":3,"time_bands":{"昼":2,"夕方":1}}},""" +
        """"questions":{"place":{"type":"choice","instructions":"""
    assertTrue(body, body.startsWith(expected))
    assertTrue(
      body,
      body.endsWith(
        """"criteria":{"候補1":{"primary_type":"cafe","types":["cafe","food_store"],"distance_m":10,"is_station":false},""" +
          """"候補2":{"primary_type":"unknown","types":[],"distance_m":35,"is_station":false},""" +
          """"候補3":{"primary_type":"train_station","types":["train_station","transit_station"],"distance_m":120,"is_station":true}}}}}""",
      ),
    )
    listOf("見本", "\"st\"", "\"plain\"", "35.68", "139.76").forEach { leaked -> assertFalse(leaked, body.contains(leaked)) }
  }

  @Test
  fun `夜ふかしの時刻は深夜の帯に入れる`() {
    val body =
      AutoPlace.request(
        ask(listOf(shop("a", 10.0), shop("b", 20.0))),
        facts.copy(startMs = at(1, 5, DAY.plusDays(1)), endMs = at(2, 0, DAY.plusDays(1))),
      )
    assertTrue(body, body.contains(""""weekday":"月曜日","start":"1時台（深夜）","duration_min":55"""))
  }

  private val twoShops = listOf(shop("a", 10.0), shop("b", 20.0))

  @Test
  fun `Jev がはっきり選んだ候補を当てる`() {
    val picked = ask(twoShops)
    assertEquals("b", AutoPlace.interpret(picked, mapOf("候補1" to 0.1, "候補2" to 0.9))?.placeId)
  }

  @Test
  fun `確率がしきい値より低ければ規則で選ぶ`() {
    val picked = ask(twoShops + shop("c", 30.0))
    assertEquals("a", AutoPlace.interpret(picked, mapOf("候補1" to 0.3, "候補2" to 0.6, "候補3" to 0.1))?.placeId)
    // しきい値ちょうどなら Jev の答えを使う
    assertEquals("b", AutoPlace.interpret(picked, mapOf("候補1" to 0.2, "候補2" to 0.67, "候補3" to 0.13))?.placeId)
    // 候補が 2 つでも、迷っていれば規則で選ぶ
    assertEquals("a", AutoPlace.interpret(ask(twoShops), mapOf("候補1" to 0.4, "候補2" to 0.6))?.placeId)
  }

  @Test
  fun `答えがない、番号が合わない、確率が崩れているときは規則で選ぶ`() {
    val picked = ask(twoShops)
    assertEquals("a", AutoPlace.interpret(picked, null)?.placeId)
    assertEquals("a", AutoPlace.interpret(picked, mapOf("候補2" to 1.0))?.placeId)
    assertEquals("a", AutoPlace.interpret(picked, mapOf("候補1" to 0.0, "候補2" to 0.9, "候補3" to 0.1))?.placeId)
    assertEquals("a", AutoPlace.interpret(picked, mapOf("候補1" to -0.1, "候補2" to 1.1))?.placeId)
    assertEquals("a", AutoPlace.interpret(picked, mapOf("候補1" to Double.NaN, "候補2" to 0.9))?.placeId)
  }

  @Test
  fun `規則で選べる施設がなく Jev も迷えば当てない`() {
    // 駅でない施設が 60m 以内に 2 つあれば規則は近いほうを選ぶので、規則の答えが null になるのは候補が空のときだけ
    val picked = AutoPick.Ask(emptyList(), fallback = null)
    assertNull(AutoPlace.interpret(picked, emptyMap()))
  }

  @Test
  fun `時間帯は 4 時区切りの続きで数える`() {
    assertEquals(TimeBand.EARLY, TimeBand.of(at(4), TOKYO))
    assertEquals(TimeBand.MORNING, TimeBand.of(at(9, 59), TOKYO))
    assertEquals(TimeBand.MIDDAY, TimeBand.of(at(10), TOKYO))
    assertEquals(TimeBand.NIGHT, TimeBand.of(at(23, 59), TOKYO))
    assertEquals(TimeBand.LATE, TimeBand.of(at(3, 59, DAY.plusDays(1)), TOKYO))
  }

  @Test
  fun `過去の滞在は、同じ場所に 10 分以上いた日を数え、時間帯ごとの日数も出す`() {
    val yesterday = DAY.minusDays(1)
    val twoDaysAgo = DAY.minusDays(2)
    val points =
      listOf(
        // きのうの昼と夕方に、同じ場所にいた
        point(at(12, 0, yesterday)),
        point(at(12, 20, yesterday), northM = 30.0),
        point(at(18, 0, yesterday)),
        // おとといは前を通っただけ
        point(at(9, 0, twoDaysAgo)),
        point(at(9, 2, twoDaysAgo)),
        // 遠くにいた日は数えない
        point(at(12, 0, DAY.minusDays(3)), northM = 80.0),
        point(at(13, 0, DAY.minusDays(3)), northM = 80.0),
      )
    val past = PastStays.of(center.latitude, center.longitude, points, TOKYO)
    assertEquals(PastStays(1, mapOf(TimeBand.MIDDAY to 1, TimeBand.EVENING to 1)), past)
    assertEquals(PastStays(0, emptyMap()), PastStays.of(center.latitude, center.longitude, emptyList(), TOKYO))
    assertEquals(PastStays.NONE, PastStays.of(center.latitude, center.longitude, emptyList(), TOKYO))
  }

  @Test
  fun `過去の点を読む範囲は、半径の円を囲む`() {
    val bounds = PastStays.bounds(center.latitude, center.longitude)
    val north = point(0, northM = PastStays.RADIUS_M - 1)
    val east = point(0, eastM = PastStays.RADIUS_M - 1)
    assertTrue(north.latitude in bounds.minLatitude..bounds.maxLatitude)
    assertTrue(east.longitude in bounds.minLongitude..bounds.maxLongitude)
    val farEast = point(0, eastM = PastStays.RADIUS_M + 5)
    assertFalse(farEast.longitude in bounds.minLongitude..bounds.maxLongitude)
  }
}
