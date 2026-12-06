package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * 同梱する鉄道データ（app/src/main/assets/rail.bin）で、よくある乗り方を推測できるか確かめる。
 * 位置は駅と線路の座標から作った架空の移動で、時刻も架空の値である。
 */
class RailDataTest {
  private val network: RailNetwork = File("../app/src/main/assets/rail.bin").inputStream().use(RailNetwork::read)

  private fun station(
    name: String,
    line: String,
  ): RailStation = network.stations.first { it.name == name && network.lines[it.line].name == line }

  private fun at(
    s: RailStation,
    timeMs: Long,
  ) = LocationPoint(timeMs, s.latitude, s.longitude, 15f)

  /** [from] から [to] まで [line] の線路に沿って、1 分おきに点を打つ。両端の駅の点は含めない。 */
  private fun along(
    from: RailStation,
    to: RailStation,
    startMs: Long,
    endMs: Long,
  ): List<LocationPoint> {
    val track = network.track(from, to)!!
    val n = track.latitudes.size
    val steps = ((endMs - startMs) / MINUTE).toInt()
    return (1 until steps).map { i ->
      val k = (i * (n - 1)) / steps
      LocationPoint(startMs + i * MINUTE, track.latitudes[k], track.longitudes[k], 20f)
    }
  }

  @Test
  fun `データを読める`() {
    assertEquals("N02-25", network.source)
    assert(network.lines.size > 500)
    assert(network.stations.size > 9000)
  }

  @Test
  fun `地上の路線を点に合わせて当てる`() {
    val from = station("青砥", "京成本線")
    val to = station("京成船橋", "京成本線")
    val path = listOf(at(from, at(9))) + along(from, to, at(9), at(9, 20)) + at(to, at(9, 20))
    val move = Move(at(9), at(9, 20), path)
    val route = RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network)
    assertEquals(listOf("京成本線"), route?.lines)
    assertEquals(listOf(listOf("青砥"), listOf("京成船橋")), route?.stations)
  }

  @Test
  fun `地下鉄から地上の路線へ乗り換える`() {
    val from = station("大手町", "千代田線")
    val change = station("町屋", "千代田線")
    val on = station("町屋", "京成本線")
    val to = station("京成船橋", "京成本線")
    // 地下鉄の間は点がなく、地上に出てから点が取れる
    val path = listOf(at(from, at(9))) + at(change, at(9, 15)) + along(on, to, at(9, 20), at(9, 50)) + at(to, at(9, 50))
    val move = Move(at(9), at(9, 50), path)
    val route = RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network)
    assertEquals(listOf("千代田線", "京成本線"), route?.lines)
    assertEquals("大手町駅 千代田線 町屋駅 京成本線 京成船橋駅", route?.detail)
  }

  @Test
  fun `点のない地下鉄で乗り換えなしの路線が 1 つなら当てる`() {
    val from = station("表参道", "銀座線")
    val to = station("浅草", "銀座線")
    val move = Move(at(9), at(9, 30), listOf(at(from, at(9)), at(to, at(9, 30))))
    assertEquals(listOf("銀座線"), RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network)?.lines)
  }

  @Test
  fun `並んで走る路線を点なしでは決めない`() {
    // 品川と横浜の間は、JR と京急が並んで走る
    val from = station("品川", "京急本線")
    val to = station("横浜", "京急本線")
    val move = Move(at(9), at(9, 20), listOf(at(from, at(9)), at(to, at(9, 20))))
    assertNull(RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network))
  }

  @Test
  fun `並んで走る路線を点で決める`() {
    val from = station("品川", "京急本線")
    val to = station("横浜", "京急本線")
    val path = listOf(at(from, at(9))) + along(from, to, at(9), at(9, 20)) + at(to, at(9, 20))
    val move = Move(at(9), at(9, 20), path)
    assertEquals(listOf("京急本線"), RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network)?.lines)
  }

  /** [s] から北へ [northM]、東へ [eastM] だけ離れた点。 */
  private fun near(
    s: RailStation,
    timeMs: Long,
    northM: Double,
    eastM: Double = 0.0,
  ) = LocationPoint(
    timeMs,
    s.latitude + northM / 111_320.0,
    s.longitude + eastM / (111_320.0 * Math.cos(Math.toRadians(s.latitude))),
    15f,
  )

  @Test
  fun `歩いて駅へ行き、乗り物の知らせが遅れて届いても当てる`() {
    val from = station("青砥", "京成本線")
    val to = station("京成船橋", "京成本線")
    // 家から駅まで歩き、駅で待ち、電車が出てから 2 分後に乗り物の知らせが届く。降りてからも歩く
    val walkIn = (0..6).map { near(from, at(8, 50) + it * MINUTE, northM = 600.0 - it * 90.0) }
    val ride = along(from, to, at(9), at(9, 20))
    val walkOut = (1..5).map { near(to, at(9, 20) + it * MINUTE, northM = it * 80.0) }
    val path = walkIn + at(from, at(8, 58)) + ride + at(to, at(9, 20)) + walkOut
    val move = Move(at(8, 50), at(9, 25), path)
    // 乗った区切りは、遅れて届いた乗り物の知らせから歩きの知らせまで
    val route = RailGuess.guess(move, at(9, 2), at(9, 21), MoveMode.VEHICLE, network)
    assertEquals(listOf("京成本線"), route?.lines)
    // 知らせは電車が出てから届いたが、乗った駅は電車が動き出した点から決める
    assertEquals(listOf(listOf("青砥"), listOf("京成船橋")), route?.stations)
  }

  /** [from] の駅で 5 分待って 9:00 に出て、[seconds] 秒後に [to] の駅で次の点が取れた移動。乗っている間の点はない。 */
  private fun shortHop(
    from: RailStation,
    to: RailStation,
    seconds: Int,
  ): Move {
    val wait = (55..59).map { at(from, at(8, it)) } + at(from, at(9))
    val arrived = at(9) + seconds * 1000L
    val walkOut = (0..3).map { near(to, arrived + it * MINUTE, northM = it * 80.0) }
    return Move(at(8, 55), walkOut.last().timeMs, wait + walkOut)
  }

  @Test
  fun `乗り物としか分からない 2 駅だけの乗車でも、駅から駅へ電車らしい速さなら当てる`() {
    val from = station("学芸大学", "東横線")
    val to = station("自由が丘", "東横線")
    val move = shortHop(from, to, seconds = 240)
    val route = RailGuess.guess(move, at(9, 1), at(9, 4), MoveMode.VEHICLE, network)
    assertEquals(listOf("東横線"), route?.lines)
    assertEquals(listOf(listOf("学芸大学"), listOf("自由が丘")), route?.stations)
  }

  @Test
  fun `駅前から隣の駅前へバスほどの速さで着いた乗り物には付けない`() {
    val from = station("学芸大学", "東横線")
    val to = station("都立大学", "東横線")
    val move = shortHop(from, to, seconds = 300)
    assertNull(RailGuess.guess(move, at(9, 1), at(9, 5), MoveMode.VEHICLE, network))
  }

  @Test
  fun `並んで走る地下鉄の駅の間の短い乗車には、乗り物としか分からなければ付けない`() {
    // 市ヶ谷と飯田橋は、南北線と有楽町線のどちらでも行ける
    val move = shortHop(station("市ヶ谷", "南北線"), station("飯田橋", "南北線"), seconds = 200)
    assertNull(RailGuess.guess(move, at(9, 1), at(9, 3) + 20_000L, MoveMode.VEHICLE, network))
  }

  @Test
  fun `隣の駅のそばに別の路線の駅があれば、短い乗車には乗り物としか分からなければ付けない`() {
    // 代々木八幡のそばには千代田線の代々木公園があり、代々木上原からはどちらへも行ける。
    // 169 秒だと、線路の短い小田原線は時速 20km を割り、少し長い千代田線だけが上回る
    val move = shortHop(station("代々木上原", "小田原線"), station("代々木八幡", "小田原線"), seconds = 169)
    assertNull(RailGuess.guess(move, at(9, 1), at(9) + 169_000L, MoveMode.VEHICLE, network))
  }

  @Test
  fun `山手線のように JR の線名の境目をまたぐ乗車には付けない`() {
    // 新橋から秋葉原は、N02 では東海道線と東北線に分かれていて、山手線の駅がない
    val from = station("新橋", "東海道線")
    val change = station("東京", "東海道線")
    val on = station("東京", "東北線")
    val to = station("秋葉原", "東北線")
    val path = listOf(at(from, at(9))) + along(from, change, at(9), at(9, 4)) + along(on, to, at(9, 4), at(9, 8)) + at(to, at(9, 8))
    val move = Move(at(9), at(9, 8), path)
    assertNull(RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network))
  }

  @Test
  fun `線路から離れた道を走った乗り物には付けない`() {
    val from = station("京成上野", "京成本線")
    val to = station("京成船橋", "京成本線")
    // 駅の近くから駅の近くへ、線路から 500m ほど離れた道を走った
    val road = along(from, to, at(9), at(9, 40)).map { it.copy(latitude = it.latitude + 500 / 111_320.0) }
    val path = listOf(at(from, at(9))) + road + at(to, at(9, 40))
    val move = Move(at(9), at(9, 40), path)
    assertNull(RailGuess.guess(move, move.startMs, move.endMs, MoveMode.VEHICLE, network))
  }
}
