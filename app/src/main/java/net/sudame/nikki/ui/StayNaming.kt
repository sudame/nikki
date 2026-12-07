package net.sudame.nikki.ui

import java.time.LocalDate

/** 名前を引く滞在の鍵。[ongoing] は引いたときに続いていたか。 */
internal data class NamingKey(
  val date: LocalDate,
  val startMs: Long,
  val ongoing: Boolean,
)

/**
 * 滞在の名前を引き終えた帳簿。定期の読み直しで、どの滞在を引くかを決める。
 * 引き終えた滞在だけを、名前があったかどうかと一緒に覚える。取り消された名前引きは覚えない。
 * 名前があった滞在は、いま見ている日の名前に入っている間だけ済みとする。別の日へ移ると名前は空になるので、戻ったあとの定期の読み直しで引き直す。
 * 名前がなかった滞在は、引き直さない。Places API や Jev へ 5 分おきに問い直さないためである。
 */
internal class StayNaming {
  private val found = HashMap<NamingKey, Boolean>()

  /** [key] の滞在を引き終えた。[named] は名前があったか。 */
  @Synchronized
  fun finished(
    key: NamingKey,
    named: Boolean,
  ) {
    found[key] = named
  }

  /**
   * 覚えをすべて消す。場所を書き換えたり取り込んだりしたあとに呼ぶ。
   * 本人が名前を付けた滞在は「名前がなかった」と覚えるので、場所を消したあとの読み直しが取り消されると、名前のない行が残るためである。
   */
  @Synchronized
  fun forget() = found.clear()

  /** 定期の読み直しで引く滞在の鍵を、[keys] から選ぶ。[shown] は、いま見ている日の名前に入っている滞在の始まりの時刻。 */
  @Synchronized
  fun pending(
    keys: List<NamingKey>,
    shown: Set<Long>,
  ): List<NamingKey> =
    keys.filter { key ->
      when (found[key]) {
        null -> true
        true -> key.startMs !in shown
        false -> false
      }
    }
}
