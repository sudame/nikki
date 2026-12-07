package net.sudame.nikki.ui

import net.sudame.nikki.core.KnownPlace
import java.time.LocalDate

/**
 * 名前を引く滞在の鍵。[ongoing] は引いたときに続いていたか。[place] は引いたときに当たっていた名前付きの場所。
 * 終わった滞在は、本人が場所を消したり、候補から選んだ場所に変えたりすると、別の鍵になって引き直す。
 * 続いている滞在は、場所が変わっても引き直さない（[StayNaming.pending]）。
 */
internal data class NamingKey(
  val date: LocalDate,
  val startMs: Long,
  val ongoing: Boolean,
  val place: KnownPlace? = null,
)

/**
 * 滞在の名前を引き終えた帳簿。定期の読み直しで、どの滞在を引くかを決める。
 * 引き終えた滞在だけを、名前があったかどうかと一緒に覚える。取り消された名前引きは覚えない。
 * 名前があった滞在は、いま見ている日の名前に入っている間だけ済みとする。別の日へ移ると名前は空になるので、戻ったあとの定期の読み直しで引き直す。
 * 名前がなかった滞在は、引き直さない。Places API や Jev へ 5 分おきに問い直さないためである。
 */
internal class StayNaming {
  /** 滞在ごとに、最後に引き終えたときの鍵と、名前があったか。場所を前の場所に戻したときに、前の覚えを使わないよう 1 つだけ持つ。 */
  private val found = HashMap<NamingKey, Pair<NamingKey, Boolean>>()

  private fun NamingKey.stay() = copy(place = null)

  /** [key] の滞在を引き終えた。[named] は名前があったか。 */
  @Synchronized
  fun finished(
    key: NamingKey,
    named: Boolean,
  ) {
    found[key.stay()] = key to named
  }

  /** 定期の読み直しで引く滞在の鍵を、[keys] から選ぶ。[shown] は、いま見ている日の名前に入っている滞在の始まりの時刻。 */
  @Synchronized
  fun pending(
    keys: List<NamingKey>,
    shown: Set<Long>,
  ): List<NamingKey> =
    keys.filter { key ->
      val (last, named) = found[key.stay()] ?: return@filter true
      when {
        // 続いている滞在は点が増えるたびに中心が動き、名前付きの場所の半径を出入りする。そのたびに Places や Jev へ問い直さない
        !key.ongoing && last != key -> true

        named -> key.startMs !in shown

        else -> false
      }
    }
}
