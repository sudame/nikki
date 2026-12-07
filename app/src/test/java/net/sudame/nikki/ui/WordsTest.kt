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
  private fun plain(text: String) = text.replace("⁠", "").replace(' ', ' ')

  @Test
  fun `漢字の続く名前は語の中だけをつなぎ、語の切れ目では折り返せる`() {
    val glued = gluedWords("架空県立中央図書館")
    assertEquals("架空県立中央図書館", plain(glued))
    // 「中央」と「図書館」の間では折り返せ、語の中では折り返さない
    assertTrue(glued, glued.contains("中⁠央図⁠書⁠館"))
  }

  @Test
  fun `空白はそのまま残し、絵文字は壊さない`() {
    val name = "喫茶 ☕️ ひだまり"
    val glued = gluedWords(name)
    assertEquals(name, plain(glued))
    assertTrue(glued, glued.contains(" ☕️ "))
  }

  @Test
  fun `ZWJ でつないだ絵文字は語の中でも切れ目でも割らない`() {
    // ZWJ の後ろが BMP の字の黒猫、全部サロゲートペアの家族、肌の色を変えた手
    listOf("\uD83D\uDC08\u200D\u2B1B", "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67", "\uD83D\uDC4D\uD83C\uDFFD").forEach { emoji ->
      listOf(emoji, "架空${emoji}図書館", "喫茶 $emoji 部屋", "ひだまりと${emoji}のいる部屋").forEach { name ->
        val glued = gluedWords(name)
        assertEquals(name, plain(glued))
        // 絵文字の中の字の間に WORD JOINER を挟まない
        assertTrue(glued, glued.contains(emoji))
      }
    }
  }
}
