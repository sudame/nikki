package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 短線の線路の位置（北へのメートル）。 */
private const val SHORT_NORTH_M = -40000.0

/** 架空の路線網で、路線の推測を確かめる。位置は基準の地点から（北へ, 東へ）のメートル。 */
class RailGuessTest {
  private val network =
    RailFixture()
      .apply {
        // 東西に走る路線。途中で線がわずかに途切れている
        val x = line("東西線", straightLine(0.0 to 0.0, 0.0 to 5000.0), straightLine(0.0 to 5010.0, 0.0 to 10000.0))
        station("東A", x, 0.0, 0.0)
        station("東近", x, 0.0, 300.0)
        station("東中", x, 0.0, 550.0)
        station("東B", x, 0.0, 5000.0)
        station("東C", x, 0.0, 10000.0)
        // 東西線の 150m 北を並んで走る路線
        val w = line("並行線", straightLine(150.0 to 0.0, 150.0 to 9800.0))
        station("並A", w, 150.0, 0.0)
        station("並B", w, 150.0, 5000.0)
        // 東西線の東の端から北へ。東C と南A は歩いて乗り換えられる
        val y = line("南北線", straightLine(0.0 to 10250.0, 8000.0 to 10250.0))
        station("南A", y, 0.0, 10250.0)
        station("南B", y, 8000.0, 10250.0)
        // 南北線の北の端から東へ
        val v = line("支線", straightLine(8000.0 to 10500.0, 8000.0 to 16000.0))
        station("支A", v, 8000.0, 10500.0)
        station("支B", v, 8000.0, 16000.0)
        // 線路が途中で 1km 途切れている路線
        val z = line("途切れ線", straightLine(-5000.0 to 0.0, -5000.0 to 3000.0), straightLine(-5000.0 to 4000.0, -5000.0 to 7000.0))
        station("切A", z, -5000.0, 0.0)
        station("切B", z, -5000.0, 7000.0)
        // 大きく回り込む路線
        val u =
          line(
            "回り道線",
            listOf(-10000.0 to 0.0, -20000.0 to 0.0, -20000.0 to 1000.0, -10000.0 to 1000.0),
          )
        station("回A", u, -10000.0, 0.0)
        station("回B", u, -10000.0, 1000.0)
        // JR の正式な線名の境目。同じ駅で東海道線と東北線に分かれる
        val tokaido = line("東海道線", straightLine(30000.0 to 0.0, 30000.0 to 5000.0), operator = RailLine.JR)
        val tohoku = line("東北線", straightLine(30000.0 to 5000.0, 30000.0 to 10000.0), operator = RailLine.JR)
        station("有A", tokaido, 30000.0, 0.0)
        station("境", tokaido, 30000.0, 5000.0)
        station("境", tohoku, 30000.0, 5000.0)
        station("北B", tohoku, 30000.0, 10000.0)
        // 駅の間が 1.5km の路線。2〜3 駅だけ乗る短い移動に使う
        val s = line("短線", straightLine(-40000.0 to 0.0, -40000.0 to 6000.0))
        station("短A", s, -40000.0, 0.0)
        station("短B", s, -40000.0, 1500.0)
        station("短C", s, -40000.0, 3000.0)
        // 60m 離れて並んで走る 2 つの路線。駅も同じ所にある
        val p = line("甲線", straightLine(-50000.0 to 0.0, -50000.0 to 3000.0))
        val q = line("乙線", straightLine(-49940.0 to 0.0, -49940.0 to 3000.0))
        station("甲A", p, -50000.0, 0.0)
        station("甲B", p, -50000.0, 3000.0)
        station("乙A", q, -49940.0, 0.0)
        station("乙B", q, -49940.0, 3000.0)
        // 短線と同じ形の路線と、その出発の駅のそばから北へ出て乗り換え、到着の駅のそばへ戻る 2 つの路線
        val alt = line("別短線", straightLine(-45000.0 to 0.0, -45000.0 to 3000.0))
        station("別A", alt, -45000.0, 0.0)
        station("別C", alt, -45000.0, 3000.0)
        val up = line("上り線", straightLine(-44940.0 to 0.0, -44000.0 to 0.0))
        station("上A", up, -44940.0, 0.0)
        station("上B", up, -44000.0, 0.0)
        val across = line("横線", listOf(-44000.0 to 100.0, -44000.0 to 3000.0, -44940.0 to 3000.0))
        station("横A", across, -44000.0, 100.0)
        station("横B", across, -44940.0, 3000.0)
        // 本線と、その出発の駅のそばにある別の会社の駅から、乗り換えて到着の駅のそばへ大回りで着く 2 つの路線
        val main = line("本線", straightLine(-55000.0 to 0.0, -55000.0 to 3000.0))
        station("本A", main, -55000.0, 0.0)
        station("本C", main, -55000.0, 3000.0)
        val other = line("他社線", straightLine(-54850.0 to 0.0, -52850.0 to 0.0))
        station("他A", other, -54850.0, 0.0)
        station("他B", other, -52850.0, 0.0)
        val third = line("第三線", listOf(-52850.0 to 100.0, -52850.0 to 3000.0, -54850.0 to 3000.0))
        station("三B", third, -52850.0, 100.0)
        station("三C", third, -54850.0, 3000.0)
        // 私鉄と、その出発の駅の 190m 横にある別の会社の駅から 1 回乗り換え、同じ所にある到着の駅へ着く 2 つの路線
        val private = line("私鉄線", straightLine(-75000.0 to 0.0, -75000.0 to 2800.0))
        station("私A", private, -75000.0, 0.0)
        station("私C", private, -75000.0, 2800.0)
        val beside = line("横会社線", straightLine(-74810.0 to 0.0, -74810.0 to 1400.0))
        station("横A", beside, -74810.0, 0.0)
        station("横B", beside, -74810.0, 1400.0)
        val joint = line("合流線", listOf(-74810.0 to 1450.0, -75000.0 to 2800.0))
        station("合B", joint, -74810.0, 1450.0)
        station("合C", joint, -75000.0, 2800.0)
        // 路面電車のように駅が近く、終わりの駅の手前で線路が大きく回り込む路線
        val tram = line("回線", listOf(-85000.0 to 0.0, -85000.0 to 1800.0, -86000.0 to 1925.0, -85000.0 to 2050.0))
        station("回始", tram, -85000.0, 0.0)
        station("回手", tram, -85000.0, 1800.0)
        station("回終", tram, -85000.0, 2050.0)
        // 320m 離れて並ぶ 2 つの路線。乗り降りした点が両方の駅の中ほどにあると、どちらとも決められない
        val near = line("真線", straightLine(-95000.0 to 0.0, -95000.0 to 2000.0))
        station("真A", near, -95000.0, 0.0)
        station("真C", near, -95000.0, 2000.0)
        val far = line("偽線", straightLine(-94680.0 to 0.0, -94680.0 to 2000.0))
        station("偽A", far, -94680.0, 0.0)
        station("偽C", far, -94680.0, 2000.0)
        // 実線と、その乗る駅の 150m 横の駅から乗り換えて、降りる駅の 155m 横の駅へ着く 2 つの路線
        val real = line("実線", straightLine(-105000.0 to 0.0, -105000.0 to 2800.0))
        station("実A", real, -105000.0, 0.0)
        station("実C", real, -105000.0, 2800.0)
        val rival1 = line("相線", straightLine(-104850.0 to 0.0, -104000.0 to 0.0))
        station("相A", rival1, -104850.0, 0.0)
        station("相B", rival1, -104000.0, 0.0)
        val rival2 = line("相二線", listOf(-104000.0 to 100.0, -104000.0 to 2800.0, -104845.0 to 2800.0))
        station("相二B", rival2, -104000.0, 100.0)
        station("相二C", rival2, -104845.0, 2800.0)
        // 乗り換えた駅から先だけが鉄道データにある路線。乗り換える前の路線はない
        val after = line("後半線", straightLine(-115000.0 to 0.0, -115000.0 to 3000.0))
        station("後T", after, -115000.0, 0.0)
        station("後D", after, -115000.0, 3000.0)
        // 降りた駅の 300m 先に隣の駅がある路線
        val single = line("単線", straightLine(-65000.0 to 0.0, -65000.0 to 4000.0))
        station("単A", single, -65000.0, 0.0)
        station("単B", single, -65000.0, 3000.0)
        station("単D", single, -65000.0, 3300.0)
        // 南へ 195m 膨らむ路線と、その 100m 北をまっすぐ走り、駅が少し内側にある別の路線
        val bulge = line("膨線", listOf(60000.0 to 0.0, 59805.0 to 500.0, 60000.0 to 1000.0))
        station("膨A", bulge, 60000.0, 0.0)
        station("膨B", bulge, 60000.0, 1000.0)
        val inner = line("内線", straightLine(60100.0 to 0.0, 60100.0 to 1000.0))
        station("内A", inner, 60100.0, 100.0)
        station("内B", inner, 60100.0, 900.0)
        // まっすぐな路線と、その 100m 北をまっすぐ走り、駅が少し内側にある別の路線
        val plain = line("直線", straightLine(70000.0 to 0.0, 70000.0 to 1000.0))
        station("直A", plain, 70000.0, 0.0)
        station("直B", plain, 70000.0, 1000.0)
        val side = line("脇線", straightLine(70100.0 to 0.0, 70100.0 to 1000.0))
        station("脇A", side, 70100.0, 100.0)
        station("脇B", side, 70100.0, 900.0)
        // 東西に走る路線と、その 2 つの駅から北へ出て上でつながる環状の路線。環A と環B のどちらで乗り換えても環D へ行ける
        val radial = line("放射線", straightLine(-130000.0 to 0.0, -130000.0 to 10000.0))
        station("放A", radial, -130000.0, 4000.0)
        station("放O", radial, -130000.0, 6000.0)
        station("放B", radial, -130000.0, 8000.0)
        val loop =
          line(
            "環線",
            straightLine(-130000.0 to 4000.0, -128000.0 to 4000.0) + straightLine(-128000.0 to 4000.0, -128000.0 to 8000.0).drop(1) +
              straightLine(-128000.0 to 8000.0, -130000.0 to 8000.0).drop(1),
          )
        station("環A", loop, -130000.0, 4000.0)
        station("環D", loop, -128000.0, 6000.0)
        station("環B", loop, -130000.0, 8000.0)
      }.build()

  /**
   * 東西の線路（北へ [northM]）の [fromEastM] の所で 5 分待ち、9:00 に出て [seconds] 秒後に [toEastM] の所で次の点が取れ、そこから歩いた移動。
   * 取り込んだ日のように、乗っている間の点はない。
   */
  private fun shortHop(
    fromEastM: Double,
    toEastM: Double,
    seconds: Int,
    northM: Double = SHORT_NORTH_M,
  ): Move {
    val wait = still(at(8, 55), at(9), northM, fromEastM)
    val arrived = at(9) + seconds * 1000L
    val out = (0..3).map { point(arrived + it * MINUTE, northM - it * 80.0, toEastM) }
    return Move(at(8, 55), out.last().timeMs, wait + out)
  }

  /** 駅から駅まで、両端の点だけの移動。地下鉄のように途中の点がない。 */
  private fun hop(
    from: Pair<Double, Double>,
    to: Pair<Double, Double>,
    minutes: Int = 20,
  ): Move {
    val end = at(9) + minutes * MINUTE
    return Move(at(9), end, listOf(point(at(9), from.first, from.second), point(end, to.first, to.second)))
  }

  /** 経由する点を順に結び、1 分おきに点を打った移動。 */
  private fun ride(
    vararg via: Pair<Double, Double>,
    offsetNorthM: Double = 0.0,
  ): Move {
    val points = mutableListOf(point(at(9), via[0].first, via[0].second))
    var t = at(9)
    via.toList().zipWithNext().forEach { (a, b) ->
      val minutes = maxOf(2, (Math.hypot(b.first - a.first, b.second - a.second) / 500).toInt())
      for (i in 1 until minutes) {
        val r = i.toDouble() / minutes
        points += point(t + i * MINUTE, a.first + (b.first - a.first) * r + offsetNorthM, a.second + (b.second - a.second) * r)
      }
      t += minutes * MINUTE
      points += point(t, b.first, b.second)
    }
    return Move(at(9), t, points)
  }

  /** [move] のうち [fromMs] から [toMs] まで乗ったとして推測する。 */
  private fun route(
    move: Move,
    mode: MoveMode = MoveMode.TRAIN,
    fromMs: Long = move.startMs,
    toMs: Long = move.endMs,
  ) = RailGuess.guess(move, fromMs, toMs, mode, network)

  private fun guess(
    move: Move,
    mode: MoveMode = MoveMode.TRAIN,
  ) = route(move, mode)?.label

  @Test
  fun `点に合う路線を当てる`() {
    assertEquals("東西線", guess(ride(0.0 to 0.0, 0.0 to 5000.0)))
  }

  @Test
  fun `並んで走る路線は、点がなければ決めない`() {
    assertNull(guess(hop(0.0 to 0.0, 0.0 to 5000.0)))
  }

  @Test
  fun `電車と分かっていれば、線路から少し離れた点でも当てる`() {
    // 線路から 130m 南を通った
    val move = ride(0.0 to 0.0, 0.0 to 5000.0, offsetNorthM = -130.0)
    assertEquals("東西線", guess(move, MoveMode.TRAIN))
  }

  @Test
  fun `乗り物としか分からなければ、線路から離れた点では当てない`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0, offsetNorthM = -130.0)
    assertNull(guess(move, MoveMode.VEHICLE))
  }

  @Test
  fun `乗り物としか分からなくても、線路に沿っていれば当てる`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    assertEquals("東西線", guess(move, MoveMode.VEHICLE))
  }

  @Test
  fun `乗り物としか分からなくても、地下で点が取れなければ当てる`() {
    assertEquals("東西線 → 南北線", guess(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 40), MoveMode.VEHICLE))
  }

  @Test
  fun `乗り物としか分からない短い移動で乗り換えがあれば、点がなければ当てない`() {
    assertNull(guess(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 5), MoveMode.VEHICLE))
  }

  @Test
  fun `乗り物としか分からない短い移動でも、駅から同じ路線の駅へ電車らしい速さで着いたら当てる`() {
    // 短A から 2 駅先の短C まで 3km を 5 分（時速 36km）
    val move = shortHop(0.0, 3000.0, seconds = 300)
    val ride = route(move, MoveMode.VEHICLE, at(9, 1), at(9, 5))
    assertEquals(listOf("短線"), ride?.lines)
    assertEquals(listOf(listOf("短A"), listOf("短C")), ride?.stations)
    // 隣の駅まで 1.5km を 3 分（時速 30km）
    assertEquals(listOf(listOf("短A"), listOf("短B")), route(shortHop(0.0, 1500.0, seconds = 180), MoveMode.VEHICLE, at(9, 1), at(9, 3))?.stations)
  }

  @Test
  fun `乗り物の区切りが電車の出るより前から始まっても、駅で最後に取れた点から速さを測る`() {
    // 駅で待つ間の止まっていた知らせが前後に半分ずつ入り、区切りは電車が出る 3 分前から始まった
    val move = shortHop(0.0, 3000.0, seconds = 240)
    assertEquals(listOf(listOf("短A"), listOf("短C")), route(move, MoveMode.VEHICLE, at(8, 57), at(9, 4))?.stations)
  }

  @Test
  fun `駅から駅への短い移動でも、バスほどの速さなら当てない`() {
    // 隣の駅まで 1.5km を 5 分（時速 18km）。駅前から駅前へ走る路線バスと見分けられない
    assertNull(guess(shortHop(0.0, 1500.0, seconds = 300), MoveMode.VEHICLE))
    // 電車と分かっていれば当てる
    assertEquals("短線", guess(shortHop(0.0, 1500.0, seconds = 300), MoveMode.TRAIN))
  }

  @Test
  fun `駅から離れた所で乗り降りした短い移動には付けない`() {
    // 線路から 180m 南の道で乗り、180m 南で降りた。駅を探す 200m には入るが、駅の前とは言えない
    assertNull(guess(shortHop(0.0, 3000.0, seconds = 300, northM = SHORT_NORTH_M - 180.0), MoveMode.VEHICLE))
  }

  @Test
  fun `線路と並ぶ道を走った車は、駅から駅でも当てない`() {
    // 短A の前から短C の前まで、線路の 130m 南の道を 4 分で走った。1 分おきに点が取れている
    val road = (1..3).map { point(at(9) + it * MINUTE, SHORT_NORTH_M - 130.0, it * 750.0) }
    val move = shortHop(0.0, 3000.0, seconds = 240).let { m -> m.copy(path = (m.path + road).sortedBy { it.timeMs }) }
    assertNull(guess(move, MoveMode.VEHICLE))
  }

  @Test
  fun `駅を出てから線路を離れた点が前の区切りに入っていても、短い移動には当てない`() {
    // 短A の前から、線路の 600m 南の道を走って短C の前へ着いた。乗り物の知らせは遅れて 9:02:30 に届き、走り出した直後の点は徒歩の区切りに入った
    val road = (1..2).map { point(at(9) + it * MINUTE, SHORT_NORTH_M - 600.0, it * 750.0) }
    val move = shortHop(0.0, 3000.0, seconds = 240).let { m -> m.copy(path = (m.path + road).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 2) + 30_000L, at(9, 6)))
  }

  @Test
  fun `乗っている間に精度の粗い点しかなく、それが線路から離れていれば、短い移動には当てない`() {
    // 線路の 600m 南の道を走った。点の精度は 120m で、線路との近さには数えない
    val road = (1..3).map { point(at(9) + it * MINUTE, SHORT_NORTH_M - 600.0, it * 750.0, accuracyM = 120f) }
    val move = shortHop(0.0, 3000.0, seconds = 240).let { m -> m.copy(path = (m.path + road).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9), at(9, 4)))
  }

  @Test
  fun `地下で途中の駅のそばに精度の粗い点が取れても、短い移動に当てる`() {
    // 短A から短C まで地下を走り、途中の短B のそばで精度 500m の点が 1 つ取れた
    val coarse = point(at(9, 2), SHORT_NORTH_M + 50.0, 1500.0, accuracyM = 500f)
    val move = shortHop(0.0, 3000.0, seconds = 240).let { m -> m.copy(path = (m.path + coarse).sortedBy { it.timeMs }) }
    assertEquals(listOf(listOf("短A"), listOf("短C")), route(move, MoveMode.VEHICLE, at(9), at(9, 4))?.stations)
  }

  @Test
  fun `乗り換えのある乗り継ぎでも行ける駅の間の短い移動は、点がなければ当てない`() {
    // 別A から別C へは、上り線から横線へ乗り換えても行ける。点がないので、どちらに乗ったか分からない
    assertNull(route(shortHop(0.0, 3000.0, seconds = 300, northM = -45000.0), MoveMode.VEHICLE, at(9, 1), at(9, 5)))
  }

  @Test
  fun `乗り換えのある乗り継ぎでも、その時間では乗り切れなければ、比べる相手にしない`() {
    // 本A から本C まで 3km を 4 分。他社線から第三線へ乗り換えても行けるが、線路は 7km あり、乗り換えも入るので 4 分では着かない
    val ride = route(shortHop(0.0, 3000.0, seconds = 240, northM = -55000.0), MoveMode.VEHICLE, at(9, 1), at(9, 4))
    assertEquals(listOf("本線"), ride?.lines)
    assertEquals(listOf(listOf("本A"), listOf("本C")), ride?.stations)
  }

  @Test
  fun `地下にいたらしい長い乗車は、降りてから隣の駅の前まで歩いても、これまでどおり乗った駅と降りた駅を出す`() {
    // 単A から単B まで 6 分、途中の点はない。降りてから、300m 先の単D の前まで歩いた
    val wait = still(at(8, 55), at(9), -65000.0)
    val walk = listOf(3000.0, 3100.0, 3200.0, 3250.0).mapIndexed { i, east -> point(at(9, 6) + i * MINUTE, -65000.0, east) }
    val path = wait + walk
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    val ride = route(move, MoveMode.VEHICLE, at(9), at(9, 6))
    assertEquals(listOf("単線"), ride?.lines)
    assertEquals(listOf(listOf("単A"), listOf("単B")), ride?.stations)
  }

  @Test
  fun `乗る前の点の前にない駅から乗る乗り継ぎは、時間内に乗り切れても比べる相手にしない`() {
    // 私A から私C まで 2.8km を 4 分半。190m 横の横A から合流線へ乗り換えても 4 分半で着けるが、横A は乗る前の点の前にない
    val ride = route(shortHop(0.0, 2800.0, seconds = 270, northM = -75000.0), MoveMode.VEHICLE, at(9, 1), at(9, 4) + 30_000L)
    assertEquals(listOf("私鉄線"), ride?.lines)
    assertEquals(listOf(listOf("私A"), listOf("私C")), ride?.stations)
  }

  @Test
  fun `短い移動で降りてから隣の駅の前まで歩いても、その駅を降りた駅にしない`() {
    // 回始から回終まで乗り、降りてから 250m 手前の回手の前まで歩いた。回終までの線路は大きく回り込み、短い乗車の条件に合わない
    val wait = still(at(8, 55), at(9), -85000.0)
    val walk = listOf(2050.0, 1940.0, 1860.0).mapIndexed { i, east -> point(at(9, 2) + i * MINUTE, -85000.0, east) }
    val path = wait + walk
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertNull(route(move, MoveMode.VEHICLE, at(9), at(9, 2)))
  }

  @Test
  fun `乗り降りした点が 2 つの路線の駅の中ほどにあれば、短い移動には当てない`() {
    // 点は真線の駅から 149m、偽線の駅から 171m。駅を探す 150m の境目で片方だけが残るが、どちらとも決められない
    assertNull(route(shortHop(0.0, 2000.0, seconds = 150, northM = -95000.0 + 149.0), MoveMode.VEHICLE, at(9, 1), at(9, 2) + 30_000L))
  }

  /** 北へ -105000m + [fromNorthM] の所で待ち 9:00 に出て、[seconds] 秒後に -105000m + [toNorthM]、東 2800m の所で点が取れた移動。 */
  private fun realHop(
    fromNorthM: Double,
    toNorthM: Double,
    seconds: Int,
    extra: List<LocationPoint> = emptyList(),
  ): Move {
    val arrived = at(9) + seconds * 1000L
    val path = still(at(8, 55), at(9), -105000.0 + fromNorthM) + extra + (0..3).map { point(arrived + it * MINUTE, -105000.0 + toNorthM, 2800.0) }
    return Move(path.first().timeMs, path.last().timeMs, path)
  }

  @Test
  fun `降りた点から本物の駅の方がはっきり近ければ、乗る側で競る乗り継ぎがあっても当てる`() {
    // 乗る前の点から実A は 50m、相A は 100m で競る。降りた後の点から実C は 10m、相二C は 145m で、実C に決まる
    val ride = route(realHop(50.0, 10.0, seconds = 280), MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L)
    assertEquals(listOf("実線"), ride?.lines)
    assertEquals(listOf(listOf("実A"), listOf("実C")), ride?.stations)
  }

  @Test
  fun `乗る側では相手の駅の方がはっきり近ければ、降りる側で本物の駅が近くても当てない`() {
    // 乗る前の点から実A は 140m、相A は 10m。降りた後の点から実C は 10m、相二C は 145m。証拠が逆を向いていて決められない
    assertNull(route(realHop(140.0, 10.0, seconds = 280), MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `同じ時刻の点の片方から見て相手の駅がはっきり近ければ、精度の値によらず当てない`() {
    // 9:00 に、実A の上の精度 10m の点と、実A から 145m・相A から 5m の精度 120m の点が入っていた。どちらにいたのか分からない
    val coarse = point(at(9), -105000.0 + 145.0, 0.0, accuracyM = 120f)
    val move = realHop(0.0, 10.0, seconds = 280).let { m -> m.copy(path = (m.path + coarse).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `降りた後の点と同じ時刻に、降りた駅の前にない点があれば、精度の値によらず当てない`() {
    // 着いた時刻に、実C の上の精度 10m の点と、実C から 350m 離れた精度 120m の点が入っていた
    val arrived = at(9) + 280_000L
    val coarse = point(arrived, -105000.0 - 350.0, 2800.0, accuracyM = 120f)
    val move = realHop(0.0, 0.0, seconds = 280).let { m -> m.copy(path = (listOf(coarse) + m.path).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `乗る前の点と同じ時刻に、乗る駅の前にない点があれば、精度の値によらず当てない`() {
    // 9:00 に、実A の上の精度 10m の点と、実A から 150m・相A の上の精度 15m の点が入っていた
    val other = point(at(9), -105000.0 + 150.0, 0.0, accuracyM = 15f)
    val move = realHop(0.0, 10.0, seconds = 280).let { m -> m.copy(path = (m.path + other).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `降りた後の点と同じ時刻の点が駅の前を少し外れていても、ほかの駅の前でなければ当てる`() {
    // 短C に着いた時刻に、短C から 60m と 160m の点が入っていた。160m の点のそばにほかの駅はない
    val arrived = at(9) + 240_000L
    val near = point(arrived, SHORT_NORTH_M + 60.0, 3000.0, accuracyM = 30f)
    val off = point(arrived, SHORT_NORTH_M + 160.0, 3000.0, accuracyM = 30f)
    val wait = still(at(8, 55), at(9), SHORT_NORTH_M)
    val out = (1..3).map { point(arrived + it * MINUTE, SHORT_NORTH_M + 60.0 + it * 80.0, 3000.0) }
    val path = wait + near + off + out
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertEquals(listOf(listOf("短A"), listOf("短C")), route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4))?.stations)
  }

  /**
   * [move] の点を、乗り物の知らせ（[fromMs] から [toMs] まで）とともに [Timeline.build] に通し、付いた路線名を返す。
   * タイムラインを通ると、同じ時刻に大きくずれて並んだ点は、路線の推測の前に 1 つになる（`StayDetector.oneAtATime`）。
   */
  private fun throughTimeline(
    move: Move,
    fromMs: Long,
    toMs: Long,
  ): List<String?> {
    val activities = listOf(ActivityEvent(fromMs, ActivityKind.IN_VEHICLE), ActivityEvent(toMs, ActivityKind.WALKING))
    val input = DayInput(move.path, emptyList(), emptyList(), emptyList(), emptyList(), activities, network)
    return Timeline.build(DAY, TOKYO, input).moves.flatMap { m -> m.legs.mapNotNull { it.rail?.label } }
  }

  @Test
  fun `タイムラインを通っても、乗る前の点の数秒前に乗る駅の前にない点があれば当てない`() {
    assertEquals(listOf("実線"), throughTimeline(realHop(0.0, 10.0, seconds = 280), at(9, 1), at(9, 4) + 40_000L))
    val before = point(at(9) - 4_000L, -105000.0, -350.0)
    val move = realHop(0.0, 10.0, seconds = 280).let { m -> m.copy(path = (m.path + before).sortedBy { it.timeMs }) }
    assertEquals(emptyList<String>(), throughTimeline(move, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `タイムラインを通っても、同じ時刻に近くに並んだ点は両方残り、乗る駅の前にない点があれば当てない`() {
    // 乗る前の点と同じ時刻に、150m 離れた相A の上の点がある。幅が小さい組は 1 つにしないので、守りが届く
    val other = point(at(9), -105000.0 + 150.0, 0.0, accuracyM = 15f)
    val move = realHop(0.0, 10.0, seconds = 280).let { m -> m.copy(path = (m.path + other).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
    assertEquals(emptyList<String>(), throughTimeline(move, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `タイムラインを通ると、同じ時刻に大きくずれた点は前後に近い 1 つになってから路線を推測する`() {
    // 直に推測すると当てない並び（乗る前の点と同じ時刻に、実A から 600m 西の点がある）でも、前後の点に近い実A の上の点が残り、当てる
    val other = point(at(9), -105000.0, -600.0)
    val move = realHop(0.0, 10.0, seconds = 280).let { m -> m.copy(path = (m.path + other).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
    assertEquals(listOf("実線"), throughTimeline(move, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `駅で短く待った滞在の点が、同じ時刻の移動の端の点と並んでも残り、乗った駅と降りた駅が分かる`() {
    // 取り込んだ日の形。単A と単B で 5 分ずつ待った滞在の点は、待ち始めと待ち終わりの時刻にしかない。
    // その時刻には、駅から 250〜320m 離れた移動の端の点も並ぶ。前後の点には端の点の方が近い。
    // 並びは取り込んだときの順で、着いた時刻は端の点が先、出た時刻は駅の点が先になる
    val north = -65000.0
    val path =
      still(at(8, 20), at(8, 50), north - 700.0, 0.0) +
        listOf(point(at(8, 55), north - 300.0, 0.0), point(at(8, 55), north, 0.0)) +
        listOf(point(at(9), north, 0.0), point(at(9), north - 250.0, 150.0)) +
        (1..5).map { point(at(9, it), north, it * 500.0) } +
        listOf(point(at(9, 6), north - 100.0, 2700.0), point(at(9, 6), north, 3000.0)) +
        listOf(point(at(9, 11), north, 3000.0), point(at(9, 11), north - 150.0, 2750.0)) +
        still(at(9, 16), at(9, 40), north - 700.0, 3000.0)
    val activities =
      listOf(
        ActivityEvent(at(8, 20), ActivityKind.STILL),
        ActivityEvent(at(8, 50), ActivityKind.WALKING),
        ActivityEvent(at(9), ActivityKind.IN_VEHICLE),
        ActivityEvent(at(9, 6) + 30_000L, ActivityKind.WALKING),
        ActivityEvent(at(9, 16), ActivityKind.STILL),
      )
    val input = DayInput(path, emptyList(), emptyList(), emptyList(), emptyList(), activities, network)
    val day = Timeline.build(DAY, TOKYO, input)
    assertEquals(listOf(false to false), day.moves.map { it.trace.afterGap to it.trace.beforeGap })
    assertEquals(listOf(listOf(listOf("単A"), listOf("単B"))), day.moves.flatMap { m -> m.legs.mapNotNull { it.rail?.stations } })
  }

  @Test
  fun `乗る前の点の 5 秒前に、乗る駅の前にない点があれば当てない`() {
    // 9:00 に実A の上で点が取れ、その 4 秒前に実A から 350m 西で点が取れていた
    val before = point(at(9) - 4_000L, -105000.0, -350.0)
    val move = realHop(0.0, 10.0, seconds = 280).let { m -> m.copy(path = (m.path + before).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 1), at(9, 4) + 40_000L))
  }

  @Test
  fun `乗る前の最後の点と同じ時刻に大きく離れた点があれば、短い移動には当てない`() {
    // 9:00 に、短A の点と、1.5km 離れた短B の前の点が同じ精度で入っていた。どちらにいたのか分からない
    val glitch = point(at(9), SHORT_NORTH_M, 1500.0)
    val move = shortHop(0.0, 3000.0, seconds = 180).let { m -> m.copy(path = (m.path + glitch).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9), at(9, 3)))
  }

  @Test
  fun `乗り切れるかは、同じころの点の組み合わせごとの時間で決める`() {
    // 私A の上で 9:00 に点が取れ、その 4 秒前に私A と横A の中ほどで点が取れていた。217 秒後に私C の上で点が取れた。
    // 横会社線から合流線へ乗り換える乗り継ぎは、9:00 からでは乗り切れないが、4 秒前の点からなら乗り切れる。
    // 4 秒前の点から見ると、私A と横A のどちらが近いとも言えない
    val arrived = at(9) + 217_000L
    val path =
      still(at(8, 55), at(8, 59), -75000.0) + point(at(9) - 4_000L, -74905.0, 0.0) + point(at(9), -75000.0, 0.0) +
        (0..3).map { point(arrived + it * MINUTE, -75000.0 - it * 80.0, 2800.0) }
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertNull(route(move, MoveMode.VEHICLE, at(9), arrived))
  }

  @Test
  fun `同じ時刻の点の並び順によらず、道のりで短い移動を認めるかを決める`() {
    // 短A で 8:59 から 30 秒おきに、140m 北と 140m 南の点が同じ時刻で 2 つずつ入っていた
    val north = { t: Long -> point(t, SHORT_NORTH_M + 140.0, 0.0) }
    val south = { t: Long -> point(t, SHORT_NORTH_M - 140.0, 0.0) }
    val times = listOf(at(8, 59), at(8, 59) + 30_000L, at(9))
    val arrived = at(9, 4)
    val out = (0..3).map { point(arrived + it * MINUTE, SHORT_NORTH_M - it * 80.0, 3000.0) }
    val alternating = times.flatMap { listOf(north(it), south(it)) }
    val paired = times.flatMapIndexed { i, t -> if (i % 2 == 0) listOf(south(t), north(t)) else listOf(north(t), south(t)) }
    val answers =
      listOf(alternating, paired).map { wait ->
        val path = wait + out
        route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(8, 59), arrived)
      }
    // 並べ方によっては道のりが線路の 1.3 倍を超えるので、どちらの並び順でも認めない
    assertEquals(listOf(null, null), answers)
  }

  @Test
  fun `同じ時刻の点が近くに重なっているだけなら、どの並び順でも短い移動に当てる`() {
    // 短A で 8:59 から 30 秒おきに、20m 北と 20m 南の点が同じ時刻で 2 つずつ入っていた
    val times = listOf(at(8, 59), at(8, 59) + 30_000L, at(9))
    val arrived = at(9, 4)
    val out = (0..3).map { point(arrived + it * MINUTE, SHORT_NORTH_M - it * 80.0, 3000.0) }
    val orders =
      listOf(listOf(20.0, -20.0), listOf(-20.0, 20.0)).map { offsets ->
        val path = times.flatMap { t -> offsets.map { point(t, SHORT_NORTH_M + it, 0.0) } } + out
        route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(8, 59), arrived)?.lines
      }
    assertEquals(listOf(listOf("短線"), listOf("短線")), orders)
  }

  @Test
  fun `乗る前の点と同じ時刻に精度の粗い点があれば、どちらが粗くても短い移動には当てない`() {
    // 9:00 に、短A の上の点と、1.5km 離れた短B の前の点が入っていた。片方の精度が 160m で、駅を探すのには使わない
    val answers =
      listOf(10f to 160f, 160f to 10f).map { (atA, atB) ->
        val path =
          still(at(8, 55), at(8, 59), SHORT_NORTH_M) + point(at(9), SHORT_NORTH_M, 0.0, accuracyM = atA) +
            point(at(9), SHORT_NORTH_M, 1500.0, accuracyM = atB) +
            (0..3).map { point(at(9, 3) + it * MINUTE, SHORT_NORTH_M - it * 80.0, 3000.0) }
        route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 3))
      }
    assertEquals(listOf(null, null), answers)
  }

  @Test
  fun `降りた後の点と同じ時刻に精度の粗い点があれば、駅のそばでも短い移動には当てない`() {
    // 短C に着いた時刻に、短C の上の精度 10m の点と、短C から 50m の精度 300m の点が入っていた
    val coarse = point(at(9, 4), SHORT_NORTH_M + 50.0, 3000.0, accuracyM = 300f)
    val move = shortHop(0.0, 3000.0, seconds = 240).let { m -> m.copy(path = (m.path + coarse).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9), at(9, 4)))
  }

  @Test
  fun `区切りの始まりの駅の前にない点は、精度が粗くても乗る前の点の手前にあれば当てない`() {
    // 乗り物の区切りの途中で取れた乗り換えの駅の前の点を、乗る前の点にしない。家の点の精度が 160m でも同じ
    val answers =
      listOf(140f, 160f).map { acc ->
        val path =
          listOf(point(at(8, 40), -115000.0, -3000.0, accuracyM = acc), point(at(8, 40), -115000.0, 0.0), point(at(8, 49), -115000.0, 0.0)) +
            (0..3).map { point(at(8, 53) + it * MINUTE, -115000.0 - it * 80.0, 3000.0) }
        route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(8, 40), at(8, 53))
      }
    assertEquals(listOf(null, null), answers)
  }

  @Test
  fun `降りた後に駅から離れた点があれば、精度が粗くても短い移動には当てない`() {
    // 短C の前で 9:03 に点が取れ、9:04 に 1.5km 先の点が取れた
    val answers =
      listOf(140f, 160f).map { acc ->
        val path =
          still(at(8, 55), at(9), SHORT_NORTH_M) + point(at(9, 3), SHORT_NORTH_M, 3000.0) + point(at(9, 4), SHORT_NORTH_M, 4500.0, accuracyM = acc)
        route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 5))
      }
    assertEquals(listOf(null, null), answers)
  }

  @Test
  fun `降りてから駅を出て歩き出した点が区切りの終わりに入っても、短い移動に当てる`() {
    // 短A から短C まで 3 分で乗り、降りて 2 分後に、短C から 165m 北の点が乗り物の区切りに入った
    val wait = still(at(8, 55), at(9), SHORT_NORTH_M)
    val out = listOf(point(at(9, 3), SHORT_NORTH_M, 3000.0), point(at(9, 5), SHORT_NORTH_M + 165.0, 3000.0), point(at(9, 6), SHORT_NORTH_M + 240.0, 3000.0))
    val path = wait + out
    val ride = route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 5))
    assertEquals(listOf("短線"), ride?.lines)
    assertEquals(listOf(listOf("短A"), listOf("短C")), ride?.stations)
  }

  @Test
  fun `駅に止まってから線路の上を先へ進んだ点があれば、その駅を降りた駅にしない`() {
    // 短A から乗り、9:04 に短C に止まって点が取れ、そのまま先へ走り出して、短C から 170m 先の線路の上で点が取れた
    val wait = still(at(8, 55), at(9), SHORT_NORTH_M)
    val out = listOf(point(at(9, 4), SHORT_NORTH_M, 3000.0), point(at(9, 4) + 40_000L, SHORT_NORTH_M, 3170.0))
    val path = wait + out
    assertNull(route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 5)))
  }

  @Test
  fun `降りた後の点が同じ路線の隣の駅の前にあれば、短い移動には当てない`() {
    // 単A から単B まで乗り、2 分後に単B から 170m、隣の単D から 130m の点が乗り物の区切りに入った
    val wait = still(at(8, 55), at(9), -65000.0)
    val out = listOf(point(at(9, 3), -65000.0, 3010.0), point(at(9, 5), -65000.0, 3170.0))
    val path = wait + out
    assertNull(route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 5)))
  }

  @Test
  fun `降りた後に駅から 200m より離れた点が区切りに入っていれば、短い移動には当てない`() {
    // 短C の前に 9:02 に着き、3 分半後に、短C から 210m 北の点が取れた
    val wait = still(at(8, 55), at(9), SHORT_NORTH_M)
    val out = listOf(point(at(9, 2), SHORT_NORTH_M, 3000.0), point(at(9, 5) + 30_000L, SHORT_NORTH_M + 210.0, 3000.0))
    val path = wait + out
    assertNull(route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 5) + 30_000L))
  }

  @Test
  fun `乗り物の区切りの途中で取れた乗り換えの駅の前の点を、乗る前の点にしない`() {
    // 8:40 に家のそばで乗り物の区切りが始まり、3km 先の後T の前で 8:49 に点が取れ、後半線で後D まで乗った。
    // 8:40 には、家の点と同じ時刻に後T の前の点も入っていた
    val path =
      listOf(point(at(8, 40), -115000.0, -3000.0), point(at(8, 40), -115000.0, 0.0), point(at(8, 49), -115000.0, 0.0)) +
        (0..3).map { point(at(8, 53) + it * MINUTE, -115000.0 - it * 80.0, 3000.0) }
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertNull(route(move, MoveMode.VEHICLE, at(8, 40), at(8, 53)))
  }

  @Test
  fun `在来線では出ない速さの短い移動には当てない`() {
    // 3km を 90 秒（時速 120km）。点が飛んだとみなす
    assertNull(route(shortHop(0.0, 3000.0, seconds = 90), MoveMode.VEHICLE, at(9), at(9, 1) + 30_000L))
  }

  @Test
  fun `途中の点が線路に合えば、短い移動として認める候補があっても、乗った駅と降りた駅の決め方は変わらない`() {
    // 短A を出て、短B の手前と短B の前で点が取れ、短C まで乗った。短A から短C の候補は手前の点が線路に合う。
    // 短B から短C の候補は、どちらの点も短B から 300m 以内で比べる点がなく、短い移動の条件を満たす
    val wait = still(at(8, 55), at(8, 59), SHORT_NORTH_M)
    val ride = listOf(point(at(8, 59) + 40_000L, SHORT_NORTH_M, 1250.0), point(at(9), SHORT_NORTH_M, 1400.0))
    val arrived = at(9, 4)
    val out = (0..3).map { point(arrived + it * MINUTE, SHORT_NORTH_M - it * 80.0, 3000.0) }
    val path = wait + ride + out
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    // 区切りは 7 分で、途中の時間に点がないので、地下にいたらしいとみなされる
    val route = route(move, MoveMode.VEHICLE, at(8, 59), at(9, 6))
    assertEquals(listOf("短線"), route?.lines)
    assertEquals(listOf(listOf("短A"), listOf("短C")), route?.stations)
  }

  @Test
  fun `途中の駅のそばでも、精度のよい点が線路から離れていれば、短い移動には当てない`() {
    // 短B の 250m 南の道で、精度 10m の点が取れた。乗り物の知らせは遅れて届き、その点は前の区切りに入った
    val road = point(at(9, 2), SHORT_NORTH_M - 250.0, 1500.0)
    val move = shortHop(0.0, 3000.0, seconds = 240).let { m -> m.copy(path = (m.path + road).sortedBy { it.timeMs }) }
    assertNull(route(move, MoveMode.VEHICLE, at(9, 2) + 30_000L, at(9, 4)))
  }

  /** 北へ [northM] の路線の東の端 0m で待ち、9:00 に出て、途中の 2 点を取り、9:01:30 に東 1000m の駅に着いて東へ歩いた移動。 */
  private fun withMiddle(
    northM: Double,
    middleNorthM: Double,
  ): Move {
    val wait = still(at(8, 55), at(9), northM)
    val middle = listOf(point(at(9) + 30_000L, middleNorthM, 320.0), point(at(9, 1), middleNorthM, 680.0))
    val out = (0..3).map { point(at(9, 1) + 30_000L + it * MINUTE, northM, 1000.0 + it * 80.0) }
    return Move(at(8, 55), out.last().timeMs, wait + middle + out)
  }

  @Test
  fun `途中の点が線路に合う路線があれば、比べる点のない駅の前どうしの路線より先に選ぶ`() {
    // 膨線に沿って走った。内線の駅は乗り降りした点の 150m 以内にあるが、途中の点は内線の駅の 300m 以内で、比べられない
    assertEquals("膨線", route(withMiddle(60000.0, 59900.0), MoveMode.VEHICLE, at(9), at(9, 1) + 30_000L)?.label)
  }

  @Test
  fun `途中の点が線路に合う路線があれば、比べる点のない路線と差がつかないとはみなさない`() {
    // 直線から 90m 南を走った。脇線の候補は比べる点がなく、点数の上では直線と並ぶ
    assertEquals("直線", route(withMiddle(70000.0, 69910.0), MoveMode.VEHICLE, at(9), at(9, 1) + 30_000L)?.label)
  }

  @Test
  fun `並んで走る路線の駅の間の短い移動は、点がなければ当てない`() {
    assertNull(guess(shortHop(0.0, 3000.0, seconds = 300, northM = -49970.0), MoveMode.VEHICLE))
  }

  @Test
  fun `乗り物としか分からず、点が駅のそばにしかなければ当てない`() {
    // 駅の間が短く、途中の点がどれも駅から 300m 以内で、線路と比べられない
    val move =
      ride(0.0 to 0.0, 0.0 to 550.0).let { m ->
        val points = (0..8).map { point(at(9) + it * MINUTE, eastM = it * 550.0 / 8) }
        m.copy(endMs = points.last().timeMs, path = points)
      }
    assertNull(guess(move, MoveMode.VEHICLE))
    assertEquals("東西線", guess(move, MoveMode.TRAIN))
  }

  @Test
  fun `JR の線名の境目をまたぐだけの乗り換えは出さない`() {
    assertNull(guess(ride(30000.0 to 0.0, 30000.0 to 5000.0, 30000.0 to 10000.0)))
  }

  @Test
  fun `乗り換えた路線を順に並べる`() {
    assertEquals("東西線 → 南北線", guess(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 40)))
  }

  @Test
  fun `乗り換えが 2 回でも、つながる乗り継ぎが 1 つなら当てる`() {
    assertEquals("東西線 → 南北線 → 支線", guess(hop(0.0 to 0.0, 8000.0 to 16000.0, minutes = 60)))
  }

  @Test
  fun `バスと車には付けない`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    assertNull(guess(move, MoveMode.BUS))
    assertNull(guess(move, MoveMode.CAR))
  }

  @Test
  fun `徒歩の区切りには付けない`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    assertNull(guess(move, MoveMode.WALK))
  }

  @Test
  fun `駅から始まらない移動には付けない`() {
    assertNull(guess(hop(-30000.0 to 0.0, 0.0 to 5000.0)))
  }

  @Test
  fun `隣り合う近い駅の間には付けない`() {
    assertNull(guess(hop(0.0 to 0.0, 0.0 to 300.0, minutes = 3)))
  }

  @Test
  fun `線路がつながらない駅の間には付けない`() {
    assertNull(guess(hop(-5000.0 to 0.0, -5000.0 to 7000.0)))
  }

  @Test
  fun `大きく回り込む線路には付けない`() {
    assertNull(guess(hop(-10000.0 to 0.0, -10000.0 to 1000.0)))
  }

  @Test
  fun `乗った区切りの前後の点から乗った駅と降りた駅を探す`() {
    // 駅から 2km 離れた所から歩き、駅に着いてから乗る。乗り物の知らせは遅れて届くので、区切りは乗ってから始まる
    val walkIn = (0..20).map { point(at(8, 30) + it * MINUTE, northM = -2000.0 + it * 100.0) }
    val train = ride(0.0 to 0.0, 0.0 to 5000.0).path
    val walkOut = (1..10).map { point(train.last().timeMs + it * MINUTE, northM = it * 150.0, eastM = 5000.0) }
    val path = walkIn + train + walkOut
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertEquals("東西線", route(move, MoveMode.VEHICLE, at(9, 2), train.last().timeMs + MINUTE)?.label)
    // 歩いた区切りでは、乗る前の駅が見つからない
    assertNull(route(move, MoveMode.VEHICLE, at(8, 30), at(8, 40)))
  }

  @Test
  fun `地下にいたらしい長い乗車で、駅に止まってから線路の上を先へ進んで記録が途切れたら、降りた駅を出さず路線名だけを出す`() {
    // 短A から乗り、途中の点はなく、9:07 に短C に止まって点が取れ、そのまま先へ走り出して、短C から 170m 先の線路の上で記録が途切れた
    val wait = still(at(8, 55), at(9), SHORT_NORTH_M)
    val out = listOf(point(at(9, 7), SHORT_NORTH_M, 3000.0), point(at(9, 7) + 40_000L, SHORT_NORTH_M, 3170.0))
    val path = wait + out
    val ride = route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 8))
    assertEquals(listOf("短線"), ride?.lines)
    assertEquals(emptyList<List<String>>(), ride?.stations)
  }

  @Test
  fun `駅を通り過ぎた先の点と同じ時刻に駅の上の点があっても、並び順によらず降りた駅を出さない`() {
    // 短C に止まったあと、短C から 210m 先の線路の上の点と、短C の上の点が同じ時刻で入っていた。210m 先の点は駅を探す範囲の外にある
    val wait = still(at(8, 55), at(9), SHORT_NORTH_M)
    val stop = point(at(9, 7), SHORT_NORTH_M, 3000.0)
    val beyond = point(at(9, 7) + 40_000L, SHORT_NORTH_M, 3210.0)
    val onStation = point(at(9, 7) + 40_000L, SHORT_NORTH_M, 3000.0)
    val answers =
      listOf(listOf(beyond, onStation), listOf(onStation, beyond)).map { twins ->
        val path = wait + stop + twins
        route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.VEHICLE, at(9), at(9, 8))?.let { it.lines to it.stations }
      }
    assertEquals(listOf(listOf("短線") to emptyList<List<String>>(), listOf("短線") to emptyList()), answers)
  }

  @Test
  fun `降りた駅の両側に乗り換えの駅がある環状の路線で、通り過ぎた先の点から乗り換えた駅を決めない`() {
    // 放O から乗り、環A と環B のどちらで乗り換えても行ける環D に止まり、環B の方へ 170m 進んだ線路の上で記録が途切れた。
    // どちらで乗り換えたのか分からないので、通り過ぎた先の点の向きから来た候補だけを残して駅の名前を出さない
    val wait = still(at(8, 55), at(9), -130000.0, 6000.0)
    val out = listOf(point(at(9, 6), -128000.0, 6000.0), point(at(9, 6) + 40_000L, -128000.0, 6170.0))
    val path = wait + out
    val ride = route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.TRAIN, at(9), at(9, 7))
    assertEquals(listOf("放射線", "環線"), ride?.lines)
    assertEquals(emptyList<List<String>>(), ride?.stations)
  }

  @Test
  fun `電車と分かっている乗車で、駅に止まってから線路の上を先へ進んで記録が途切れたら、降りた駅を出さず路線名だけを出す`() {
    // 東A から東B まで点が取れ、東B に止まったあと、東B から 170m 先の線路の上で記録が途切れた
    val train = ride(0.0 to 0.0, 0.0 to 5000.0).path
    val stop = point(train.last().timeMs + 30_000L, 0.0, 5000.0)
    val beyond = point(stop.timeMs + 40_000L, 0.0, 5170.0)
    val path = train + stop + beyond
    val ride = route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.TRAIN)
    assertEquals(listOf("東西線"), ride?.lines)
    assertEquals(emptyList<List<String>>(), ride?.stations)
  }

  @Test
  fun `駅に止まってから線路を離れて歩き出したなら、170m 離れても降りた駅を出す`() {
    // 東B に止まって降り、線路から 170m 北の出口の方へ歩いて記録が途切れた
    val train = ride(0.0 to 0.0, 0.0 to 5000.0).path
    val stop = point(train.last().timeMs + 30_000L, 0.0, 5000.0)
    val out = point(stop.timeMs + 40_000L, -170.0, 5000.0)
    val path = train + stop + out
    assertEquals(listOf(listOf("東A"), listOf("東B")), route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.TRAIN)?.stations)
  }

  @Test
  fun `駅の 170m 先の線路の上で着いても、そこで止まってから線路を離れて歩いたなら、降りた駅を出す`() {
    // 東B を 170m 過ぎたホームの端で止まり、30 秒後もそこにいて、2 分後に線路から 150m 南へ歩いていた
    val train = ride(0.0 to 0.0, 0.0 to 5170.0).path
    val end = train.last().timeMs
    val out = listOf(point(end + 30_000L, 0.0, 5170.0), point(end + 150_000L, -150.0, 5170.0))
    val path = train + out
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertEquals(listOf(listOf("東A"), listOf("東B")), route(move, MoveMode.TRAIN, toMs = end)?.stations)
  }

  @Test
  fun `駅の手前の線路の上で着いた点が取れても、そのあと駅で止まっていれば降りた駅を出す`() {
    // 東B の 170m 手前で速さが落ち、90 秒後から東B で止まっていた
    val train = ride(0.0 to 0.0, 0.0 to 4830.0).path
    val stop = (0..2).map { point(train.last().timeMs + 90_000L + it * MINUTE, 0.0, 5000.0) }
    val path = train + stop
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertEquals(listOf(listOf("東A"), listOf("東B")), route(move, MoveMode.TRAIN, toMs = train.last().timeMs)?.stations)
  }

  @Test
  fun `駅の 170m 手前の線路の上で待ってから乗ったなら、乗った駅を出す`() {
    // 東B から 170m 西のホームの端で 5 分待ち、東C まで乗った
    val wait = still(at(8, 55), at(9), 0.0, 4830.0)
    val train = ride(0.0 to 5000.0, 0.0 to 10000.0).path.drop(1)
    val path = wait + train
    val move = Move(path.first().timeMs, path.last().timeMs, path)
    assertEquals(listOf(listOf("東B"), listOf("東C")), route(move, MoveMode.TRAIN, fromMs = at(9))?.stations)
  }

  @Test
  fun `走っている電車の中で記録が始まり、駅の手前の線路の上の点が最初なら、その駅を乗った駅にしない`() {
    // 東B の 170m 手前の線路の上で記録が始まり、東B に止まったあと東C まで乗った
    val first = point(at(9), 0.0, 4830.0)
    val stop = point(at(9) + 40_000L, 0.0, 5000.0)
    val train = ride(0.0 to 5000.0, 0.0 to 10000.0).path.map { it.copy(timeMs = it.timeMs + MINUTE) }
    val path = listOf(first, stop) + train
    val ride = route(Move(path.first().timeMs, path.last().timeMs, path), MoveMode.TRAIN)
    assertEquals(listOf("東西線"), ride?.lines)
    assertEquals(emptyList<List<String>>(), ride?.stations)
  }

  @Test
  fun `乗った駅、乗り換えた駅、降りた駅の名前を返す`() {
    assertEquals(listOf(listOf("東A"), listOf("東B")), route(ride(0.0 to 0.0, 0.0 to 5000.0))?.stations)
    // 名前の違う駅で乗り換えたら、両方の名前を出す
    assertEquals(listOf(listOf("東A"), listOf("東C", "南A"), listOf("南B")), route(hop(0.0 to 0.0, 8000.0 to 10250.0, minutes = 40))?.stations)
  }

  @Test
  fun `降りてから次の駅の方へ歩いても、降りた駅の名前を出す`() {
    // 東B から西へ乗って東中で降り、さらに西の東近のそばまで歩いた
    val train = ride(0.0 to 5000.0, 0.0 to 550.0).path
    val walkOn = (1..4).map { point(train.last().timeMs + it * MINUTE, eastM = 550.0 - it * 80.0) }
    val move = Move(at(9), walkOn.last().timeMs, train + walkOn)
    assertEquals(listOf(listOf("東B"), listOf("東中")), route(move, toMs = train.last().timeMs)?.stations)
  }

  @Test
  fun `乗り物の知らせが遅れて届いても、電車が出た駅の名前を出す`() {
    val move = ride(0.0 to 0.0, 0.0 to 5000.0)
    // 9:00 に東A を出て、9:01 は東中のそばを走っている。乗り物の知らせは 9:02 に届いた
    assertEquals(listOf(listOf("東A"), listOf("東B")), route(move, fromMs = at(9, 2))?.stations)
  }

  @Test
  fun `乗り物の区切りが走っている途中から始まったら、乗った駅を決めず路線名だけを出す`() {
    // 東A から乗り、止まらずに通り過ぎた東B のあたりから乗り物の区切りが始まった
    val move = ride(0.0 to 0.0, 0.0 to 5000.0, 0.0 to 10000.0)
    val route = route(move, fromMs = at(9, 10))
    assertEquals(listOf("東西線"), route?.lines)
    assertEquals(emptyList<List<String>>(), route?.stations)
  }

  @Test
  fun `自転車で駅へ来ても、自転車が動き出した所の駅を乗った駅にしない`() {
    // 東中のそばから自転車で東A へ行き、7 分待って東B まで乗った
    val bike = listOf(point(at(8, 51), eastM = 550.0), point(at(8, 52), eastM = 300.0), point(at(8, 53), eastM = 50.0))
    val wait = (54..59).map { point(at(8, it)) }
    val ride = ride(0.0 to 0.0, 0.0 to 5000.0)
    val move = Move(at(8, 51), ride.endMs, bike + wait + ride.path)
    assertEquals(listOf(listOf("東A"), listOf("東B")), route(move, fromMs = at(9))?.stations)
  }

  @Test
  fun `電車が動き出した点のそばに駅がなければ、路線名だけを出す`() {
    // 線路の外から速く進んできて、そのまま東A から東B まで乗った
    val ride = ride(0.0 to 0.0, 0.0 to 5000.0)
    val move = Move(at(8, 59), ride.endMs, listOf(point(at(8, 59), eastM = -1000.0)) + ride.path)
    val route = route(move, fromMs = at(9))
    assertEquals(listOf("東西線"), route?.lines)
    assertEquals(emptyList<List<String>>(), route?.stations)
    assertEquals("東西線", route?.detail)
  }

  @Test
  fun `路線の並びを矢印でつなぐ`() {
    assertEquals("千代田線 → 京成本線", RailRoute(listOf("千代田線", "京成本線")).label)
  }

  @Test
  fun `駅と路線を乗った順に並べる`() {
    assertEquals("東A駅 東西線 東C駅・南A駅 南北線 南B駅", RailRoute(listOf("東西線", "南北線"), listOf(listOf("東A"), listOf("東C", "南A"), listOf("南B"))).detail)
    // 名前が駅で終わっていれば駅を足さない。駅の名前がなければ路線だけを出す
    assertEquals("南の駅 見本線 北の駅", RailRoute(listOf("見本線"), listOf(listOf("南の駅"), listOf("北の駅"))).detail)
    // 名前に「・」を含む駅は、1 つの駅として駅を 1 つだけ足す
    assertEquals("見本・東口駅 見本線 北駅", RailRoute(listOf("見本線"), listOf(listOf("見本・東口"), listOf("北"))).detail)
    assertEquals("見本線", RailRoute(listOf("見本線")).detail)
    assertEquals(
      listOf(RailPart("南の駅", true), RailPart("見本線", false), RailPart("北駅", true)),
      RailRoute(listOf("見本線"), listOf(listOf("南の駅"), listOf("北"))).parts,
    )
  }
}
