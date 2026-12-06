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
 * 滞在の座標に地名を付ける。座標は Google のサーバーに送られる。
 * 一度調べた地名は保存して、同じ場所では問い合わせない。
 */
class PlaceNamer(
  private val context: Context,
  private val repository: Repository,
) {
  suspend fun name(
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
