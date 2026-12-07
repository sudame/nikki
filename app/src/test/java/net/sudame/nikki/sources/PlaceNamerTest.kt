package net.sudame.nikki.sources

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlaceNamerTest {
  private val context: Context = ApplicationProvider.getApplicationContext()
  private val repository = Repository(Db(context, name = null))

  /** 問い合わせを数える偽物。 */
  private class FakeLookup(
    val names: Map<String, Lookup<ShownOnly>> = emptyMap(),
    var nearby: Lookup<List<PlaceCandidate>> = Lookup.None,
    var candidates: Lookup<List<PlaceCandidate>> = Lookup.None,
    val enabled: Boolean = true,
  ) : PlaceLookup {
    var nameCalls = 0
    var nearbyCalls = 0
    var besideStation: Boolean? = null

    override fun available() = enabled

    override fun name(placeId: String): Lookup<ShownOnly> {
      nameCalls++
      return names[placeId] ?: Lookup.None
    }

    override fun pickCandidates(
      latitude: Double,
      longitude: Double,
      withNearbyBesideStation: Boolean,
    ): Lookup<List<PlaceCandidate>> {
      nearbyCalls++
      besideStation = withNearbyBesideStation
      return nearby
    }

    override fun candidates(
      latitude: Double,
      longitude: Double,
    ) = candidates
  }

  /** 滞在の中心にある、場所 ID だけの施設 1 つ。 */
  private fun one(id: String): Lookup<List<PlaceCandidate>> = Lookup.Found(listOf(PlaceCandidate(ShownOnly(""), 35.68, 139.76, placeId = id)))

  private fun town() = repository.saveGeocoded(PlaceNames.cacheKey(35.68, 139.76), "見本の町")

  private suspend fun PlaceNamer.text(
    latitude: Double,
    longitude: Double,
    placeId: String? = null,
  ) = name(latitude, longitude, placeId)?.text?.forScreen

  @Test
  fun `Places API から引いた名前には帰属の印を付け、町名には付けない`() =
    runBlocking {
      town()
      val google = PlaceNamer(context, repository, FakeLookup(names = mapOf("a" to Lookup.Found(ShownOnly("見本の喫茶店")))))
      assertEquals(PlaceName(ShownOnly("見本の喫茶店"), fromGoogle = true), google.name(35.68, 139.76, "a"))
      val plain = PlaceNamer(context, repository, FakeLookup(enabled = false))
      assertEquals(PlaceName(ShownOnly("見本の町"), fromGoogle = false), plain.name(35.68, 139.76))
    }

  @Test
  fun `保存した場所 ID の施設が消えていたら、覚えを消して次は探し直す`() =
    runBlocking {
      town()
      repository.savePlaceRef(placeKey, "gone")
      val lookup = FakeLookup(names = mapOf("gone" to Lookup.None, "new" to Lookup.Found(ShownOnly("見本の新しい店"))), nearby = one("new"))
      assertEquals("見本の町", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
      assertNull(repository.placeRef(placeKey))
      assertEquals("見本の新しい店", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
    }

  @Test
  fun `名前付きの場所の場所 ID から名前を引く`() {
    val lookup = FakeLookup(names = mapOf("a" to Lookup.Found(ShownOnly("見本の喫茶店"))))
    assertEquals("見本の喫茶店", PlaceNamer(context, repository, lookup).nameOf("a")?.forScreen)
    assertNull(PlaceNamer(context, repository, FakeLookup(enabled = false)).nameOf("a"))
  }

  @Test
  fun `駅が当たれば駅だけを使い、当たらないときや長い滞在では近くの施設も探す`() {
    val station = listOf(PlaceCandidate(ShownOnly(""), 35.68, 139.76, placeId = "station"))
    val cafe = listOf(PlaceCandidate(ShownOnly(""), 35.68, 139.76, placeId = "cafe"))
    var searched = 0
    val nearby = {
      searched++
      Lookup.Found(cafe)
    }
    assertEquals(Lookup.Found(station), PlacesClient.withNearby(Lookup.Found(station), besideStation = false, nearby))
    assertEquals(0, searched)
    assertEquals(Lookup.Found(station + cafe), PlacesClient.withNearby(Lookup.Found(station), besideStation = true, nearby))
    assertEquals(1, searched)
    // 駅がない、または駅が返ってきても選べなかった（None）ときは、近くの施設を探す
    assertEquals(Lookup.Found(cafe), PlacesClient.withNearby(Lookup.None, besideStation = false, nearby))
    assertEquals(2, searched)
    // 失敗やキーの拒否は、そのまま返す（「施設なし」と保存させない）
    assertEquals(Lookup.Failed, PlacesClient.withNearby(Lookup.Failed, besideStation = true, nearby))
    assertEquals(Lookup.Denied, PlacesClient.withNearby(Lookup.Denied, besideStation = true, nearby))
    assertEquals(2, searched)
    // 駅のそばで近くの施設を探して失敗したら、駅だけで決めずに失敗を返す
    assertEquals(Lookup.Failed, PlacesClient.withNearby(Lookup.Found(station), besideStation = true) { Lookup.Failed })
    assertEquals(Lookup.Denied, PlacesClient.withNearby(Lookup.Found(station), besideStation = true) { Lookup.Denied })
    assertEquals(Lookup.Found(station), PlacesClient.withNearby(Lookup.Found(station), besideStation = true) { Lookup.None })
  }

  @Test
  fun `滞在の中心から 150m を超える駅は、駅として扱わない`() {
    val near = PlaceCandidate(ShownOnly(""), 35.68 + 140 / 111_320.0, 139.76, placeId = "near")
    val far = PlaceCandidate(ShownOnly(""), 35.68 + 160 / 111_320.0, 139.76, placeId = "far")
    assertEquals(Lookup.Found(listOf(near)), PlacesClient.withinStationRadius(35.68, 139.76, Lookup.Found(listOf(near, far))))
    // 選べる駅が残らなければ None にし、近くの施設を探させる
    assertEquals(Lookup.None, PlacesClient.withinStationRadius(35.68, 139.76, Lookup.Found(listOf(far))))
    assertEquals(Lookup.Failed, PlacesClient.withinStationRadius(35.68, 139.76, Lookup.Failed))
  }

  @Test
  fun `候補の一覧の頭に、別に探した駅を足す`() {
    val station = PlaceCandidate(ShownOnly("見本の駅"), 35.68, 139.76, placeId = "s")
    val cafe = PlaceCandidate(ShownOnly("見本の喫茶店"), 35.68, 139.76, placeId = "c")
    assertEquals(Lookup.Found(listOf(station, cafe)), PlacesClient.mergeCandidates(Lookup.Found(listOf(station)), Lookup.Found(listOf(cafe))))
    // 駅の問い合わせが失敗しても、近くの一覧は出す
    assertEquals(Lookup.Found(listOf(cafe)), PlacesClient.mergeCandidates(Lookup.Failed, Lookup.Found(listOf(cafe))))
    // 近くの一覧が失敗しても、駅があれば駅だけを出す
    assertEquals(Lookup.Found(listOf(station)), PlacesClient.mergeCandidates(Lookup.Found(listOf(station)), Lookup.Failed))
    assertEquals(Lookup.Failed, PlacesClient.mergeCandidates(Lookup.None, Lookup.Failed))
    assertEquals(Lookup.None, PlacesClient.mergeCandidates(Lookup.None, Lookup.None))
  }

  @Test
  fun `見つかった値を変え、null になれば見つからなかったとする`() {
    assertEquals(Lookup.Found(2), Lookup.Found(1).map { it + 1 })
    assertEquals(Lookup.None, Lookup.Found(1).map { null })
    assertEquals(Lookup.Failed, (Lookup.Failed as Lookup<Int>).map { it + 1 })
    assertEquals(Lookup.Denied, (Lookup.Denied as Lookup<Int>).map { it + 1 })
    assertEquals(Lookup.None, (Lookup.None as Lookup<Int>).map { it + 1 })
  }

  @Test
  fun `応答を番号と本文で振り分ける`() {
    val read: (String) -> String? = { it }
    assertEquals(Lookup.Found("x"), PlacesClient.lookupOf(200, "x", byId = false, read = read))
    // 無効なキーは 400 で返るが、場所 ID の問題ではない
    assertEquals(Lookup.Denied, PlacesClient.lookupOf(400, """{"error": {"details": [{"reason": "API_KEY_INVALID"}]}}""", byId = true, read = read))
    assertEquals(Lookup.Denied, PlacesClient.lookupOf(403, null, byId = false, read = read))
    // 場所 ID で引いたときの 400 と 404 は、その場所 ID の問題
    assertEquals(Lookup.None, PlacesClient.lookupOf(404, null, byId = true, read = read))
    assertEquals(Lookup.None, PlacesClient.lookupOf(400, "{}", byId = true, read = read))
    // 近くを探したときの 400 は、保存しない失敗として扱う
    assertEquals(Lookup.Failed, PlacesClient.lookupOf(400, "{}", byId = false, read = read))
    assertEquals(Lookup.Failed, PlacesClient.lookupOf(500, null, byId = true, read = read))
    assertEquals(Lookup.Failed, PlacesClient.lookupOf(0, null, byId = false, read = read))
  }

  private val placeKey = PlaceNames.placeKey(35.68, 139.76)

  @Test
  fun `場所 ID があれば、その施設の名前を使う`() =
    runBlocking {
      val lookup = FakeLookup(names = mapOf("a" to Lookup.Found(ShownOnly("見本の喫茶店"))))
      assertEquals("見本の喫茶店", PlaceNamer(context, repository, lookup).text(35.68, 139.76, "a"))
      assertEquals(0, lookup.nearbyCalls)
    }

  @Test
  fun `場所 ID がなければ、いちばん近い施設の名前を使い、場所 ID だけを保存する`() =
    runBlocking {
      val lookup = FakeLookup(names = mapOf("b" to Lookup.Found(ShownOnly("見本の公園"))), nearby = one("b"))
      assertEquals("見本の公園", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
      assertEquals("b", repository.placeRef(placeKey))
      // 施設の名前は保存しない（Places API の規約）
      assertNull(repository.geocoded("pid:b"))
    }

  @Test
  fun `保存した場所 ID があれば、近くを探し直さず名前だけを引く`() =
    runBlocking {
      repository.savePlaceRef(placeKey, "b")
      val lookup = FakeLookup(names = mapOf("b" to Lookup.Found(ShownOnly("見本の公園"))))
      assertEquals("見本の公園", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
      assertEquals(0, lookup.nearbyCalls)
    }

  @Test
  fun `名前は開くたびに引くが、アプリを開いている間は覚えておく`() =
    runBlocking {
      val lookup = FakeLookup(names = mapOf("a" to Lookup.Found(ShownOnly("見本の喫茶店"))))
      val namer = PlaceNamer(context, repository, lookup)
      namer.text(35.68, 139.76, "a")
      namer.text(35.68, 139.76, "a")
      assertEquals(1, lookup.nameCalls)
      // アプリを開き直すと、引き直す
      PlaceNamer(context, repository, lookup).text(35.68, 139.76, "a")
      assertEquals(2, lookup.nameCalls)
    }

  @Test
  fun `消えた場所 ID は、アプリを開いている間は引き直さない`() =
    runBlocking {
      town()
      val lookup = FakeLookup(names = mapOf("gone" to Lookup.None))
      val namer = PlaceNamer(context, repository, lookup)
      assertEquals("見本の町", namer.text(35.68, 139.76, "gone"))
      assertEquals("見本の町", namer.text(35.68, 139.76, "gone"))
      assertEquals(1, lookup.nameCalls)
    }

  @Test
  fun `近くに施設がなかったことも覚えて、もう探さない`() =
    runBlocking {
      town()
      val lookup = FakeLookup(nearby = Lookup.None)
      assertEquals("見本の町", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
      assertEquals("見本の町", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
      assertEquals(1, lookup.nearbyCalls)
    }

  @Test
  fun `問い合わせに失敗したときは覚えず、次に引き直す`() =
    runBlocking {
      town()
      val lookup = FakeLookup(names = mapOf("b" to Lookup.Found(ShownOnly("見本の公園"))), nearby = Lookup.Failed)
      assertEquals("見本の町", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
      lookup.nearby = one("b")
      assertEquals("見本の公園", PlaceNamer(context, repository, lookup).text(35.68, 139.76))
    }

  @Test
  fun `キーが使えなければ、アプリを開いている間は Places API を使わない`() =
    runBlocking {
      town()
      val lookup = FakeLookup(nearby = Lookup.Denied)
      val namer = PlaceNamer(context, repository, lookup)
      assertEquals("見本の町", namer.text(35.68, 139.76))
      assertEquals("見本の町", namer.text(35.68, 139.76, "a"))
      assertEquals(1, lookup.nearbyCalls + lookup.nameCalls)
      assertNull(namer.candidates(35.68, 139.76))
    }

  @Test
  fun `キーがなければ Places API を使わない`() =
    runBlocking {
      town()
      val lookup = FakeLookup(nearby = one("b"), enabled = false)
      assertEquals("見本の町", PlaceNamer(context, repository, lookup).text(35.68, 139.76, "a"))
      assertEquals(0, lookup.nearbyCalls + lookup.nameCalls)
    }

  @Test
  fun `候補は、なければ空、失敗したら null`() {
    val found = listOf(PlaceCandidate(ShownOnly("見本の店"), 35.68, 139.76))
    assertEquals(found, PlaceNamer(context, repository, FakeLookup(candidates = Lookup.Found(found))).candidates(35.68, 139.76))
    assertEquals(emptyList<PlaceCandidate>(), PlaceNamer(context, repository, FakeLookup()).candidates(35.68, 139.76))
    assertNull(PlaceNamer(context, repository, FakeLookup(candidates = Lookup.Failed)).candidates(35.68, 139.76))
  }

  @Test
  fun `Places API の応答から名前・場所 ID・候補を取り出す`() {
    assertEquals("見本の喫茶店", PlacesClient.displayNameOf("""{"displayName": {"text": "見本の喫茶店", "languageCode": "ja"}}"""))
    assertNull(PlacesClient.displayNameOf("{}"))
    // 自動で当てる施設を選ぶときは、名前のない候補も種類つきで受け取る
    val unnamed =
      PlacesClient.candidatesOf(
        """{"places": [{"id": "x1", "location": {"latitude": 35.68, "longitude": 139.76}, "types": ["train_station"]}]}""",
        requireName = false,
      )
    assertEquals(listOf("train_station"), unnamed?.single()?.types)
    assertEquals(true, unnamed?.single()?.isStation)
    assertEquals(emptyList<PlaceCandidate>(), PlacesClient.candidatesOf("{}"))
    val candidates =
      PlacesClient.candidatesOf(
        """
        {"places": [
          {"id": "x1", "displayName": {"text": "見本の駅"}, "location": {"latitude": 35.68, "longitude": 139.76},
           "primaryTypeDisplayName": {"text": "駅"}},
          {"id": "x2", "displayName": {"text": "位置のない店"}}
        ]}
        """.trimIndent(),
      )
    assertEquals(listOf(PlaceCandidate(ShownOnly("見本の駅"), 35.68, 139.76, placeId = "x1", type = "駅")), candidates)
    assertNull(PlacesClient.candidatesOf("壊れた応答"))
  }

  @Test
  fun `日を移って取り消されたら、近くの施設を覚えたうえで名前の問い合わせを始めない`() =
    runBlocking {
      lateinit var job: Job
      val lookup =
        object : PlaceLookup by FakeLookup() {
          var nameCalls = 0
          var nearbyCalls = 0

          override fun available() = true

          override fun name(placeId: String): Lookup<ShownOnly> {
            nameCalls++
            return Lookup.Found(ShownOnly("見本の書店"))
          }

          override fun pickCandidates(
            latitude: Double,
            longitude: Double,
            withNearbyBesideStation: Boolean,
          ): Lookup<List<PlaceCandidate>> {
            nearbyCalls++
            // 問い合わせの途中で日を移った
            job.cancel()
            return one("book")
          }
        }
      val namer = PlaceNamer(context, repository, lookup)
      job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { namer.name(35.68, 139.76) }
      job.start()
      job.join()

      assertTrue(job.isCancelled)
      // 近くの施設を探した結果は覚え、次に開いたときに探し直さない
      assertEquals("book", repository.placeRef(placeKey))
      assertEquals(0, lookup.nameCalls)
      assertEquals("見本の書店", namer.text(35.68, 139.76))
      assertEquals(1, lookup.nearbyCalls)
      assertEquals(1, lookup.nameCalls)
    }
}
