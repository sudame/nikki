package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StayDetectorTest {
  @Test
  fun `点がなければ区間もない`() {
    assertEquals(emptyList<Segment>(), StayDetector.segments(emptyList()))
  }

  @Test
  fun `同じ場所に 10 分以上いたら滞在になる`() {
    val segments = StayDetector.segments(still(at(9), at(9, 10)))
    val stay = segments.single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(9, 10), stay.endMs)
  }

  @Test
  fun `10 分に満たなければ滞在にならず移動になる`() {
    val segments = StayDetector.segments(still(at(9), at(9, 9)))
    assertTrue(segments.single() is Move)
  }

  @Test
  fun `滞在と滞在の間は移動になり、端がつながる`() {
    val points = still(at(8), at(9)) + walk(at(9), at(9, 20), 0.0, 3000.0) + still(at(9, 20), at(10), northM = 3000.0)
    val segments = StayDetector.segments(points)

    assertEquals(listOf(Stay::class, Move::class, Stay::class), segments.map { it::class })
    val (home, move, office) = segments
    assertEquals(at(9), home.endMs)
    assertEquals(at(9), move.startMs)
    assertEquals(at(9, 20), move.endMs)
    assertEquals(at(9, 20), office.startMs)
    // 経路は前後の滞在の端の点を含むので、道のりは 3000m ほどになる
    assertEquals(3000.0, (move as Move).distanceM, 5.0)
  }

  @Test
  fun `最初の滞在の前と最後の滞在の後の点は移動になる`() {
    val points = walk(at(7, 40), at(8), -3000.0, 0.0) + still(at(8), at(9)) + walk(at(9), at(9, 30), 0.0, 4500.0)
    val segments = StayDetector.segments(points)

    assertEquals(listOf(Move::class, Stay::class, Move::class), segments.map { it::class })
    assertEquals(at(7, 41), segments[0].startMs)
    assertEquals(at(8), segments[0].endMs)
    assertEquals(at(9), segments[2].startMs)
    assertEquals(at(9, 29), segments[2].endMs)
  }

  @Test
  fun `少しだけ外れた点があっても滞在は切れない`() {
    val points = still(at(9), at(9, 10)) + point(at(9, 11), northM = 400.0) + still(at(9, 12), at(9, 30))
    val stay = StayDetector.segments(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(9, 30), stay.endMs)
  }

  @Test
  fun `止まって 10 分おきになっても、1 点だけ外れたなら滞在は切れない`() {
    val points =
      still(at(9), at(9, 50), everyMs = 10 * MINUTE) +
        point(at(10), northM = 300.0, accuracyM = 150f) +
        still(at(10, 10), at(11), everyMs = 10 * MINUTE)
    val stay = StayDetector.segments(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(11), stay.endMs)
  }

  @Test
  fun `1 点だけ外れても、戻るまでが長すぎれば滞在は切れる`() {
    val points = still(at(9), at(9, 30)) + point(at(9, 40), northM = 300.0) + still(at(10, 20), at(10, 40))
    assertEquals(listOf(Stay::class, Move::class, Stay::class), StayDetector.segments(points).map { it::class })
  }

  @Test
  fun `外れたまま戻らなければ滞在は切れる`() {
    val points = still(at(9), at(9, 15)) + still(at(9, 16), at(9, 20), northM = 400.0)
    val segments = StayDetector.segments(points)
    assertEquals(at(9, 15), (segments.first() as Stay).endMs)
    assertTrue(segments.last() is Move)
  }

  @Test
  fun `精度の悪い点は使わない`() {
    val points = still(at(9), at(9, 20)) + point(at(9, 21), northM = 5000.0, accuracyM = 900f)
    val stay = StayDetector.segments(points).single() as Stay
    assertEquals(at(9, 20), stay.endMs)
  }

  @Test
  fun `止まって記録が粗くなっても、同じ場所なら滞在が続く`() {
    val points = still(at(9), at(9, 10)) + still(at(10), at(12), everyMs = 30 * MINUTE)
    val stay = StayDetector.segments(points).single() as Stay
    assertEquals(at(12), stay.endMs)
  }

  @Test
  fun `近くをうろうろしただけなら、同じ場所の滞在を 1 つにまとめる`() {
    // 半径の外へ 6 分出て戻ったので外れ値にはならないが、遠くへは行っていない
    val points = still(at(9), at(9, 20)) + still(at(9, 21), at(9, 26), northM = 150.0) + still(at(9, 27), at(9, 50))
    val stay = StayDetector.segments(points).single() as Stay
    assertEquals(at(9), stay.startMs)
    assertEquals(at(9, 50), stay.endMs)
  }

  @Test
  fun `遠くへ出かけて同じ場所に戻ったら、滞在は 2 つに分かれる`() {
    val points =
      still(at(9), at(9, 20)) +
        walk(at(9, 20), at(9, 30), 0.0, 800.0) +
        walk(at(9, 29), at(9, 40), 800.0, 0.0) +
        still(at(9, 40), at(10))
    val segments = StayDetector.segments(points)
    assertEquals(listOf(Stay::class, Move::class, Stay::class), segments.map { it::class })
  }

  @Test
  fun `時刻順でなくても並べ直して判定する`() {
    val stay = StayDetector.segments(still(at(9), at(9, 20)).reversed()).single() as Stay
    assertEquals(at(9), stay.startMs)
  }
}
