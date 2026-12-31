package net.sudame.nikki.ui

import android.icu.text.BreakIterator
import android.icu.util.ULocale
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import net.sudame.nikki.core.Format

/**
 * 語の切れ目でだけ折り返す文字列にする。ICU の辞書で語に分け、語の中の字を折り返しを禁じる字でつなぐ（[Format.unbreakable]）。
 * 字ごとに折り返せる日本語の行で、漢字の続く名前が「図書/館」のように語の途中で割れないようにする。
 * 空白はそのまま残し、そこでも折り返せるようにする。1 行に入らない長い語は、描くときにどこかで割れる。
 * [fits] は、渡した語が描く欄の 1 行に入るかを答える（[LineFit.fits]）。
 */
fun gluedWords(
  text: String,
  fits: (String) -> Boolean,
): String = gluedWords(text, icuWordBounds(text), fits)

/**
 * [bounds]（0 と末尾を含む、語の切れ目の位置）で分けて [gluedWords] と同じようにつなぐ。
 * カタカナの続く部分と、ラテン文字と数字の続く部分は、切れ目があっても 1 語として扱う。
 * 端末の ICU は辞書でカタカナの連なりを「ソラ」「リエ」のように分けることがあり、分け方が端末によって違うためである。
 * ただし、つないだ語が 1 行に入らない（[fits] が false の）ときは、ICU の切れ目を残す。
 * つなぐと行の端の、語の切れ目でないところで割れるためである。
 */
internal fun gluedWords(
  text: String,
  bounds: List<Int>,
  fits: (String) -> Boolean,
): String {
  val dropped = mutableSetOf<Int>()
  runs(text).forEach { run ->
    val inner = bounds.filter { it > run.first && it < run.last + 1 }
    if (inner.isEmpty()) return@forEach
    // ICU が連なりの前後の字まで同じ語に入れていれば、つないだ語はそこまで伸びる
    val from = bounds.lastOrNull { it <= run.first } ?: 0
    val to = bounds.firstOrNull { it > run.last } ?: text.length
    if (fits(text.substring(from, to))) dropped += inner
  }
  // 隣り合う連なりをどちらもつなぐと、2 つを合わせた語になる。それが入らなければ、その語の中の切れ目を戻す
  bounds.filterNot { it in dropped }.zipWithNext().forEach { (start, end) ->
    val inside = dropped.filter { it in start + 1 until end }
    if (inside.isNotEmpty() && !fits(text.substring(start, end))) dropped -= inside.toSet()
  }
  val out = StringBuilder(text.length * 2)
  bounds.filterNot { it in dropped }.zipWithNext().forEach { (start, end) ->
    val word = text.substring(start, end)
    out.append(if (word.isBlank()) word else Format.unbreakable(word))
  }
  return out.toString()
}

/** 同じ種類の字が 2 字以上続くところ。 */
private fun runs(text: String): List<IntRange> {
  val found = mutableListOf<IntRange>()
  var start = 0
  for (i in 1..text.length) {
    if (i < text.length && sameRun(text[i - 1], text[i])) continue
    if (i - start >= 2) found += start until i
    start = i
  }
  return found
}

/**
 * 名前を描く欄の 1 行に、語が入るかを測る。欄の幅は [modifier] を付けた欄を測るときに覚える。
 * 幅は行ごとに違う（今いる滞在の行は、名前の右に「いまここ」が並ぶ）ので、字数で決めずに描く欄で測る。
 * 滞在の行は高さを [androidx.compose.foundation.layout.IntrinsicSize] で測るので、それに答えられない BoxWithConstraints は使わない。
 * 幅を覚えるまでの最初の描画は ICU の切れ目のまま分け、覚えたらつなぎ直す。
 * 一覧の行ごとに作ると行が画面に入るたびに描き直すので、幅の同じ欄どうしで 1 つを使う。
 */
class LineFit(
  private val measurer: TextMeasurer,
  private val style: TextStyle,
) {
  private var width by mutableStateOf<Int?>(null)

  val modifier: Modifier =
    Modifier.layout { measurable, constraints ->
      if (constraints.hasBoundedWidth) width = constraints.maxWidth
      val placeable = measurable.measure(constraints)
      layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

  /** 欄を測る前は、どの語も入らないとみなす。 */
  fun fits(word: String): Boolean {
    val max = width ?: return false
    return measurer.measure(word, style, softWrap = false, maxLines = 1).size.width <= max
  }

  /** 欄の幅。変わったら名前をつなぎ直す。 */
  val key: Int? get() = width
}

@Composable
fun rememberLineFit(
  fontSize: TextUnit,
  fontWeight: FontWeight? = null,
): LineFit {
  val measurer = rememberTextMeasurer()
  val style = LocalTextStyle.current.merge(TextStyle(fontSize = fontSize, fontWeight = fontWeight))
  return remember(measurer, style) { LineFit(measurer, style) }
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
