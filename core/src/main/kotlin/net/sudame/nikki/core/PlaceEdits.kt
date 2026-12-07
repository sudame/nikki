package net.sudame.nikki.core

/**
 * 場所の名前を変えた内容。
 * [name] が空なら候補から選んだだけで、[placeId] の施設の名前を表示のたびに引く。
 * [separate] なら、当たっていた名前付きの場所は変えず、滞在の中心を新しい場所として登録する。
 */
data class PlaceEdit(
  val name: String,
  val placeId: String?,
  val separate: Boolean,
)

/**
 * 場所の名前の保存のしかたを決める。
 * Places API の規約で、施設の名前は保存できない。候補の名前を変えずに保存するときは、名前ではなく場所 ID を保存する。
 * 本人が名前を書き換えたときだけ、本人の名前として保存する。
 */
object PlaceEdits {
  /**
   * 名前の欄の文字 [typed] から、選んでいる候補を決める。
   * 押した候補 [tapped] の名前と同じなら、その候補を選んでいる。欄を書き換えても、文字を候補の名前に戻せばまた選んだことになる。
   * 開いた時点の名前 [shown] のままなら、何も選んでいない。
   * それ以外で、シートに出ている候補 [candidates] のどれかの名前と同じなら、その候補を選んでいる。
   * 欄に施設の名前を打ち直しても、本人の名前として保存しないためである。
   */
  fun picked(
    typed: String,
    shown: String?,
    tapped: PlaceCandidate?,
    candidates: List<PlaceCandidate>,
  ): PlaceCandidate? {
    val name = typed.trim()
    if (tapped != null && name == tapped.name.forScreen) return tapped
    if (name == shown.orEmpty()) return null
    return candidates.firstOrNull { it.name.forScreen == name }
  }

  /**
   * 滞在のシートで保存したときの内容。保存するものがなければ null。
   * [typed] は名前の欄、[shown] はシートを開いたときに出ていた名前、[tapped] は最後に押した候補（欄を書き換えたあとも残す）、
   * [candidates] はシートに出ている候補。
   */
  fun fromSheet(
    typed: String,
    shown: String?,
    tapped: PlaceCandidate?,
    separate: Boolean,
    candidates: List<PlaceCandidate> = emptyList(),
  ): PlaceEdit? {
    val name = typed.trim()
    if (name.isEmpty()) return null
    val picked = picked(name, shown, tapped, candidates)
    if (picked != null) {
      // 場所 ID がなければ、施設の名前しか残せないので何も保存しない
      val placeId = picked.placeId ?: return null
      return PlaceEdit(name = "", placeId = placeId, separate = separate)
    }
    // 開いた時点の名前のままなら、名前付きの場所は作らない。その名前は Google の施設名のこともある
    if (name == shown.orEmpty()) return null
    return PlaceEdit(name = name, placeId = null, separate = separate)
  }

  /**
   * 名前付きの場所の名前を、場所の一覧で変えたときの新しい場所。変えるものがなければ null。
   * [fetched] は、候補から選んだだけの場所で、場所 ID から引いて出していた名前。
   */
  fun rename(
    place: KnownPlace,
    typed: String,
    fetched: ShownOnly?,
  ): KnownPlace? {
    val name = typed.trim()
    if (name.isEmpty()) return null
    // 候補から選んだだけの場所で、引いた名前のまま保存しても、施設の名前は保存しない
    if (place.name.isBlank() && name == fetched?.forScreen) return null
    if (name == place.name) return null
    return place.copy(name = name)
  }
}
