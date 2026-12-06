package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class JsonTextTest {
  @Test
  fun `入れ子の値を順序どおりに書く`() {
    val value = linkedMapOf("b" to listOf(1, 2L, 0.5, true, null), "a" to mapOf("c" to "文字"))
    assertEquals("""{"b":[1,2,0.5,true,null],"a":{"c":"文字"}}""", JsonText.write(value))
  }

  @Test
  fun `文字列の特別な文字を逃がす`() {
    assertEquals("\"\\\"\\\\\\n\\r\\t\\u0001\"", JsonText.write("\"\\\n\r\t\u0001"))
  }

  @Test(expected = IllegalArgumentException::class)
  fun `有限でない数は書かない`() {
    JsonText.write(Double.NaN)
  }

  @Test(expected = IllegalArgumentException::class)
  fun `文字列でない鍵は書かない`() {
    JsonText.write(mapOf(1 to "x"))
  }

  @Test(expected = IllegalArgumentException::class)
  fun `知らない型は書かない`() {
    JsonText.write(Any())
  }
}
