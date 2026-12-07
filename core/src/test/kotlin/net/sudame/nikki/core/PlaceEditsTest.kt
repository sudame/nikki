package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceEditsTest {
  private val candidate = PlaceCandidate(ShownOnly("見本の店"), 35.68, 139.76, placeId = "x1")

  @Test
  fun `候補を選んで名前を変えなければ、名前ではなく場所 ID を保存する`() {
    assertEquals(PlaceEdit("", "x1", separate = true), PlaceEdits.fromSheet("見本の店", "見本の町", candidate, separate = true))
  }

  @Test
  fun `今の名前と同じ候補を選んでも、場所 ID を保存する`() {
    assertEquals(PlaceEdit("", "x1", separate = false), PlaceEdits.fromSheet("見本の店", "見本の店", candidate, separate = false))
  }

  @Test
  fun `候補を選んでから名前を書き換えたら、本人の名前として保存する`() {
    assertEquals(PlaceEdit("いつもの店", null, separate = false), PlaceEdits.fromSheet(" いつもの店 ", "見本の町", candidate, separate = false))
  }

  @Test
  fun `候補を押したあと欄を書き換えて、候補の名前に戻したら、場所 ID を保存する`() {
    // シートは欄を書き換えても押した候補を覚えておき、欄の文字が候補の名前と同じかで選んだかを決める
    assertEquals(PlaceEdit("", "x1", separate = false), PlaceEdits.fromSheet("見本の店", "見本の町", candidate, separate = false))
    assertEquals(candidate, PlaceEdits.picked("見本の店 ", "見本の町", candidate, emptyList()))
    assertNull(PlaceEdits.picked("見本の店2", "見本の町", candidate, emptyList()))
    assertNull(PlaceEdits.picked("見本の店", "見本の町", null, emptyList()))
  }

  @Test
  fun `欄の文字がシートに出ている候補の名前と同じなら、押していなくても、その候補の場所 ID を保存する`() {
    val other = PlaceCandidate(ShownOnly("見本の公園"), 35.681, 139.761, placeId = "x2")
    // 見本の店を押し、見本の公園を押してから、欄を見本の店に打ち直した
    assertEquals(PlaceEdit("", "x1", separate = false), PlaceEdits.fromSheet("見本の店", "見本の町", other, separate = false, listOf(candidate, other)))
    // 押さずに候補の名前を打った
    assertEquals(PlaceEdit("", "x2", separate = false), PlaceEdits.fromSheet("見本の公園", "見本の町", null, separate = false, listOf(candidate, other)))
  }

  @Test
  fun `開いた時点の名前が候補の名前と同じでも、押していなければ何も選んでいない`() {
    assertNull(PlaceEdits.picked("見本の店", "見本の店", null, listOf(candidate)))
    assertNull(PlaceEdits.fromSheet("見本の店", "見本の店", null, separate = false, listOf(candidate)))
  }

  @Test
  fun `候補を押したあと、開いた時点の名前に戻したら、何も保存しない`() {
    // 開いた時点の名前は Google の施設名のこともある。本人の名前として保存しない
    assertNull(PlaceEdits.fromSheet("見本の喫茶店", "見本の喫茶店", candidate, separate = false))
  }

  @Test
  fun `場所 ID のない候補を変えずに保存しても、施設の名前は保存しない`() {
    val noId = candidate.copy(placeId = null)
    assertNull(PlaceEdits.fromSheet("見本の店", "見本の町", noId, separate = false))
  }

  @Test
  fun `自分で名前を書いたら、本人の名前として保存する`() {
    assertEquals(PlaceEdit("いつもの店", null, separate = true), PlaceEdits.fromSheet("いつもの店", "見本の町", null, separate = true))
  }

  @Test
  fun `欄を開いた時点の名前のまま保存したら、何も保存しない`() {
    // シートは、開いた時点の名前を shown として渡す。開いている間に自動の名前が変わっても、触っていなければ保存しない
    assertNull(PlaceEdits.fromSheet("見本の喫茶店", "見本の喫茶店", null, separate = false))
  }

  @Test
  fun `自動で付いた名前のままなら、何も保存しない`() {
    assertNull(PlaceEdits.fromSheet("見本の町", "見本の町", null, separate = false))
    assertNull(PlaceEdits.fromSheet("  ", "見本の町", candidate, separate = false))
  }

  @Test
  fun `候補から選んだだけの場所を、引いた名前のまま保存しても、施設の名前は保存しない`() {
    val place = KnownPlace(1, "", 35.68, 139.76, placeId = "x1")
    assertNull(PlaceEdits.rename(place, "見本の店", fetched = ShownOnly("見本の店")))
  }

  @Test
  fun `場所の一覧で名前を書き換えたら、本人の名前として保存し、場所 ID は残す`() {
    val place = KnownPlace(1, "", 35.68, 139.76, placeId = "x1")
    assertEquals(place.copy(name = "いつもの店"), PlaceEdits.rename(place, "いつもの店", fetched = ShownOnly("見本の店")))
  }

  @Test
  fun `本人の名前を変えなければ、何も保存しない`() {
    val place = KnownPlace(1, "自宅", 35.68, 139.76)
    assertNull(PlaceEdits.rename(place, " 自宅 ", fetched = null))
    assertNull(PlaceEdits.rename(place, "", fetched = null))
    assertEquals(place.copy(name = "家"), PlaceEdits.rename(place, "家", fetched = null))
  }
}
