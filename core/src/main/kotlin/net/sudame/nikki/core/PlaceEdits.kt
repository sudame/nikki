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
   * 滞在のシートで保存したときの内容。保存するものがなければ null。
   * [typed] は名前の欄、[shown] はシートを開いたときに出ていた名前、[picked] は選んだ候補。
   */
  fun fromSheet(
    typed: String,
    shown: String?,
    picked: PlaceCandidate?,
    separate: Boolean,
  ): PlaceEdit? {
    val name = typed.trim()
    if (name.isEmpty()) return null
    // 自動で付いた名前をそのまま残しただけなら、名前付きの場所は作らない。候補を選んだときは作る
    if (picked == null && name == shown.orEmpty()) return null
    return if (picked?.placeId != null && name == picked.name.forScreen) {
      PlaceEdit(name = "", placeId = picked.placeId, separate = separate)
    } else {
      PlaceEdit(name = name, placeId = null, separate = separate)
    }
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
