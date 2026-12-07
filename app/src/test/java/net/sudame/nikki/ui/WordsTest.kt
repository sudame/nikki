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
    assertTrue(glued, glued.contains("図⁠書⁠館"))
    // 9 字が 1 語にまとまらず、どこかに折り返せる切れ目が残る
    assertTrue(glued, glued.count { it == '⁠' } < 8)
  }

  @Test
  fun `空白はそのまま残し、絵文字は壊さない`() {
    val name = "喫茶 ☕️ ひだまり"
    val glued = gluedWords(name)
    assertEquals(name, plain(glued))
    assertTrue(glued, glued.contains(" ☕️ "))
  }
}
