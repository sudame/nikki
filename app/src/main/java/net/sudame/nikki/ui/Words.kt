package net.sudame.nikki.ui

import android.icu.text.BreakIterator
import android.icu.util.ULocale
import net.sudame.nikki.core.Format

/**
 * 語の切れ目でだけ折り返す文字列にする。ICU の辞書で語に分け、語の中の字を折り返しを禁じる字でつなぐ（[Format.unbreakable]）。
 * 字ごとに折り返せる日本語の行で、漢字の続く名前が「図書/館」のように語の途中で割れないようにする。
 * 空白はそのまま残し、そこでも折り返せるようにする。1 行に入らない長い語は、描くときにどこかで割れる。
 */
fun gluedWords(text: String): String = gluedWords(text, icuWordBounds(text))

/**
 * [bounds]（0 と末尾を含む、語の切れ目の位置）で分けて [gluedWords] と同じようにつなぐ。
 * カタカナの続く部分と、ラテン文字と数字の続く部分は、[RUN_MAX] 字までなら、切れ目があっても 1 語として扱う。
 * 端末の ICU は辞書でカタカナの連なりを「ソラ」「リエ」のように分けることがあり、分け方が端末によって違うためである。
 * それより長い連なりは 1 行に入らないことがある。つなぐと行の端の、語の切れ目でないところで割れるので、ICU の切れ目を残す。
 */
internal fun gluedWords(
  text: String,
  bounds: List<Int>,
): String {
  val out = StringBuilder(text.length * 2)
  bounds.filterNot { insideShortRun(text, it) }.zipWithNext { start, end ->
    val word = text.substring(start, end)
    out.append(if (word.isBlank()) word else Format.unbreakable(word))
  }
  return out.toString()
}

/**
 * 1 語として扱う連なりの長さの上限。文字を 1.3 倍にした幅 360dp の画面で、タイムラインの滞在の名前の 1 行に入るカタカナの数。
 */
private const val RUN_MAX = 9

/** [at] の前と後ろの字が同じ種類の連なりに入り、その連なりが [RUN_MAX] 字以内か。 */
private fun insideShortRun(
  text: String,
  at: Int,
): Boolean {
  if (at <= 0 || at >= text.length || !sameRun(text[at - 1], text[at])) return false
  var start = at - 1
  while (start > 0 && sameRun(text[start - 1], text[start])) start--
  var end = at + 1
  while (end < text.length && sameRun(text[end - 1], text[end])) end++
  return end - start <= RUN_MAX
}

private fun icuWordBounds(text: String): List<Int> {
  val words = BreakIterator.getWordInstance(ULocale.JAPANESE)
  words.setText(text)
  return generateSequence(words.first()) { words.next().takeIf { it != BreakIterator.DONE } }.toList()
}

/** 2 つの字が、切れ目を置かない同じ種類の連なりに入るか。 */
private fun sameRun(
  a: Char,
  b: Char,
): Boolean = (isKatakana(a) && isKatakana(b)) || (isLatinOrDigit(a) && isLatinOrDigit(b))

/** カタカナ。長音符「ー」と中黒「・」、分かれた濁点・半濁点、半角のカタカナも含む。 */
private fun isKatakana(c: Char): Boolean = c.code in 0x3099..0x309C || c.code in 0x30A0..0x30FF || c.code in 0x31F0..0x31FF || c.code in 0xFF65..0xFF9F

/** ラテン文字と数字。全角も含む。 */
private fun isLatinOrDigit(c: Char): Boolean = c.isDigit() || (c.isLetter() && Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN)
