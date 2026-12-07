package net.sudame.nikki.ui

import android.icu.text.BreakIterator
import android.icu.util.ULocale
import net.sudame.nikki.core.Format

/**
 * 語の切れ目でだけ折り返す文字列にする。ICU の辞書で語に分け、語の中の字を折り返しを禁じる字でつなぐ（[Format.unbreakable]）。
 * 字ごとに折り返せる日本語の行で、漢字の続く名前が「図書/館」のように語の途中で割れないようにする。
 * 空白はそのまま残し、そこでも折り返せるようにする。1 行に入らない長い語は、描くときにどこかで割れる。
 */
fun gluedWords(text: String): String {
  val words = BreakIterator.getWordInstance(ULocale.JAPANESE)
  words.setText(text)
  val out = StringBuilder(text.length * 2)
  var start = words.first()
  var end = words.next()
  while (end != BreakIterator.DONE) {
    val word = text.substring(start, end)
    out.append(if (word.isBlank()) word else Format.unbreakable(word))
    start = end
    end = words.next()
  }
  return out.toString()
}
