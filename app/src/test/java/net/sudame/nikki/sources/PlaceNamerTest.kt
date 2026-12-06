package net.sudame.nikki.sources

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlaceNamerTest {
  private val context: Context = ApplicationProvider.getApplicationContext()
  private val repository = Repository(Db(context, name = null))

  /** 問い合わせを数える偽物。[detailsName] と [nearbyName] を返す。null は問い合わせの失敗。 */
  private class FakeLookup(
    var detailsName: String? = "",
    var nearbyName: String? = "",
    val enabled: Boolean = true,
  ) : PlaceLookup {
    var detailsCalls = 0
    var nearbyCalls = 0

    override fun available() = enabled

    override fun details(placeId: String): String? {
      detailsCalls++
      return detailsName
    }

    override fun nearby(
      latitude: Double,
      longitude: Double,
    ): String? {
      nearbyCalls++
      return nearbyName
    }
  }

  private fun namer(lookup: FakeLookup) = PlaceNamer(context, repository, lookup)

  @Test
  fun `場所 ID があれば、その施設の名前を使う`() =
    runBlocking {
      val lookup = FakeLookup(detailsName = "見本の喫茶店", nearbyName = "となりの店")
      assertEquals("見本の喫茶店", namer(lookup).name(35.68, 139.76, "place-a"))
      assertEquals(0, lookup.nearbyCalls)
    }

  @Test
  fun `場所 ID がなければ、いちばん近い施設の名前を使う`() =
    runBlocking {
      val lookup = FakeLookup(nearbyName = "見本の公園")
      assertEquals("見本の公園", namer(lookup).name(35.68, 139.76))
      assertEquals(0, lookup.detailsCalls)
    }

  @Test
  fun `場所 ID から名前が引けなければ、近くの施設を探す`() =
    runBlocking {
      val lookup = FakeLookup(detailsName = "", nearbyName = "見本の駅")
      assertEquals("見本の駅", namer(lookup).name(35.68, 139.76, "place-a"))
    }

  @Test
  fun `一度引いた名前は、もう問い合わせない`() =
    runBlocking {
      val lookup = FakeLookup(nearbyName = "見本の公園")
      namer(lookup).name(35.68, 139.76)
      namer(lookup).name(35.68, 139.76)
      assertEquals(1, lookup.nearbyCalls)
    }

  @Test
  fun `近くに施設がなかったことも覚えて、もう問い合わせない`() =
    runBlocking {
      repository.saveGeocoded(PlaceNames.cacheKey(35.68, 139.76), "見本の町")
      val lookup = FakeLookup(nearbyName = "")
      assertEquals("見本の町", namer(lookup).name(35.68, 139.76))
      assertEquals("見本の町", namer(lookup).name(35.68, 139.76))
      assertEquals(1, lookup.nearbyCalls)
    }

  @Test
  fun `問い合わせに失敗したときは覚えず、次に引き直す`() =
    runBlocking {
      repository.saveGeocoded(PlaceNames.cacheKey(35.68, 139.76), "見本の町")
      val lookup = FakeLookup(nearbyName = null)
      assertEquals("見本の町", namer(lookup).name(35.68, 139.76))
      lookup.nearbyName = "見本の公園"
      assertEquals("見本の公園", namer(lookup).name(35.68, 139.76))
    }

  @Test
  fun `キーがなければ Places API を使わない`() =
    runBlocking {
      repository.saveGeocoded(PlaceNames.cacheKey(35.68, 139.76), "見本の町")
      val lookup = FakeLookup(nearbyName = "見本の公園", enabled = false)
      assertEquals("見本の町", namer(lookup).name(35.68, 139.76, "place-a"))
      assertEquals(0, lookup.nearbyCalls + lookup.detailsCalls)
    }

  @Test
  fun `Places API の応答から名前を取り出す`() {
    assertEquals("見本の喫茶店", PlacesClient.displayNameOf("""{"displayName": {"text": "見本の喫茶店", "languageCode": "ja"}}"""))
    assertEquals("", PlacesClient.displayNameOf("{}"))
    assertEquals("見本の駅", PlacesClient.nearestNameOf("""{"places": [{"displayName": {"text": "見本の駅"}}]}"""))
    assertEquals("", PlacesClient.nearestNameOf("{}"))
    assertEquals(null, PlacesClient.nearestNameOf("壊れた応答"))
  }
}
