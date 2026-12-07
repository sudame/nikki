package net.sudame.nikki.ui

import net.sudame.nikki.core.KnownPlace
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StayNamingTest {
  private val today = LocalDate.of(2030, 4, 6)
  private val cafe = NamingKey(today, 1_000L, ongoing = false)
  private val park = NamingKey(today, 2_000L, ongoing = false)
  private val bench = NamingKey(today, 3_000L, ongoing = false)
  private val keys = listOf(cafe, park, bench)

  @Test
  fun `まだ引いていない滞在は引く`() {
    assertEquals(keys, StayNaming().pending(keys, shown = emptySet()))
  }

  @Test
  fun `引き終えて名前が入った滞在と、名前がなかった滞在は、定期の読み直しで何度でも引かない`() {
    val naming = StayNaming()
    naming.finished(cafe, named = true)
    naming.finished(park, named = true)
    naming.finished(bench, named = false)
    val shown = setOf(cafe.startMs, park.startMs)

    assertEquals(emptyList<NamingKey>(), naming.pending(keys, shown))
    assertEquals(emptyList<NamingKey>(), naming.pending(keys, shown))
  }

  @Test
  fun `名前を引く途中で取り消された滞在は、済みにしない`() {
    // cafe を引き終え、park を引いている途中で読み直しが取り消された
    val naming = StayNaming()
    naming.finished(cafe, named = true)

    assertEquals(listOf(park, bench), naming.pending(keys, shown = setOf(cafe.startMs)))
  }

  @Test
  fun `ほかの日から戻って引き終える前に取り消されたら、名前の入っていない滞在を定期の読み直しで引く`() {
    // きょうを開いて全部引き終えた
    val naming = StayNaming()
    naming.finished(cafe, named = true)
    naming.finished(park, named = true)
    naming.finished(bench, named = false)
    // ほかの日へ移って名前が空になり、きょうへ戻った読み直しは cafe を引き終えたところで取り消された
    naming.finished(cafe, named = true)
    val shown = setOf(cafe.startMs)

    // 名前の入っていない park だけを引く。名前がなかった bench は問い直さない
    assertEquals(listOf(park), naming.pending(keys, shown))
    naming.finished(park, named = true)
    assertEquals(emptyList<NamingKey>(), naming.pending(keys, shown + park.startMs))
  }

  @Test
  fun `続いていた滞在が終わったら、1 回だけ引き直す`() {
    val naming = StayNaming()
    val ongoing = cafe.copy(ongoing = true)
    naming.finished(ongoing, named = true)
    // 続いている間の仮の名前は入っている
    val shown = setOf(cafe.startMs)
    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(ongoing), shown))

    assertEquals(listOf(cafe), naming.pending(listOf(cafe), shown))
    naming.finished(cafe, named = true)
    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(cafe), shown))
  }

  @Test
  fun `名前がなかった滞在も、終わったら 1 回だけ引き直す`() {
    val naming = StayNaming()
    naming.finished(cafe.copy(ongoing = true), named = false)

    assertEquals(listOf(cafe), naming.pending(listOf(cafe), shown = emptySet()))
    naming.finished(cafe, named = false)
    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(cafe), shown = emptySet()))
  }

  @Test
  fun `別の日の同じ時刻の滞在とは取り違えない`() {
    val naming = StayNaming()
    naming.finished(cafe, named = false)
    val yesterday = cafe.copy(date = today.minusDays(1))

    assertEquals(listOf(yesterday), naming.pending(listOf(yesterday), shown = emptySet()))
  }

  @Test
  fun `本人が名前を付けた場所を消したら、名前がなかった滞在でも引き直す`() {
    // 本人が名前を付けた滞在は、自動の名前を引かないので「名前がなかった」と覚える
    val home = KnownPlace(1, "架空の家", 35.0, 139.0)
    val naming = StayNaming()
    naming.finished(cafe.copy(place = home), named = false)
    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(cafe.copy(place = home)), shown = emptySet()))

    // 場所を消したあとの読み直しが、引き終える前に定期の読み直しで取り消された
    assertEquals(listOf(cafe), naming.pending(listOf(cafe), shown = emptySet()))
  }

  @Test
  fun `本人が名前を付けた場所を候補から選んだ場所に変えたら、名前がなかった滞在でも引き直す`() {
    val home = KnownPlace(1, "架空の家", 35.0, 139.0)
    val naming = StayNaming()
    naming.finished(cafe.copy(place = home), named = false)

    // 候補を選ぶと、同じ場所の名前を空にして場所 ID を覚える
    val picked = cafe.copy(place = home.copy(name = "", placeId = "架空の場所 ID"))
    assertEquals(listOf(picked), naming.pending(listOf(picked), shown = emptySet()))
  }

  @Test
  fun `続いている滞在は、場所が変わっても定期の読み直しで引き直さない`() {
    // 続いている滞在は点が増えるたびに中心が動き、名前付きの場所の半径を出入りする。そのたびに Places を引かない
    val home = KnownPlace(1, "架空の家", 35.0, 139.0)
    val ongoing = cafe.copy(ongoing = true)
    val naming = StayNaming()
    naming.finished(ongoing.copy(place = home), named = false)

    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(ongoing), shown = emptySet()))
    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(ongoing.copy(place = home)), shown = emptySet()))
    // 終わったら、1 回だけ引き直す
    assertEquals(listOf(cafe), naming.pending(listOf(cafe), shown = emptySet()))
  }

  @Test
  fun `候補から選んだ場所に変えたら、前の自動の名前が入っていても引き直す`() {
    val naming = StayNaming()
    naming.finished(cafe, named = true)
    val shown = setOf(cafe.startMs)
    assertEquals(emptyList<NamingKey>(), naming.pending(listOf(cafe), shown))

    val picked = cafe.copy(place = KnownPlace(2, "", 35.0, 139.0, placeId = "架空の場所 ID"))
    assertEquals(listOf(picked), naming.pending(listOf(picked), shown))
  }

  @Test
  fun `場所を変えてから前の場所に戻したら、前の場所で引いた覚えを使わない`() {
    val y = cafe.copy(place = KnownPlace(2, "", 35.0, 139.0, placeId = "架空の場所 Y"))
    val z = cafe.copy(place = KnownPlace(2, "", 35.0, 139.0, placeId = "架空の場所 Z"))
    val naming = StayNaming()
    naming.finished(y, named = true)
    naming.finished(z, named = true)
    // Z の名前が入ったまま Y に戻し、その読み直しが取り消された
    assertEquals(listOf(y), naming.pending(listOf(y), shown = setOf(cafe.startMs)))
  }
}
