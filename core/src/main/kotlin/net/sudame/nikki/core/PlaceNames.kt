package net.sudame.nikki.core

import kotlin.math.roundToLong

/** Geocoder が返した住所の部品。Android の Address から、使う欄だけを写す。 */
data class AddressParts(
  val featureName: String? = null,
  val premises: String? = null,
  val thoroughfare: String? = null,
  val subLocality: String? = null,
  val locality: String? = null,
  val addressLine: String? = null,
)

object PlaceNames {
  /** 番地だけの名前（「1-2-3」「12」など）。施設名とはみなさない。 */
  private val numberOnly = Regex("^[0-9０-９\\-−－ー丁目番地号の ]+$")
  private val countryAndPostal = Regex("^日本、\\s*(〒\\s*[0-9０-９\\-−－]+\\s*)?")

  /**
   * 滞在に付ける名前を選ぶ。
   * 施設名があればそれを使い、なければ町名、それもなければ住所の 1 行を使う。
   */
  fun pick(parts: AddressParts): String? {
    val town = listOfNotNull(parts.locality, parts.subLocality).distinct().joinToString("").ifBlank { null }
    return listOfNotNull(
      parts.premises?.takeUnless { isNumber(it) },
      parts.featureName?.takeUnless { isNumber(it) || it == parts.thoroughfare || it == parts.subLocality || it == parts.locality },
      listOfNotNull(town, parts.thoroughfare?.takeUnless { isNumber(it) }).joinToString("").ifBlank { null },
      parts.addressLine
        ?.replace(countryAndPostal, "")
        ?.trim()
        ?.ifBlank { null },
    ).firstOrNull()
  }

  private fun isNumber(text: String): Boolean = numberOnly.matches(text.trim())

  /**
   * 地名をしまっておくときの鍵。およそ 100m 四方で同じ鍵になるよう、緯度経度を 0.001 度単位に丸める。
   */
  fun cacheKey(
    latitude: Double,
    longitude: Double,
  ): String = "${(latitude * 1000).roundToLong()},${(longitude * 1000).roundToLong()}"

  /**
   * 滞在がどの施設かを覚えておくときの鍵。およそ 20m 四方で同じ鍵になるよう、緯度経度を 0.0002 度単位に丸める。
   * 町名と違って店は隣り合うので、[cacheKey] より細かく分ける。
   */
  fun placeKey(
    latitude: Double,
    longitude: Double,
  ): String = "${(latitude * 5000).roundToLong()},${(longitude * 5000).roundToLong()}"
}
