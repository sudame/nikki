package net.sudame.nikki.sources

import android.content.Context
import android.location.Address
import android.location.Geocoder
import kotlinx.coroutines.suspendCancellableCoroutine
import net.sudame.nikki.core.AddressParts
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.data.Repository
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 滞在に名前を付ける。座標と場所 ID は Google のサーバーに送られる。
 *
 * 1. 取り込んだ Google の滞在の場所 ID があれば、その施設の名前
 * 2. なければ、滞在の場所のいちばん近くにある施設の名前
 * 3. どちらも引けなければ、Geocoder の地名（町名や住所）
 *
 * Places API の規約で、端末に保存してよいのは場所 ID だけである。
 * そのため、滞在の場所がどの施設かは場所 ID で保存し（`place_ref` の表）、名前は開くたびに引く。
 * 名前はアプリを開いている間だけメモリに覚え、同じ施設を何度も問い合わせないようにする。
 */
class PlaceNamer(
  private val context: Context,
  private val repository: Repository,
  private val places: PlaceLookup,
) {
  /** アプリを開いている間だけ覚える名前。値が null なら、その場所 ID からは名前が引けない。 */
  private val names: MutableMap<String, String?> = java.util.Collections.synchronizedMap(mutableMapOf())

  /** キーが使えなかったら、アプリを開いている間は Places API を使わない。 */
  @Volatile private var denied = false

  suspend fun name(
    latitude: Double,
    longitude: Double,
    placeId: String? = null,
  ): String? {
    if (places.available() && !denied) {
      if (placeId != null) nameOf(placeId)?.let { return it }
      nearestPlaceId(latitude, longitude)?.let { id -> nameOf(id)?.let { return it } }
    }
    return geocoded(latitude, longitude)
  }

  /** 名前を選ぶ候補。問い合わせに失敗したら null。 */
  fun candidates(
    latitude: Double,
    longitude: Double,
  ): List<PlaceCandidate>? {
    if (!places.available() || denied) return null
    return when (val result = places.candidates(latitude, longitude)) {
      is Lookup.Found -> result.value
      Lookup.None -> emptyList()
      Lookup.Failed -> null
      Lookup.Denied -> null.also { denied = true }
    }
  }

  private fun nameOf(placeId: String): String? {
    if (names.containsKey(placeId)) return names[placeId]
    return when (val result = places.name(placeId)) {
      is Lookup.Found -> result.value.also { names[placeId] = it }
      Lookup.None -> null.also { names[placeId] = null }
      Lookup.Failed -> null
      Lookup.Denied -> null.also { denied = true }
    }
  }

  /** 滞在の場所のいちばん近くにある施設の場所 ID。保存したものがなければ引いて保存する。 */
  private fun nearestPlaceId(
    latitude: Double,
    longitude: Double,
  ): String? {
    val key = PlaceNames.placeKey(latitude, longitude)
    repository.placeRef(key)?.let { return it.ifBlank { null } }
    return when (val result = places.nearestPlaceId(latitude, longitude)) {
      is Lookup.Found -> result.value.also { repository.savePlaceRef(key, it) }

      // 近くに施設がなかったことも覚えて、同じ場所では問い合わせない
      Lookup.None -> null.also { repository.savePlaceRef(key, "") }

      Lookup.Failed -> null

      Lookup.Denied -> null.also { denied = true }
    }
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
