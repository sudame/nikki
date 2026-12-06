package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceNamesTest {
  @Test
  fun `施設名があれば施設名を使う`() {
    val parts = AddressParts(featureName = "東京駅", subLocality = "丸の内", locality = "千代田区")
    assertEquals("東京駅", PlaceNames.pick(parts))
  }

  @Test
  fun `建物名は施設名より先に使う`() {
    val parts = AddressParts(premises = "丸ビル", featureName = "2-4-1")
    assertEquals("丸ビル", PlaceNames.pick(parts))
  }

  @Test
  fun `番地だけの名前は使わず町名にする`() {
    val parts = AddressParts(featureName = "1-2-3", subLocality = "丸の内", locality = "千代田区", thoroughfare = "１丁目")
    assertEquals("千代田区丸の内", PlaceNames.pick(parts))
  }

  @Test
  fun `町名と同じ名前は施設名とみなさない`() {
    val parts = AddressParts(featureName = "丸の内", subLocality = "丸の内", locality = "千代田区")
    assertEquals("千代田区丸の内", PlaceNames.pick(parts))
  }

  @Test
  fun `町名もなければ住所の 1 行から国名と郵便番号を外して使う`() {
    val parts = AddressParts(addressLine = "日本、〒100-0005 東京都千代田区丸の内１丁目")
    assertEquals("東京都千代田区丸の内１丁目", PlaceNames.pick(parts))
  }

  @Test
  fun `何もなければ名前は付けない`() {
    assertNull(PlaceNames.pick(AddressParts()))
  }

  @Test
  fun `近い地点は同じ鍵になる`() {
    assertEquals(PlaceNames.cacheKey(35.68120, 139.76710), PlaceNames.cacheKey(35.68140, 139.76690))
    assertEquals("35681,139767", PlaceNames.cacheKey(35.6812, 139.7671))
  }

  @Test
  fun `施設の鍵は 20m ほど離れると変わる`() {
    assertEquals(PlaceNames.placeKey(35.68120, 139.76710), PlaceNames.placeKey(35.68125, 139.76712))
    assertNotEquals(PlaceNames.placeKey(35.68120, 139.76710), PlaceNames.placeKey(35.68160, 139.76710))
  }
}
