package net.sudame.nikki.ui

/** 開けるアプリがないときなど、失敗しても何もしなくてよい処理を走らせる。 */
inline fun ignoringFailure(block: () -> Unit) {
  runCatching(block).getOrDefault(Unit)
}
