package net.sudame.nikki.sources

import android.content.Context
import android.location.Address
import android.location.Geocoder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import net.sudame.nikki.core.AddressParts
import net.sudame.nikki.core.AutoPick
import net.sudame.nikki.core.AutoPlace
import net.sudame.nikki.core.PastStays
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceCandidates
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.StayFacts
import net.sudame.nikki.data.Repository
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 滞在に名前を付ける。座標と場所 ID は Google のサーバーに送られる。
 *
 * 1. 取り込んだ Google の滞在の場所 ID があれば、その施設の名前
 * 2. なければ、滞在の場所の近くにある施設の名前。どの施設かは規則で選び、決めにくいときだけ Jev に選ばせる（`AutoPlace`）
 * 3. どちらも引けなければ、Geocoder の地名（町名や住所）
 *
 * Places API の規約で、端末に保存してよいのは場所 ID だけである。
 * そのため、滞在の場所がどの施設かは場所 ID で保存し（`place_ref` の表）、名前は開くたびに引く。
 * 名前はアプリを開いている間だけメモリに覚え、同じ施設を何度も問い合わせないようにする。
 * Jev の答えは、選んだ施設の場所 ID として `place_ref` に残すだけで、答えの中身は保存しない。
 */
class PlaceNamer(
  private val context: Context,
  private val repository: Repository,
  private val places: PlaceLookup,
  private val judge: PlaceJudge = NoJudge,
  private val zone: ZoneId = ZoneId.systemDefault(),
  private val now: () -> Long = System::currentTimeMillis,
) {
  /** アプリを開いている間だけ覚える名前。値が null なら、その場所 ID からは名前が引けない。 */
  private val names: MutableMap<String, ShownOnly?> = java.util.Collections.synchronizedMap(mutableMapOf())

  /** キーが使えなかったら、アプリを開いている間は Places API を使わない。 */
  @Volatile private var denied = false

  /** Jev のキーが使えなかったら、アプリを開いている間は Jev に問わない。 */
  @Volatile private var judgeDenied = false

  /** Jev に問うた滞在の場所（`placeKey`）。同じ日を続けて開いても、同じ場所で二度問わない。 */
  private val asked: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

  /** まだ続いている滞在に、規則で仮に当てた施設の場所 ID（空なら施設なし）と、当てた時刻。保存せず、しばらくの間だけ使う。 */
  private val provisional: MutableMap<String, Pair<String, Long>> = java.util.Collections.synchronizedMap(mutableMapOf())

  /**
   * 滞在の名前と、それが Places API から引いたもの（帰属の表示が要る）かどうか。
   * [stay] があれば、近くの施設を規則で決めにくいときに Jev に選ばせる。
   *
   * 呼んだ側が取り消されたら（日を移ったときなど）、次の問い合わせを始める前にやめる。
   * 名前を引くのは 1 つずつなので、取り消した名前引きが続くと、次の日の名前がその後ろで待たされる。
   * 引いた結果を覚える（`names` や `place_ref` に入れる）前にはやめない。やめると、次に開いたときに同じ問い合わせをし直すことになる。
   */
  suspend fun name(
    latitude: Double,
    longitude: Double,
    placeId: String? = null,
    stay: Stay? = null,
  ): PlaceName? {
    stopIfCancelled()
    if (places.available() && !denied) {
      if (placeId != null) (lookupName(placeId) as? Lookup.Found)?.let { return PlaceName(it.value, fromGoogle = true) }
      stopIfCancelled()
      val key = PlaceNames.placeKey(latitude, longitude)
      nearestPlaceId(key, latitude, longitude, stay)?.let { id ->
        stopIfCancelled()
        when (val result = lookupName(id)) {
          is Lookup.Found -> return PlaceName(result.value, fromGoogle = true)

          // 保存した場所 ID の施設が消えていたら、覚えを消す。次に開いたとき、近くの施設を探し直す
          Lookup.None -> repository.deletePlaceRef(key)

          Lookup.Failed, Lookup.Denied -> Unit
        }
      }
    }
    stopIfCancelled()
    return geocoded(latitude, longitude)?.let { PlaceName(ShownOnly(it), fromGoogle = false) }
  }

  private suspend fun stopIfCancelled() = currentCoroutineContext().ensureActive()

  /** 名前付きの場所に覚えた場所 ID から、施設の名前を引く。引けなければ null。 */
  fun nameOf(placeId: String): ShownOnly? {
    if (!places.available() || denied) return null
    return (lookupName(placeId) as? Lookup.Found)?.value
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

  /** 場所 ID から名前を引く。アプリを開いている間は、見つかった名前と、見つからなかったことを覚える。 */
  private fun lookupName(placeId: String): Lookup<ShownOnly> {
    if (names.containsKey(placeId)) return names[placeId]?.let { Lookup.Found(it) } ?: Lookup.None
    val result = places.name(placeId)
    when (result) {
      is Lookup.Found -> names[placeId] = result.value
      Lookup.None -> names[placeId] = null
      Lookup.Failed -> Unit
      Lookup.Denied -> denied = true
    }
    return result
  }

  /** 滞在の場所に当てる施設の場所 ID。保存したものがなければ、近くの施設を引いて選び、保存する。 */
  private fun nearestPlaceId(
    key: String,
    latitude: Double,
    longitude: Double,
    stay: Stay?,
  ): String? {
    repository.placeRef(key)?.let { return it.ifBlank { null } }
    if (stay != null && AutoPlace.isOngoing(stay.endMs, now())) return provisionalPlaceId(key, latitude, longitude)
    val judging = stay != null && judge.available() && !judgeDenied
    val durationMs = stay?.let { it.endMs - it.startMs } ?: 0L
    return when (val result = places.pickCandidates(latitude, longitude, judging && AutoPlace.wantsNearbyBesideStation(durationMs))) {
      // 当てる施設がなかったことも空文字で覚えて、同じ場所では問い合わせない
      // Jev が一時的に答えられなかったときは、規則で仮に当てて保存せず、次に開いたときに問い直す
      is Lookup.Found -> {
        val picked = pick(key, latitude, longitude, result.value, durationMs, stay.takeIf { judging })
        picked.candidate?.placeId.also { if (picked.final) repository.savePlaceRef(key, it.orEmpty()) }
      }

      Lookup.None -> {
        null.also { repository.savePlaceRef(key, "") }
      }

      Lookup.Failed -> {
        null
      }

      Lookup.Denied -> {
        null.also { denied = true }
      }
    }
  }

  /**
   * まだ続いている滞在に当てる施設。長さが決まらないので Jev には問わず、規則で選んで保存しない。
   * 滞在が終わったあとに開いたとき、改めて選んで保存する。開くたびに Places API を引かないよう、[AutoPlace.ONGOING_MS] の間は覚えておく。
   */
  private fun provisionalPlaceId(
    key: String,
    latitude: Double,
    longitude: Double,
  ): String? {
    provisional[key]?.let { (id, atMs) -> if (now() - atMs < AutoPlace.ONGOING_MS) return id.ifBlank { null } }
    val id =
      when (val result = places.pickCandidates(latitude, longitude, withNearbyBesideStation = false)) {
        is Lookup.Found -> PlaceCandidates.best(latitude, longitude, result.value)?.placeId.orEmpty()
        Lookup.None -> ""
        Lookup.Failed -> return null
        Lookup.Denied -> return null.also { denied = true }
      }
    provisional[key] = id to now()
    return id.ifBlank { null }
  }

  /** 候補から当てる施設を選ぶ。規則で決めにくく、[stay] があれば Jev に問う。答えが使えなければ規則で選ぶ。 */
  private fun pick(
    key: String,
    latitude: Double,
    longitude: Double,
    candidates: List<PlaceCandidate>,
    durationMs: Long,
    stay: Stay?,
  ): Picked =
    when (val plan = AutoPlace.decide(latitude, longitude, candidates, durationMs)) {
      is AutoPick.Decided -> Picked(plan.candidate, final = true)
      is AutoPick.Ask -> if (stay == null || !asked.add(key)) Picked(plan.fallback, final = true) else askJudge(key, plan, latitude, longitude, stay)
    }

  /**
   * Jev に問い、答えから施設を選ぶ。答えが使えなければ規則で選ぶ。
   * 通信の失敗や時間切れなど一時的に答えられなかったときだけ、保存しない仮の結果にし、次に開いたときに問い直せるようにする。
   */
  private fun askJudge(
    key: String,
    plan: AutoPick.Ask,
    latitude: Double,
    longitude: Double,
    stay: Stay,
  ): Picked {
    val points = repository.pointsWithin(PastStays.bounds(latitude, longitude), stay.startMs - PastStays.LOOKBACK_MS, stay.startMs)
    val facts = StayFacts(stay.startMs, stay.endMs, zone, PastStays.of(latitude, longitude, points, zone))
    return when (val answer = judge.ask(AutoPlace.request(plan, facts))) {
      is JudgeAnswer.Answered -> Picked(AutoPlace.interpret(plan, answer.probabilities), final = true)
      JudgeAnswer.Rejected -> Picked(plan.fallback, final = true)
      JudgeAnswer.Failed -> Picked(plan.fallback, final = false).also { asked.remove(key) }
      JudgeAnswer.Denied -> Picked(plan.fallback, final = true).also { judgeDenied = true }
    }
  }

  /** 当てる施設と、それを `place_ref` に保存してよいか。 */
  private data class Picked(
    val candidate: PlaceCandidate?,
    val final: Boolean,
  )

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

/**
 * 滞在に付けた名前。[fromGoogle] なら Places API から引いたもので、画面で「Google Maps」の帰属を示す。
 * Google の施設名は保存できないので、保存する処理に渡せない型で持つ。町名や住所も同じ型にそろえる。
 */
data class PlaceName(
  val text: ShownOnly,
  val fromGoogle: Boolean,
)
