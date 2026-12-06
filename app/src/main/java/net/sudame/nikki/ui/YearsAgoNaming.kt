package net.sudame.nikki.ui

/**
 * 走っている名前引きの帳簿。同じ鍵では二重に始めず、取り消した仕事が後から終わっても、今の仕事と取り違えない。
 * [T] は仕事を見分けるもの（コルーチンの Job など）。
 */
internal class NamingJobs<K, T : Any> {
  private val running = HashMap<K, T>()

  /** [key] でまだ走っていなければ [job] を記録して true。走っていれば何もせず false。 */
  @Synchronized
  fun start(
    key: K,
    job: T,
  ): Boolean {
    if (running.containsKey(key)) return false
    running[key] = job
    return true
  }

  /**
   * [job] が終わった。[key] の今の仕事が [job] なら帳簿から外して true。
   * 取り消して帳簿から外した古い仕事なら false で、その結果を画面に反映してはいけない。
   */
  @Synchronized
  fun finish(
    key: K,
    job: T,
  ): Boolean = if (running[key] === job) running.remove(key) != null else false

  /** すべての仕事を帳簿から外して返す。呼んだ側が取り消す。 */
  @Synchronized
  fun clear(): List<T> = running.values.toList().also { running.clear() }
}

/**
 * 引いた結果を [ttlMs] の間だけ覚える。見つからなかった・失敗したこと（null）も覚える。
 * 「1年前」の行を画面に出し入れするたびに、同じ滞在を問い合わせ直さないためである。
 */
internal class TimedMemo<K, V>(
  private val ttlMs: Long,
  private val now: () -> Long,
) {
  private val entries = HashMap<K, Pair<V?, Long>>()

  /** 覚えていれば、その値（null を含む）を [Hit] で返す。覚えていないか古ければ null。 */
  @Synchronized
  fun get(key: K): Hit<V>? {
    val (value, atMs) = entries[key] ?: return null
    if (now() - atMs >= ttlMs) {
      entries.remove(key)
      return null
    }
    return Hit(value)
  }

  @Synchronized
  fun put(
    key: K,
    value: V?,
  ) {
    entries[key] = value to now()
  }

  @Synchronized
  fun clear() = entries.clear()

  data class Hit<V>(
    val value: V?,
  )
}
