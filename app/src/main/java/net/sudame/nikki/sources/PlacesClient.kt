package net.sudame.nikki.sources

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** 施設の名前を引くもの。テストでは偽物に差し替える。 */
interface PlaceLookup {
  fun available(): Boolean

  fun details(placeId: String): String?

  fun nearby(
    latitude: Double,
    longitude: Double,
  ): String?
}

/**
 * Places API（New）で施設の名前を引く。座標と場所 ID は Google のサーバーに送られる。
 * API キーは Android アプリに制限してあるので、パッケージ名と署名の SHA-1 をヘッダーで送る。
 */
class PlacesClient(
  private val context: Context,
  private val apiKey: String,
) : PlaceLookup {
  override fun available(): Boolean = apiKey.isNotBlank()

  /** 場所 ID から名前を引く。名前がなければ空文字、問い合わせに失敗したら null。 */
  override fun details(placeId: String): String? {
    val url = "$BASE/places/${URLEncoder.encode(placeId, "UTF-8")}?languageCode=ja"
    return request(url, fieldMask = "displayName", body = null)?.let(::displayNameOf)
  }

  /** 地点のいちばん近くにある施設の名前を引く。近くに施設がなければ空文字、問い合わせに失敗したら null。 */
  override fun nearby(
    latitude: Double,
    longitude: Double,
  ): String? {
    val body =
      JSONObject()
        .put("maxResultCount", 1)
        .put("rankPreference", "DISTANCE")
        .put("languageCode", "ja")
        .put(
          "locationRestriction",
          JSONObject().put(
            "circle",
            JSONObject()
              .put("center", JSONObject().put("latitude", latitude).put("longitude", longitude))
              .put("radius", NEARBY_RADIUS_M),
          ),
        )
    return request("$BASE/places:searchNearby", fieldMask = "places.displayName", body = body.toString())?.let(::nearestNameOf)
  }

  private fun request(
    url: String,
    fieldMask: String,
    body: String?,
  ): String? {
    val connection = URL(url).openConnection() as HttpURLConnection
    return try {
      connection.connectTimeout = TIMEOUT_MS
      connection.readTimeout = TIMEOUT_MS
      connection.setRequestProperty("X-Goog-Api-Key", apiKey)
      connection.setRequestProperty("X-Goog-FieldMask", fieldMask)
      connection.setRequestProperty("X-Android-Package", context.packageName)
      certSha1()?.let { connection.setRequestProperty("X-Android-Cert", it) }
      if (body != null) {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray()) }
      }
      if (connection.responseCode != HttpURLConnection.HTTP_OK) {
        // 本文には問い合わせた内容が入りうるので、ログには状態の番号だけを出す
        Log.w(TAG, "Places API が ${connection.responseCode} を返した")
        return null
      }
      connection.inputStream.bufferedReader().use { it.readText() }
    } catch (e: IOException) {
      Log.w(TAG, "Places API に問い合わせられなかった", e)
      null
    } finally {
      connection.disconnect()
    }
  }

  private fun certSha1(): String? =
    runCatching {
      val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
      val signer = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
      MessageDigest.getInstance("SHA-1").digest(signer.toByteArray()).joinToString("") { "%02X".format(it) }
    }.getOrNull()

  companion object {
    private const val TAG = "PlacesClient"
    private const val BASE = "https://places.googleapis.com/v1"
    private const val TIMEOUT_MS = 10_000

    /** 滞在の中心からこの半径の中で、いちばん近い施設を探す。滞在の判定の半径（100m）より狭くする。 */
    private const val NEARBY_RADIUS_M = 60.0

    /** Place Details の応答から名前を取り出す。名前がなければ空文字、読めなければ null。 */
    fun displayNameOf(json: String): String? =
      runCatching {
        JSONObject(json)
          .optJSONObject("displayName")
          ?.optString("text")
          .orEmpty()
          .trim()
      }.getOrNull()

    /** Nearby Search の応答から、いちばん近い施設の名前を取り出す。施設がなければ空文字、読めなければ null。 */
    fun nearestNameOf(json: String): String? =
      runCatching {
        val places: JSONArray = JSONObject(json).optJSONArray("places") ?: JSONArray()
        places
          .optJSONObject(0)
          ?.optJSONObject("displayName")
          ?.optString("text")
          .orEmpty()
          .trim()
      }.getOrNull()
  }
}
