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
  fun `2 駅だけの乗車で、降りてから駅を出て歩き出した点が区切りの終わりに入っても当てる`() {
    // 降りて 2 分後に、駅から 165m 離れた点が乗り物の区切りに入った
    val from = station("学芸大学", "東横線")
    val to = station("自由が丘", "東横線")
    val wait = (55..59).map { at(from, at(8, it)) } + at(from, at(9))
    val out = listOf(at(to, at(9, 4)), near(to, at(9, 6), northM = 0.0, eastM = -165.0), near(to, at(9, 7), northM = 0.0, eastM = -240.0))
    val path = wait + out
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    val route = RailGuess.guess(move, at(9, 1), at(9, 6), MoveMode.VEHICLE, network)
    assertEquals(listOf("東横線"), route?.lines)
    assertEquals(listOf(listOf("学芸大学"), listOf("自由が丘")), route?.stations)
  }

  /**
   * [from] の駅から [toward] の駅の方へ線路をたどり、[from] から [m] だけ離れた線路の上の所。
   * 線路の網の端は駅から数十 m ずれていることがあるので、線路の始まりからではなく、線路の上で駅にいちばん近い所からたどって測る。
   */
  private fun onTrack(
    from: RailStation,
    toward: RailStation,
    m: Double,
  ): (Long) -> LocationPoint {
    val track = network.track(from, toward)!!
    val samples =
      (0 until track.latitudes.size - 1).flatMap { i ->
        (0 until 100).map { k ->
          val r = k / 100.0
          track.latitudes[i] + (track.latitudes[i + 1] - track.latitudes[i]) * r to
            track.longitudes[i] + (track.longitudes[i + 1] - track.longitudes[i]) * r
        }
      }
    val distances = samples.map { (lat, lon) -> Geo.distanceM(lat, lon, from.latitude, from.longitude) }
    val closest = distances.indices.minBy { distances[it] }
    val (lat, lon) = samples[(closest until samples.size).first { distances[it] >= m }]
    return { t -> LocationPoint(t, lat, lon, 15f) }
  }

  @Test
  fun `地下にいたらしい長い乗車で、降りた駅を通り過ぎて記録が途切れたら、駅の名前を出さない`() {
    // 学芸大学から乗り、途中の点はなく、自由が丘に止まって点が取れ、そのまま田園調布の方へ 170m 進んだ線路の上で記録が途切れた
    val from = station("学芸大学", "東横線")
    val passed = station("自由が丘", "東横線")
    val next = station("田園調布", "東横線")
    val wait = (55..59).map { at(from, at(8, it)) } + at(from, at(9))
    val path = wait + at(passed, at(9, 7)) + onTrack(passed, next, 170.0)(at(9, 7) + 40_000L)
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    val route = RailGuess.guess(move, at(9), at(9, 8), MoveMode.VEHICLE, network)
    assertEquals(listOf("東横線"), route?.lines)
    assertEquals(emptyList<List<String>>(), route?.stations)
  }

  @Test
  fun `電車と分かっている乗車で、降りた駅を通り過ぎて記録が途切れたら、駅の名前を出さない`() {
    val from = station("青砥", "京成本線")
    val passed = station("京成船橋", "京成本線")
    val next = station("大神宮下", "京成本線")
    val path =
      listOf(at(from, at(9))) + along(from, passed, at(9), at(9, 20)) + at(passed, at(9, 20)) + at(passed, at(9, 20) + 30_000L) +
        onTrack(passed, next, 170.0)(at(9, 21) + 10_000L)
    val move = Move(at(9), path.last().timeMs, path)
    val route = RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network)
    assertEquals(listOf("京成本線"), route?.lines)
    assertEquals(emptyList<List<String>>(), route?.stations)
  }

  @Test
  fun `降りた駅の両側に乗り換えの駅があれば、通り過ぎた先の点の向きから乗り換えた駅を決めない`() {
    // 東山線の上社から乗り、今池か名古屋で桜通線へ乗り換えて国際センターに止まり、名古屋の方へ 170m 進んだ線路の上で記録が途切れた
    val from = station("上社", "東山線")
    val passed = station("国際センター", "桜通線")
    val next = station("名古屋", "桜通線")
    val wait = (55..59).map { at(from, at(8, it)) } + at(from, at(9))
    val path = wait + at(passed, at(9, 30)) + onTrack(passed, next, 170.0)(at(9, 30) + 40_000L)
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    val route = RailGuess.guess(move, at(9), at(9, 31), MoveMode.TRAIN, network)
    assertEquals(emptyList<List<String>>(), route?.stations.orEmpty())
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

  /** [from] の駅から [toward] の駅の方へ [m] だけ進んだ所。負なら逆の方へ進む。 */
  private fun shifted(
    from: RailStation,
    toward: RailStation,
    m: Double,
  ): (Long) -> LocationPoint {
    val r = if (m == 0.0) 0.0 else m / Geo.distanceM(from.latitude, from.longitude, toward.latitude, toward.longitude)
    return { t -> LocationPoint(t, from.latitude + (toward.latitude - from.latitude) * r, from.longitude + (toward.longitude - from.longitude) * r, 15f) }
  }

  /** [boarded] の所で 5 分待って 9:00 に出て、[seconds] 秒後に [alighted] の所で点が取れ、そこにとどまった移動を推測する。 */
  private fun hopBetween(
    boarded: (Long) -> LocationPoint,
    alighted: (Long) -> LocationPoint,
    seconds: Int = 90,
  ): RailRoute? {
    val arrived = at(9) + seconds * 1000L
    val path = (55..59).map { boarded(at(8, it)) } + boarded(at(9)) + (0..3).map { alighted(arrived + it * MINUTE) }
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    return RailGuess.guess(move, at(9), arrived, MoveMode.VEHICLE, network)
  }

  @Test
  fun `降りた点が三田線と千代田線の日比谷の中ほどにある短い乗車には付けない`() {
    // 三田線と千代田線の大手町から日比谷。降りた点は三田線の日比谷から 149m、千代田線の日比谷から 172m
    assertNull(
      hopBetween(
        shifted(station("大手町", "三田線"), station("大手町", "千代田線"), 144.0),
        shifted(station("日比谷", "三田線"), station("日比谷", "千代田線"), 149.0),
      ),
    )
  }

  @Test
  fun `乗った点が銀座線と半蔵門線の表参道の中ほどにある短い乗車には付けない`() {
    // 銀座線と半蔵門線の表参道から渋谷。乗った点は銀座線の表参道から 149m、半蔵門線の表参道から 160m ほど
    assertNull(
      hopBetween(
        shifted(station("表参道", "銀座線"), station("表参道", "半蔵門線"), -149.0),
        shifted(station("渋谷", "銀座線"), station("渋谷", "半蔵門線"), 149.0),
      ),
    )
  }

  @Test
  fun `降りた点が中央線と大江戸線の新宿の中ほどにある短い乗車には付けない`() {
    // 中央線と大江戸線の代々木から新宿。降りた点は中央線の新宿から 148m、大江戸線の新宿から 151m
    assertNull(
      hopBetween(
        shifted(station("代々木", "中央線"), station("代々木", "大江戸線"), 62.0),
        shifted(station("新宿", "中央線"), station("新宿", "大江戸線"), 148.0),
      ),
    )
  }

  @Test
  fun `降りた点が阪神本線と JR の元町の中ほどにある短い乗車には付けない`() {
    // 阪神本線と JR の三宮から元町。降りた点は阪神本線の元町から 100m、JR の元町から 186m
    assertNull(
      hopBetween(
        shifted(station("神戸三宮", "阪神本線"), station("三ノ宮", "東海道線"), 100.0),
        shifted(station("元町", "阪神本線"), station("元町", "東海道線"), -100.0),
      ),
    )
  }

  @Test
  fun `乗った点が日比谷線より丸ノ内線の霞ヶ関に近い短い乗車には付けない`() {
    // 乗った点は丸ノ内線の霞ヶ関から 6m、日比谷線の霞ヶ関から 145m。降りた点は日比谷線の銀座から 30m、丸ノ内線の銀座から 160m ほど
    assertNull(
      hopBetween(
        shifted(station("霞ヶ関", "日比谷線"), station("霞ヶ関", "丸ノ内線"), 145.0),
        shifted(station("銀座", "日比谷線"), station("銀座", "丸ノ内線"), -30.0),
      ),
    )
  }

  @Test
  fun `乗った点が三田線より千代田線の大手町に近い短い乗車には付けない`() {
    // 乗った点は千代田線の大手町の上で、三田線の大手町から 144m。降りた点は三田線の神保町の上
    val to = station("神保町", "三田線")
    assertNull(hopBetween(shifted(station("大手町", "三田線"), station("大手町", "千代田線"), 144.0), shifted(to, to, 0.0), seconds = 270))
  }

  @Test
  fun `乗った点が京阪本線より大阪環状線の京橋に近い短い乗車には付けない`() {
    // 乗った点は大阪環状線の京橋から 7m、京阪本線の京橋から 149m。降りた点は京阪本線の北浜の上
    val to = station("北浜", "京阪本線")
    assertNull(hopBetween(shifted(station("京橋", "京阪本線"), station("京橋", "大阪環状線"), 149.0), shifted(to, to, 0.0), seconds = 270))
  }

  @Test
  fun `乗る前の点と同じ時刻に別の路線の霞ヶ関の上の点があれば、精度の値によらず付けない`() {
    // 9:00 に、日比谷線の霞ヶ関の上の精度 10m の点と、丸ノ内線の霞ヶ関の上の精度 15m の点が入っていた。
    // 降りた点は日比谷線の銀座から 30m、丸ノ内線の銀座から 160m ほど
    val hibiya = station("霞ヶ関", "日比谷線")
    val marunouchi = station("霞ヶ関", "丸ノ内線")
    val alighted = shifted(station("銀座", "日比谷線"), station("銀座", "丸ノ内線"), -30.0)
    val arrived = at(9) + 90_000L
    val path =
      (55..59).map { at(hibiya, at(8, it)) } + at(hibiya, at(9)).copy(accuracyM = 10f) +
        LocationPoint(at(9), marunouchi.latitude, marunouchi.longitude, 15f) +
        (0..3).map { alighted(arrived + it * MINUTE) }
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertNull(RailGuess.guess(move, at(9), arrived, MoveMode.VEHICLE, network))
  }

  @Test
  fun `駅の間が 500m に満たない市電の 1 駅の乗車に、そばの地下鉄の路線名を付けない`() {
    // 札幌の市電で西4丁目からすすきのへ 1 駅乗った。南北線の大通とすすきのがそばにある
    val from = station("西4丁目", "都心線")
    val to = station("すすきの", "都心線")
    assertNull(hopBetween(shifted(from, from, 0.0), shifted(to, to, 0.0), seconds = 75))
  }

  /** [s] の駅の上の点を作る。 */
  private fun on(s: RailStation): (Long) -> LocationPoint = shifted(s, s, 0.0)

  /**
   * 乗る前と降りた後に、同じ時刻の点が [boarded] と [alighted] の数だけ重なった移動を推測する。点は (位置, 精度) の組で渡す。
   * 9:00 まで 5 分待って出て、[seconds] 秒後に着く。
   */
  private fun twinHop(
    boarded: List<Pair<(Long) -> LocationPoint, Float>>,
    alighted: List<Pair<(Long) -> LocationPoint, Float>>,
    seconds: Int,
  ): RailRoute? {
    val arrived = at(9) + seconds * 1000L
    val wait = (55..59).flatMap { m -> boarded.map { (p, acc) -> p(at(8, m)).copy(accuracyM = acc) } }
    val left = boarded.map { (p, acc) -> p(at(9)).copy(accuracyM = acc) }
    val out = (0..3).flatMap { i -> alighted.map { (p, acc) -> p(arrived + i * MINUTE).copy(accuracyM = acc) } }
    val path = wait + left + out
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    return RailGuess.guess(move, at(9), arrived, MoveMode.VEHICLE, network)
  }

  @Test
  fun `着いた時刻に新加美と加美の上の点が重なれば、精度の値によらず付けない`() {
    // おおさか東線の新加美と関西線の加美は 134m 離れている。久宝寺はどちらの路線も同じ所
    val from = on(station("久宝寺", "おおさか東線"))
    val shinkami = on(station("新加美", "おおさか東線"))
    val kami = on(station("加美", "関西線"))
    assertNull(twinHop(listOf(from to 10f), listOf(shinkami to 10f, kami to 20f), seconds = 150))
    assertNull(twinHop(listOf(from to 10f), listOf(shinkami to 20f, kami to 10f), seconds = 150))
  }

  @Test
  fun `福島と大阪で大阪環状線と阪神本線の駅の上の点が重なれば、精度の値によらず付けない`() {
    val kanjo = on(station("福島", "大阪環状線")) to on(station("大阪", "大阪環状線"))
    val hanshin = on(station("福島", "阪神本線")) to on(station("大阪梅田", "阪神本線"))
    assertNull(twinHop(listOf(kanjo.first to 10f, hanshin.first to 20f), listOf(kanjo.second to 10f, hanshin.second to 20f), seconds = 120))
    assertNull(twinHop(listOf(kanjo.first to 20f, hanshin.first to 10f), listOf(kanjo.second to 20f, hanshin.second to 10f), seconds = 120))
  }

  @Test
  fun `霞ヶ関で丸ノ内線の駅のそばの点が重なれば、精度の値によらず付けない`() {
    // 日比谷線の霞ヶ関の上の点と、丸ノ内線の霞ヶ関から 2.7m の点。降りた点は日比谷線の銀座から 30m、丸ノ内線の銀座から 160m ほど
    val hibiya = station("霞ヶ関", "日比谷線")
    val marunouchi = station("霞ヶ関", "丸ノ内線")
    val nearMarunouchi = shifted(marunouchi, hibiya, 2.7)
    val alighted = shifted(station("銀座", "日比谷線"), station("銀座", "丸ノ内線"), -30.0)
    assertNull(twinHop(listOf(on(hibiya) to 10f, nearMarunouchi to 20f), listOf(alighted to 10f), seconds = 90))
    assertNull(twinHop(listOf(on(hibiya) to 20f, nearMarunouchi to 10f), listOf(alighted to 10f), seconds = 90))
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
  fun `同じ路線で並ぶ線路の束が駅の近くで交わらなくても、駅で束を移って道のりを出す`() {
    // 新橋は地下のホームに、東京は地上のホームに近い。束が合流する品川まで回ると 12km ほどになる
    val tokaido = network.track(station("新橋", "東海道線"), station("東京", "東海道線"))!!
    assert(tokaido.lengthM < 2_500) { "${tokaido.lengthM}" }
    // 埼京線のホームは東北線の本線とつながらず、合流する赤羽まで回ると 30km ほどになる
    val saikyo = network.track(station("北与野", "東北線"), station("大宮", "東北線"))!!
    assert(saikyo.lengthM < 2_500) { "${saikyo.lengthM}" }
    // 常磐線の電車が止まるホームは、東北線のほかの線路から離れていてつながらなかった
    assert(network.track(station("日暮里", "東北線"), station("西日暮里", "東北線")) != null)
  }

  @Test
  fun `新橋から東京まで線路に沿って乗れば東海道線と当てる`() {
    val from = station("新橋", "東海道線")
    val to = station("東京", "東海道線")
    val path = listOf(at(from, at(9))) + along(from, to, at(9), at(9, 4)) + at(to, at(9, 4))
    val move = Move(at(9), at(9, 4), path)
    assertEquals("東海道線", RailGuess.guess(move, move.startMs, move.endMs, MoveMode.TRAIN, network)?.label)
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
