package net.sudame.nikki.sources

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.Stay
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlaceNamerJudgeTest {
  private val context: Context = ApplicationProvider.getApplicationContext()
  private val repository = Repository(Db(context, name = null))
  private val zone = ZoneId.of("Asia/Tokyo")
  private val lat = 35.68
  private val lon = 139.76
  private val key = PlaceNames.placeKey(lat, lon)

  private fun at(
    day: Int,
    hour: Int,
    minute: Int = 0,
  ) = LocalDateTime
    .of(2026, 12, day, hour, minute)
    .atZone(zone)
    .toInstant()
    .toEpochMilli()

  private val stay = Stay(at(6, 12, 10), at(6, 13, 30), lat, lon, emptyList())

  /** 滞在が終わって 1 時間たった時刻。 */
  private val later = { stay.endMs + 60 * 60_000L }

  private fun north(
    id: String,
    meters: Double,
    types: List<String> = listOf("cafe"),
  ) = PlaceCandidate(ShownOnly("見本の$id"), lat + meters / 111_320.0, lon, placeId = id, types = types, primaryType = types.first())

  private val twoShops = listOf(north("a", 10.0), north("b", 25.0))

  private class FakeLookup(
    val nearby: Lookup<List<PlaceCandidate>>,
  ) : PlaceLookup {
    var besideStation: Boolean? = null
    var calls = 0

    override fun available() = true

    override fun name(placeId: String): Lookup<ShownOnly> = Lookup.Found(ShownOnly("見本の店 $placeId"))

    override fun pickCandidates(
      latitude: Double,
      longitude: Double,
      withNearbyBesideStation: Boolean,
    ): Lookup<List<PlaceCandidate>> {
      besideStation = withNearbyBesideStation
      calls++
      return nearby
    }

    override fun candidates(
      latitude: Double,
      longitude: Double,
    ) = Lookup.None
  }

  private class FakeJudge(
    var answer: JudgeAnswer,
    val enabled: Boolean = true,
  ) : PlaceJudge {
    val bodies = mutableListOf<String>()

    override fun available() = enabled

    override fun ask(body: String): JudgeAnswer {
      bodies += body
      return answer
    }
  }

  private fun answered(vararg pairs: Pair<String, Double>) = JudgeAnswer.Answered(mapOf(*pairs))

  private suspend fun PlaceNamer.text(
    stay: Stay? = this@PlaceNamerJudgeTest.stay,
    latitude: Double = lat,
  ) = name(latitude, lon, stay = stay)?.text?.forScreen

  @Test
  fun `規則で決めにくければ Jev の選んだ施設を当て、場所 ID だけを保存する`() =
    runBlocking {
      val judge = FakeJudge(answered("候補1" to 0.1, "候補2" to 0.9))
      val lookup = FakeLookup(Lookup.Found(twoShops))
      assertEquals("見本の店 b", PlaceNamer(context, repository, lookup, judge, zone, later).text())
      assertEquals("b", repository.placeRef(key))
      val body = judge.bodies.single()
      // 施設名・場所 ID・座標は送らない
      listOf("見本", "\"a\"", "\"b\"", "35.68", "139.76").forEach { assertFalse(it, body.contains(it)) }
      assertTrue(body, body.contains("\"候補2\""))
      // 長い滞在なので、駅があっても近くの施設を探させる
      assertEquals(true, lookup.besideStation)
      // 次に開いたときは保存した場所 ID を使い、Jev に問わない
      assertEquals("見本の店 b", PlaceNamer(context, repository, lookup, judge, zone, later).text())
      assertEquals(1, judge.bodies.size)
    }

  @Test
  fun `Jev が迷えば規則で選ぶ`() =
    runBlocking {
      val judge = FakeJudge(answered("候補1" to 0.4, "候補2" to 0.6))
      assertEquals("見本の店 a", PlaceNamer(context, repository, FakeLookup(Lookup.Found(twoShops)), judge, zone, later).text())
      assertEquals("a", repository.placeRef(key))
    }

  @Test
  fun `答えの形が崩れていれば規則で選ぶ`() =
    runBlocking {
      val judge = FakeJudge(JudgeAnswer.Answered(null))
      assertEquals("見本の店 a", PlaceNamer(context, repository, FakeLookup(Lookup.Found(twoShops)), judge, zone, later).text())
    }

  @Test
  fun `通信に失敗したら規則で仮に当てて保存せず、次に開いたときに問い直す`() =
    runBlocking {
      val judge = FakeJudge(JudgeAnswer.Failed)
      val namer = PlaceNamer(context, repository, FakeLookup(Lookup.Found(twoShops)), judge, zone, later)
      assertEquals("見本の店 a", namer.text())
      assertNull(repository.placeRef(key))
      judge.answer = answered("候補1" to 0.1, "候補2" to 0.9)
      assertEquals("見本の店 b", namer.text())
      assertEquals("b", repository.placeRef(key))
      assertEquals(2, judge.bodies.size)
    }

  @Test
  fun `問いが受け付けられなければ規則で選んで保存し、アプリを開いている間は同じ場所で二度問わない`() =
    runBlocking {
      val judge = FakeJudge(JudgeAnswer.Rejected)
      val namer = PlaceNamer(context, repository, FakeLookup(Lookup.Found(twoShops)), judge, zone, later)
      assertEquals("見本の店 a", namer.text())
      assertEquals("a", repository.placeRef(key))
      // 覚えが消えても、アプリを開いている間は同じ場所で問わない
      repository.deletePlaceRef(key)
      judge.answer = answered("候補1" to 0.1, "候補2" to 0.9)
      assertEquals("見本の店 a", namer.text())
      assertEquals(1, judge.bodies.size)
    }

  @Test
  fun `Jev のキーが使えなければ、アプリを開いている間は問わない`() =
    runBlocking {
      val judge = FakeJudge(JudgeAnswer.Denied)
      val lookup = FakeLookup(Lookup.Found(twoShops))
      val namer = PlaceNamer(context, repository, lookup, judge, zone, later)
      assertEquals("見本の店 a", namer.text())
      // 別の場所でも問わず、駅のそばの施設も探さない
      assertEquals("見本の店 b", namer.text(latitude = lat + 0.0003))
      assertEquals(1, judge.bodies.size)
      assertEquals(false, lookup.besideStation)
    }

  @Test
  fun `規則で決まるとき、滞在が分からないとき、キーがないときは問わない`() =
    runBlocking {
      val judge = FakeJudge(answered("候補1" to 0.1, "候補2" to 0.9))
      // いちばん近い施設がはっきり近い
      val clear = FakeLookup(Lookup.Found(listOf(north("a", 5.0), north("b", 50.0))))
      assertEquals("見本の店 a", PlaceNamer(context, repository, clear, judge, zone, later).text())
      repository.deletePlaceRef(key)
      // 滞在の時刻が分からない
      assertEquals("見本の店 a", PlaceNamer(context, repository, FakeLookup(Lookup.Found(twoShops)), judge, zone, later).text(stay = null))
      repository.deletePlaceRef(key)
      // キーがない
      val noKey = FakeLookup(Lookup.Found(twoShops))
      assertEquals("見本の店 a", PlaceNamer(context, repository, noKey, FakeJudge(JudgeAnswer.Failed, enabled = false), zone, later).text())
      assertEquals(false, noKey.besideStation)
      assertTrue(judge.bodies.isEmpty())
    }

  @Test
  fun `駅のそばの短い滞在は、近くの施設を探さずに駅を当てる`() =
    runBlocking {
      val judge = FakeJudge(answered("候補1" to 0.9, "候補2" to 0.1))
      val lookup = FakeLookup(Lookup.Found(listOf(north("st", 100.0, listOf("train_station")))))
      val short = stay.copy(endMs = stay.startMs + 15 * 60_000L)
      assertEquals("見本の店 st", PlaceNamer(context, repository, lookup, judge, zone, later).text(stay = short))
      assertEquals(false, lookup.besideStation)
      assertTrue(judge.bodies.isEmpty())
    }

  @Test
  fun `続いている滞在は Jev に問わず、規則で仮に当てて保存しない`() =
    runBlocking {
      var nowMs = stay.endMs + 5 * 60_000L
      val judge = FakeJudge(answered("候補1" to 0.1, "候補2" to 0.9))
      val lookup = FakeLookup(Lookup.Found(twoShops))
      val namer = PlaceNamer(context, repository, lookup, judge, zone) { nowMs }
      assertEquals("見本の店 a", namer.text())
      assertNull(repository.placeRef(key))
      assertEquals(false, lookup.besideStation)
      // しばらくは Places API を引き直さない
      assertEquals("見本の店 a", namer.text())
      assertEquals(1, lookup.calls)
      assertTrue(judge.bodies.isEmpty())
      // 滞在が終わったあとに開けば、Jev に問って保存する
      nowMs = stay.endMs + 60 * 60_000L
      assertEquals("見本の店 b", namer.text())
      assertEquals("b", repository.placeRef(key))
    }

  @Test
  fun `続いている滞在で問い合わせに失敗したら、覚えずに次に引き直す`() =
    runBlocking {
      val lookup = FakeLookup(Lookup.Failed)
      val namer = PlaceNamer(context, repository, lookup, FakeJudge(JudgeAnswer.Failed), zone) { stay.endMs }
      namer.text()
      namer.text()
      assertEquals(2, lookup.calls)
      assertNull(repository.placeRef(key))
    }

  @Test
  fun `当てる施設がなければ空で保存する`() =
    runBlocking {
      val judge = FakeJudge(JudgeAnswer.Failed)
      PlaceNamer(context, repository, FakeLookup(Lookup.Found(listOf(north("far", 90.0)))), judge, zone, later).text()
      assertEquals("", repository.placeRef(key))
    }

  @Test
  fun `同じ場所に過去に滞在した日数と時間帯を問いに入れる`() =
    runBlocking {
      // 前の日の昼に 20 分いた。滞在の後の点と、遠くの点は数えない
      listOf(at(5, 12, 0), at(5, 12, 20), at(6, 14, 0), at(6, 14, 30)).forEach { repository.addPoint(LocationPoint(it, lat, lon, 10f)) }
      listOf(at(4, 9, 0), at(4, 10, 0)).forEach { repository.addPoint(LocationPoint(it, lat + 0.01, lon, 10f)) }
      val judge = FakeJudge(JudgeAnswer.Failed)
      PlaceNamer(context, repository, FakeLookup(Lookup.Found(twoShops)), judge, zone, later).text()
      assertTrue(judge.bodies.single(), judge.bodies.single().contains(""""past_stays_here":{"days":1,"time_bands":{"昼":1}}"""))
    }

  @Test
  fun `Jev の応答を番号と本文で振り分ける`() {
    val ok = """{"model":"jev-1.14.0","answers":{"place":{"type":"choice","choice":"候補1","confidence":0.9,"probabilities":{"候補1":0.95,"候補2":0.05}}}}"""
    assertEquals(answered("候補1" to 0.95, "候補2" to 0.05), JevClient.answerOf(200, ok))
    assertEquals(JudgeAnswer.Denied, JevClient.answerOf(401, null))
    assertEquals(JudgeAnswer.Denied, JevClient.answerOf(403, null))
    assertEquals(JudgeAnswer.Failed, JevClient.answerOf(429, null))
    assertEquals(JudgeAnswer.Failed, JevClient.answerOf(529, null))
    assertEquals(JudgeAnswer.Failed, JevClient.answerOf(500, null))
    assertEquals(JudgeAnswer.Failed, JevClient.answerOf(0, null))
    assertEquals(JudgeAnswer.Rejected, JevClient.answerOf(400, null))
    assertEquals(JudgeAnswer.Rejected, JevClient.answerOf(422, null))
    // 形の崩れた答え
    assertEquals(JudgeAnswer.Answered(null), JevClient.answerOf(200, "壊れた応答"))
    assertNull(JevClient.probabilitiesOf("""{"answers":{}}"""))
    assertNull(JevClient.probabilitiesOf("""{"answers":{"place":{"type":"noul","noul":0.5}}}"""))
    assertNull(JevClient.probabilitiesOf("""{"answers":{"place":{"type":"choice","probabilities":{"候補1":"多い"}}}}"""))
  }

  @Test
  fun `キーのない Jev は使えない`() {
    assertFalse(JevClient("").available())
    assertTrue(JevClient("x").available())
    assertFalse(NoJudge.available())
    assertEquals(JudgeAnswer.Failed, NoJudge.ask("{}"))
  }
}
