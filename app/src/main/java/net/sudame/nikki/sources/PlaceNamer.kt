package net.sudame.nikki.sources

import android.content.Context
import android.location.Address
import android.location.Geocoder
import kotlinx.coroutines.suspendCancellableCoroutine
import net.sudame.nikki.core.AddressParts
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.data.Repository
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 滞在に名前を付ける。座標と場所 ID は Google のサーバーに送られる。
 *
 * 1. 取り込んだ Google の滞在の場所 ID があれば、その施設の名前（Places API の Place Details）
 * 2. なければ、いちばん近い施設の名前（Places API の Nearby Search）
 * 3. どちらも引けなければ、Geocoder の地名（町名や住所）
 *
 * 一度引いた結果は、引き方ごとに鍵の頭を変えて保存し、同じ場所では問い合わせない。
 * 「施設がなかった」という結果も空文字で保存する。問い合わせに失敗したときだけは保存せず、次に開いたときに引き直す。
 */
class PlaceNamer(
  private val context: Context,
  private val repository: Repository,
  private val places: PlaceLookup,
) {
  suspend fun name(
    latitude: Double,
    longitude: Double,
    placeId: String? = null,
  ): String? {
    if (places.available()) {
      if (placeId != null) cached("pid:$placeId") { places.details(placeId) }?.let { return it }
      cached("near:${PlaceNames.cacheKey(latitude, longitude)}") { places.nearby(latitude, longitude) }?.let { return it }
    }
    return geocoded(latitude, longitude)
  }

  /** 保存した結果か、[lookup] で引いた結果。空文字（施設がない）と失敗は null にする。 */
  private fun cached(
    key: String,
    lookup: () -> String?,
  ): String? {
    val name = repository.geocoded(key) ?: lookup()?.also { repository.saveGeocoded(key, it) }
    return name?.ifBlank { null }
  }

  private suspend fun geocoded(
    latitude: Double,
    longitude: Double,
  ): String? {
    val key = PlaceNames.cacheKey(latitude, longitude)
    repository.geocoded(key)?.let { return it }
    if (!Geocoder.isPresent()) return null
    val name = lookup(latitude, longitude)?.let { PlaceNames.pick(partsOf(it)) } ?: return null
    repository.saveGeocoded(key, name)
    return name
  }

  private suspend fun lookup(
    latitude: Double,
    longitude: Double,
  ): Address? =
    suspendCancellableCoroutine { continuation ->
      Geocoder(context, Locale.JAPAN).getFromLocation(
        latitude,
        longitude,
        1,
        object : Geocoder.GeocodeListener {
          override fun onGeocode(addresses: MutableList<Address>) {
            continuation.resume(addresses.firstOrNull())
          }

          override fun onError(errorMessage: String?) {
            continuation.resume(null)
          }
        },
      )
    }

  private fun partsOf(address: Address) =
    AddressParts(
      featureName = address.featureName,
      premises = address.premises,
      thoroughfare = address.thoroughfare,
      subLocality = address.subLocality,
      locality = address.locality,
      addressLine = if (address.maxAddressLineIndex >= 0) address.getAddressLine(0) else null,
    )
}
