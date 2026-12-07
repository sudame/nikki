package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShownOnlyTest {
  @Test
  fun `画面に出すときだけ中身を取り出せ、文字列にしても中身は出ない`() {
    val name = ShownOnly("見本の喫茶店")
    assertEquals("見本の喫茶店", name.forScreen)
    assertFalse(name.toString().contains("喫茶店"))
    assertFalse("$name".contains("喫茶店"))
  }

  @Test
  fun `中身が同じなら同じものとして扱う`() {
    assertEquals(ShownOnly("会議"), ShownOnly("会議"))
  }
}
