package net.sudame.nikki.ui

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WordsTest {
  /** どの語も 1 行に入る欄。 */
  private val all: (String) -> Boolean = { true }

  /** 9 字までの語が 1 行に入る欄。 */
  private val nine: (String) -> Boolean = { it.length <= 9 }

  private fun plain(text: String) = text.replace("⁠", "").replace(' ', ' ')

  @Test
  fun `漢字の続く名前は語の中だけをつなぎ、語の切れ目では折り返せる`() {
    val glued = gluedWords("架空県立中央図書館", all)
    assertEquals("架空県立中央図書館", plain(glued))
    // 「中央」と「図書館」の間では折り返せ、語の中では折り返さない
    assertTrue(glued, glued.contains("中⁠央図⁠書⁠館"))
  }

  @Test
  fun `端末の ICU がカタカナの連なりを分けても、カタカナの続く部分は割らない`() {
    // 実機の ICU は辞書でカタカナの連なりを語に分けることがある。その分け方を切れ目で渡す
    val name = "架空ソラリエ・ノクタン館"
    val glued = gluedWords(name, listOf(0, 2, 4, 6, 7, 9, 11, 12), all)
    assertEquals(name, plain(glued))
    assertTrue(glued, glued.contains("ソ\u2060ラ\u2060リ\u2060エ\u2060・\u2060ノ\u2060ク\u2060タ\u2060ン"))
    // 漢字とカタカナの間の切れ目は残す
    assertTrue(glued, glued.contains("空ソ"))
    assertTrue(glued, glued.contains("ン館"))
  }

  @Test
  fun `1 行に入らないほど長いカタカナの連なりは、ICU の切れ目で折り返せる`() {
    val name = "ノクタンミルフォレスタ"
    val glued = gluedWords(name, listOf(0, 4, 6, 11), nine)
    assertEquals("ノ\u2060ク\u2060タ\u2060ンミ\u2060ルフ\u2060ォ\u2060レ\u2060ス\u2060タ", glued)
  }

  @Test
  fun `つなぐのは 1 行に入る連なりだけで、入らなければ ICU の切れ目を残す`() {
    assertEquals("ノ\u2060ク\u2060タ\u2060ン\u2060ミ\u2060ル\u2060フ\u2060ォ\u2060レ", gluedWords("ノクタンミルフォレ", listOf(0, 4, 9), nine))
    assertEquals("ノ\u2060ク\u2060タ\u2060ンミ\u2060ル\u2060フ\u2060ォ\u2060レ\u2060ス", gluedWords("ノクタンミルフォレス", listOf(0, 4, 10), nine))
  }

  @Test
  fun `ICU が漢字とカタカナを 1 語にしていれば、その語ごと 1 行に入るかを確かめる`() {
    val asked = mutableListOf<String>()
    val glued =
      gluedWords("架空ソラリエ・ノクタン館", listOf(0, 4, 6, 12)) {
        asked += it
        nine(it)
      }
    assertEquals(listOf("架空ソラリエ・ノクタン館"), asked)
    // 12 字の語になって入らないので、ICU の切れ目を残す
    assertTrue(glued, glued.contains("ラリ"))
    assertTrue(glued, glued.contains("エ・"))
  }

  @Test
  fun `隣り合う連なりをつないだ語が入らなければ、その中の切れ目を戻す`() {
    val six: (String) -> Boolean = { it.length <= 6 }
    assertEquals("ソ\u2060ラリ\u2060エ\u2060A\u2060BC\u2060D", gluedWords("ソラリエABCD", listOf(0, 2, 6, 8), six))
  }

  @Test
  fun `欄を測る前は、ICU の切れ目のまま分ける`() {
    assertEquals("ソ\u2060ラリ\u2060エ", gluedWords("ソラリエ", listOf(0, 2, 4)) { false })
  }

  @Test
  fun `半角のカタカナと分かれた濁点も連なりに入れる`() {
    assertEquals("ｿ\u2060ﾗ\u2060ﾘ\u2060ｴ", gluedWords("ｿﾗﾘｴ", listOf(0, 2, 4), all))
    // 「グランデ」を濁点を分けて書いたもの
    val name = "ク\u3099ランテ\u3099"
    assertEquals("ク\u3099\u2060ラ\u2060ン\u2060テ\u3099", gluedWords(name, listOf(0, 2, 6), all))
  }

  @Test
  fun `ラテン文字とカタカナが隣り合うところでは ICU の切れ目を残す`() {
    assertEquals("L\u2060u\u2060m\u2060oソ\u2060ラ", gluedWords("Lumoソラ", listOf(0, 4, 6), all))
  }

  @Test
  fun `ラテン文字と数字の続く部分は割らず、空白では折り返せる`() {
    val name = "Cafe24 ＡＢ12号館"
    val glued = gluedWords(name, listOf(0, 4, 6, 7, 9, 11, 12, 13), all)
    assertEquals(name, plain(glued))
    assertTrue(glued, glued.contains("C\u2060a\u2060f\u2060e\u20602\u20604 "))
    assertTrue(glued, glued.contains(" Ａ\u2060Ｂ\u20601\u20602号"))
  }

  @Test
  fun `漢字とひらがなは ICU の切れ目のまま分ける`() {
    val glued = gluedWords("中央のひろば", listOf(0, 2, 3, 6), all)
    assertEquals("中\u2060央のひ\u2060ろ\u2060ば", glued)
  }

  @Test
  fun `空白はそのまま残し、絵文字は壊さない`() {
    val name = "喫茶 ☕️ ひだまり"
    val glued = gluedWords(name, all)
    assertEquals(name, plain(glued))
    assertTrue(glued, glued.contains(" ☕️ "))
  }

  @Test
  fun `ZWJ でつないだ絵文字は語の中でも切れ目でも割らない`() {
    // ZWJ の後ろが BMP の字の黒猫、全部サロゲートペアの家族、肌の色を変えた手
    listOf("\uD83D\uDC08\u200D\u2B1B", "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67", "\uD83D\uDC4D\uD83C\uDFFD").forEach { emoji ->
      listOf(emoji, "架空${emoji}図書館", "喫茶 $emoji 部屋", "ひだまりと${emoji}のいる部屋").forEach { name ->
        val glued = gluedWords(name, all)
        assertEquals(name, plain(glued))
        // 絵文字の中の字の間に WORD JOINER を挟まない
        assertTrue(glued, glued.contains(emoji))
      }
    }
  }
}
