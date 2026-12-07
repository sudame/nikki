package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarSelectionTest {
  private val saved = mutableListOf<Set<String>?>()
  private val selection = CalendarSelection { saved += it }

  @Test
  fun `読み込んだ選択をそのまま使い、保存はしない`() {
    val token = selection.startLoad()
    assertEquals(setOf("a"), selection.loaded(token, listOf("a", "b"), stored = setOf("a")))
    assertEquals(setOf("a"), selection.chosen)
    assertEquals(emptyList<Set<String>?>(), saved)
  }

  @Test
  fun `選んだカレンダーが一つも端末になければ、すべて出す`() {
    selection.loaded(selection.startLoad(), listOf("a", "b"), stored = setOf("消えた"))
    assertEquals(null, selection.chosen)
  }

  @Test
  fun `チェックを変えると選択を作り直して保存する`() {
    selection.loaded(selection.startLoad(), listOf("a", "b", "c"), stored = null)
    assertEquals(setOf("a", "c"), selection.set("b", shown = false))
    assertEquals(setOf("a"), selection.set("c", shown = false))
    assertEquals(listOf(setOf("a", "c"), setOf("a")), saved)
    assertEquals(setOf("a"), selection.chosen)
  }

  @Test
  fun `読み込みの途中でチェックを変えたら、読み込んだ古い選択で戻さない`() {
    selection.loaded(selection.startLoad(), listOf("a", "b"), stored = null)
    val token = selection.startLoad()
    selection.set("b", shown = false)
    // 読み込みは変える前の保存内容（すべて）を読んでいた
    assertEquals(setOf("a"), selection.loaded(token, listOf("a", "b", "c"), stored = null))
    assertEquals(setOf("a"), selection.chosen)
    // カレンダーの一覧は新しいものを使う
    assertEquals(setOf("a", "c"), selection.set("c", shown = true))
  }

  @Test
  fun `変えたあとに始めた読み込みは使う`() {
    selection.loaded(selection.startLoad(), listOf("a", "b"), stored = null)
    selection.set("b", shown = false)
    val token = selection.startLoad()
    assertEquals(setOf("b"), selection.loaded(token, listOf("a", "b"), stored = setOf("b")))
  }

  @Test
  fun `選んだカレンダーを非表示にしただけなら、ほかのカレンダーを出さないまま`() {
    // 一覧には表示中の a と b だけが並ぶ。選んだ h は非表示だが、端末にはある
    selection.loaded(selection.startLoad(), listOf("a", "b"), stored = setOf("h"), existing = listOf("a", "b", "h"))
    assertEquals(setOf("h"), selection.chosen)
  }

  @Test
  fun `まだ選んでいないときに外すと、非表示のカレンダーは選んだまま残す`() {
    // 一覧には表示中の a と b だけが並ぶ。h は非表示だが端末にあり、表示に戻せば予定が出てほしい
    selection.loaded(selection.startLoad(), listOf("a", "b"), stored = null, existing = listOf("a", "b", "h"))
    assertEquals(setOf("a", "h"), selection.set("b", shown = false))
  }

  @Test
  fun `選んだカレンダーと鍵のぶつかるカレンダーが増えたら、前からある方へ選択を移して保存する`() {
    val before = CalendarEvents.distinctKeys(listOf(3L to "k", 5L to "b"))
    selection.loaded(selection.startLoad(), before.values.toList(), stored = setOf("k", "b"), ids = before)
    assertEquals(emptyList<Set<String>?>(), saved)

    // 鍵 k のカレンダーが行 ID 8 で増えた
    val after = CalendarEvents.distinctKeys(listOf(3L to "k", 5L to "b", 8L to "k"))
    val moved = setOf(after.getValue(3L), "b")
    assertEquals(moved, selection.loaded(selection.startLoad(), after.values.toList(), stored = setOf("k", "b"), ids = after))
    assertEquals(listOf<Set<String>?>(moved), saved)

    // 前からある方を消すと、増えた方が元の鍵 k に戻る。外したままなので出さない
    val left = CalendarEvents.distinctKeys(listOf(5L to "b", 8L to "k"))
    assertEquals(moved, selection.loaded(selection.startLoad(), left.values.toList(), stored = moved, ids = left))
    assertEquals(false, CalendarEvents.reads(left.getValue(8L), null, selection.chosen))
  }

  @Test
  fun `読み込みの途中でチェックを変えたら、選択を移した結果を保存しない`() {
    selection.loaded(selection.startLoad(), listOf("a"), stored = null)
    val token = selection.startLoad()
    selection.set("a", shown = false)
    val keys = CalendarEvents.distinctKeys(listOf(3L to "k", 8L to "k"))
    selection.loaded(token, keys.values.toList(), stored = setOf("k"), ids = keys)
    assertEquals(listOf<Set<String>?>(emptySet()), saved)
  }

  @Test
  fun `増えた方を消したら、移していた選択を元の鍵へ戻して保存する`() {
    val both = CalendarEvents.distinctKeys(listOf(3L to "k", 8L to "k"))
    val left = mapOf(3L to "k")
    assertEquals(setOf("k"), selection.loaded(selection.startLoad(), left.values.toList(), stored = setOf(both.getValue(3L)), ids = left))
    assertEquals(listOf<Set<String>?>(setOf("k")), saved)
  }
}
