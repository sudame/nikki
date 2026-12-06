package net.sudame.nikki.sources

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import net.sudame.nikki.core.Geo
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceCandidates
import net.sudame.nikki.core.ShownOnly
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** Places API への問い合わせの結果。 */
sealed interface Lookup<out T> {
  data class Found<T>(
    val value: T,
  ) : Lookup<T>

  /** 見つからなかった。引き直しても同じなので、覚えておいてよい。 */
  data object None : Lookup<Nothing>

  /** 通信の失敗など。あとで引き直す。 */
  data object Failed : Lookup<Nothing>

  /** キーが使えない（403）。アプリを開いている間は、Places API を使わない。 */
  data object Denied : Lookup<Nothing>

  /** 見つかった値を変える。変えた結果が null なら見つからなかったとする。 */
  fun <R> map(transform: (T) -> R?): Lookup<R> =
    when (this) {
      is Found -> transform(value)?.let { Found(it) } ?: None
      None -> None
      Failed -> Failed
      Denied -> Denied
    }
}

/** 施設の名前を引くもの。テストでは偽物に差し替える。 */
interface PlaceLookup {
  fun available(): Boolean

  /** 場所 ID から名前を引く。名前は保存できないので、保存する処理に渡せない型で返す。 */
  fun name(placeId: String): Lookup<ShownOnly>

  /**
   * 滞在に自動で当てる施設の候補を引く。名前は引かず、場所 ID・位置・種類だけを受け取る。
   * 近くに駅があれば駅だけを返す。[withNearbyBesideStation] なら、駅があっても近くの施設を足す。
   */
  fun pickCandidates(
    latitude: Double,
    longitude: Double,
    withNearbyBesideStation: Boolean,
  ): Lookup<List<PlaceCandidate>>

  /** 地点の近くの店や施設を、名前を選ぶ候補として引く。 */
  fun candidates(
    latitude: Double,
    longitude: Double,
  ): Lookup<List<PlaceCandidate>>
}

/**
 * Places API（New）で施設の名前を引く。座標と場所 ID は Google のサーバーに送られる。
 * API キーは Android アプリに制限してあるので、パッケージ名と署名の SHA-1 をヘッダーで送る。
 *
 * Places API の規約で、端末に保存してよいのは場所 ID だけである。名前や候補はここで返すだけにし、保存しない。
 */
class PlacesClient(
  private val context: Context,
  private val apiKey: String,
) : PlaceLookup {
  override fun available(): Boolean = apiKey.isNotBlank()

  override fun name(placeId: String): Lookup<ShownOnly> =
    request("$BASE/places/${URLEncoder.encode(placeId, "UTF-8")}?languageCode=ja", "displayName", null)
      .parse(byId = true) { json -> displayNameOf(json)?.let(::ShownOnly) }

  override fun pickCandidates(
    latitude: Double,
    longitude: Double,
    withNearbyBesideStation: Boolean,
  ): Lookup<List<PlaceCandidate>> {
    // 大きな駅の構内には店が多く、近い順の一覧に駅が入らないことがある。駅だけを先に探す
    // 検索の円の縁にある駅は、滞在の中心からの距離で測ると 150m を超えることがある。選べない駅しかなければ、近くの施設を探す
    val stations = withinStationRadius(latitude, longitude, searchStations(latitude, longitude, PICK_FIELDS))
    // どれを当てるかは :core の AutoPlace が決める
    return withNearby(stations, withNearbyBesideStation) {
      request(
        "$BASE/places:searchNearby",
        PICK_FIELDS,
        nearbyBody(latitude, longitude, NEAREST_COUNT, PlaceCandidates.NEAREST_RADIUS_M),
      ).parse { json -> candidatesOf(json, requireName = false)?.takeIf { it.isNotEmpty() } }
    }
  }

  override fun candidates(
    latitude: Double,
    longitude: Double,
  ): Lookup<List<PlaceCandidate>> {
    val fields = "places.id,places.displayName,places.location,places.types,places.primaryTypeDisplayName"
    val nearby =
      request("$BASE/places:searchNearby", fields, nearbyBody(latitude, longitude, CANDIDATE_COUNT, CANDIDATE_RADIUS_M))
        .parse { json -> candidatesOf(json)?.takeIf { it.isNotEmpty() } }
    // 駅は近い順の一覧から漏れやすいので、別に探して足す
    return mergeCandidates(searchStations(latitude, longitude, fields), nearby)
  }

  /** [PlaceCandidates.STATION_RADIUS_M] 以内の鉄道の駅。近くになければ None。 */
  private fun searchStations(
    latitude: Double,
    longitude: Double,
    fields: String,
  ): Lookup<List<PlaceCandidate>> =
    request(
      "$BASE/places:searchNearby",
      fields,
      nearbyBody(latitude, longitude, STATION_COUNT, PlaceCandidates.STATION_RADIUS_M, PlaceCandidate.STATION_TYPES),
    ).parse { json -> candidatesOf(json, requireName = false)?.filter { it.placeId != null }?.takeIf { it.isNotEmpty() } }

  private fun nearbyBody(
    latitude: Double,
    longitude: Double,
    count: Int,
    radiusM: Double,
    includedTypes: List<String> = emptyList(),
  ): String =
    JSONObject()
      .put("maxResultCount", count)
      .put("rankPreference", "DISTANCE")
      .put("languageCode", "ja")
      .apply { if (includedTypes.isNotEmpty()) put("includedTypes", JSONArray(includedTypes)) }
      .put(
        "locationRestriction",
        JSONObject().put(
          "circle",
          JSONObject()
            .put("center", JSONObject().put("latitude", latitude).put("longitude", longitude))
            .put("radius", radiusM),
        ),
      ).toString()

  /** 応答の番号と本文。通信に失敗したら番号は 0。 */
  private class Response(
    val code: Int,
    val body: String?,
  ) {
    /** 本文を [read] で読む。振り分けは [lookupOf] が決める。 */
    fun <T> parse(
      byId: Boolean = false,
      read: (String) -> T?,
    ): Lookup<T> = lookupOf(code, body, byId, read)
  }

  private fun request(
    url: String,
    fieldMask: String,
    body: String?,
  ): Response {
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
      val code = connection.responseCode
      if (code != HttpURLConnection.HTTP_OK) {
        // 本文には問い合わせた内容が入りうるので、ログには番号だけを出す。本文はキーの問題かどうかを見分けるのにだけ使う
        Log.w(TAG, "Places API が $code を返した")
        return Response(code, connection.errorStream?.bufferedReader()?.use { it.readText() })
      }
      Response(code, connection.inputStream.bufferedReader().use { it.readText() })
    } catch (e: IOException) {
      Log.w(TAG, "Places API に問い合わせられなかった", e)
      Response(0, null)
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

    /** 自動で当てる施設の候補の数。Jev に選ばせるときの候補にもなるので、AutoPlace.MAX_OPTIONS より少し多めに受け取る。 */
    private const val NEAREST_COUNT = 10

    /** 自動で当てる施設を選ぶのに要る欄。名前は要らない。 */
    private const val PICK_FIELDS = "places.id,places.location,places.types,places.primaryType"

    /** 駅だけを探すときに受け取る数。いちばん近い駅がほしいだけなので少なくてよい。 */
    private const val STATION_COUNT = 3

    /** 名前を選ぶ候補は、滞在の判定の半径より少し広く探す。滞在の中心が実際の場所からずれていても、候補に入るようにする。 */
    private const val CANDIDATE_RADIUS_M = 150.0
    private const val CANDIDATE_COUNT = 10

    /**
     * 駅を探した結果に、[nearby] で探した近くの施設を足す。
     * 駅が見つかったときは、[besideStation] のときだけ近くの施設も探す。駅が見つからなかったとき（None）は必ず探す。
     * 駅の問い合わせの失敗やキーの拒否は、そのまま返して保存させない。駅を探せないまま近くの施設を当てると、駅を優先する規則が崩れるためである。
     * 駅のそばで近くの施設を探して失敗したときも、そのまま返す。駅だけで決めて保存すると、その場所では二度と施設を候補にできないためである。
     */
    fun withNearby(
      stations: Lookup<List<PlaceCandidate>>,
      besideStation: Boolean,
      nearby: () -> Lookup<List<PlaceCandidate>>,
    ): Lookup<List<PlaceCandidate>> =
      when (stations) {
        Lookup.Failed, Lookup.Denied -> {
          stations
        }

        is Lookup.Found -> {
          if (!besideStation) {
            stations
          } else {
            when (val found = nearby()) {
              Lookup.Failed, Lookup.Denied -> found
              else -> mergeCandidates(stations, found)
            }
          }
        }

        Lookup.None -> {
          nearby()
        }
      }

    /** 駅のうち、滞在の中心から [PlaceCandidates.STATION_RADIUS_M] 以内のものだけを残す。残らなければ None。 */
    fun withinStationRadius(
      latitude: Double,
      longitude: Double,
      stations: Lookup<List<PlaceCandidate>>,
    ): Lookup<List<PlaceCandidate>> =
      stations.map { list ->
        list.filter { Geo.distanceM(latitude, longitude, it.latitude, it.longitude) <= PlaceCandidates.STATION_RADIUS_M }.takeIf { it.isNotEmpty() }
      }

    /**
     * 候補の一覧に、別に探した駅を頭に足す。駅の問い合わせが失敗しても、近くの一覧は出す。
     * 近くの一覧が失敗したときは、駅が見つかっていれば駅だけを出す。
     */
    fun mergeCandidates(
      stations: Lookup<List<PlaceCandidate>>,
      nearby: Lookup<List<PlaceCandidate>>,
    ): Lookup<List<PlaceCandidate>> {
      val found = (stations as? Lookup.Found)?.value.orEmpty()
      return when {
        nearby is Lookup.Found -> Lookup.Found(found + nearby.value)
        found.isNotEmpty() -> Lookup.Found(found)
        else -> nearby
      }
    }

    /**
     * 応答の番号と本文を、問い合わせの結果に振り分ける。通信に失敗したときの番号は 0。
     * [byId] は場所 ID で引いたときに true。そのときだけ、400 と 404 を「その場所 ID は引き直しても直らない」とみなす。
     */
    fun <T> lookupOf(
      code: Int,
      body: String?,
      byId: Boolean,
      read: (String) -> T?,
    ): Lookup<T> {
      val keyRejected =
        code == HttpURLConnection.HTTP_FORBIDDEN ||
          // 無効なキーにも 400 が返る。キーの問題なら、どの問い合わせも通らない
          (code == HttpURLConnection.HTTP_BAD_REQUEST && body?.contains("API_KEY") == true)
      return when {
        code == HttpURLConnection.HTTP_OK && body != null -> read(body)?.let { Lookup.Found(it) } ?: Lookup.None

        keyRejected -> Lookup.Denied

        // 消えた場所 ID（404）や形の違う場所 ID（400）は、引き直しても直らない
        byId && (code == HttpURLConnection.HTTP_NOT_FOUND || code == HttpURLConnection.HTTP_BAD_REQUEST) -> Lookup.None

        else -> Lookup.Failed
      }
    }

    /** Place Details の応答から名前を取り出す。名前がなければ null。 */
    fun displayNameOf(json: String): String? =
      runCatching {
        JSONObject(json)
          .optJSONObject("displayName")
          ?.optString("text")
          ?.trim()
          ?.takeIf { it.isNotEmpty() }
      }.getOrNull()

    /**
     * Nearby Search の応答から候補を取り出す。読めなければ null。
     * [requireName] が false なら、名前のない候補も残す（自動で当てる施設を選ぶときは場所 ID と種類だけを受け取る）。
     */
    fun candidatesOf(
      json: String,
      requireName: Boolean = true,
    ): List<PlaceCandidate>? =
      runCatching {
        val places = JSONObject(json).optJSONArray("places") ?: JSONArray()
        (0 until places.length()).mapNotNull { i ->
          val place = places.optJSONObject(i) ?: return@mapNotNull null
          val name =
            place
              .optJSONObject("displayName")
              ?.optString("text")
              ?.trim()
              .orEmpty()
          val location = place.optJSONObject("location") ?: return@mapNotNull null
          if ((requireName && name.isEmpty()) || !location.has("latitude") || !location.has("longitude")) return@mapNotNull null
          val types = place.optJSONArray("types") ?: JSONArray()
          PlaceCandidate(
            name = ShownOnly(name),
            latitude = location.getDouble("latitude"),
            longitude = location.getDouble("longitude"),
            placeId = place.optString("id").takeIf { it.isNotEmpty() },
            types = (0 until types.length()).map { types.optString(it) },
            type = place.optJSONObject("primaryTypeDisplayName")?.optString("text")?.takeIf { it.isNotBlank() },
            primaryType = place.optString("primaryType").takeIf { it.isNotBlank() },
          )
        }
      }.getOrNull()
  }
}
