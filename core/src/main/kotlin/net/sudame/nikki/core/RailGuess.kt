package net.sudame.nikki.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 推測した電車の乗り継ぎ。[lines] は乗った順の路線名。
 * [stations] は乗った駅、乗り換えた駅、降りた駅を順に並べたもので、[lines] より 1 つ多い。
 * 1 つの駅は名前 1 つで、名前の違う駅で乗り換えたときは、降りた駅と乗った駅の 2 つの名前を持つ。
 * 駅の名前は「元町・中華街」のように「・」を含むことがあるので、乗り換えの 2 つの名前は文字でつながず分けて持つ。
 */
data class RailRoute(
  val lines: List<String>,
  val stations: List<List<String>> = emptyList(),
) {
  /** 「千代田線 → 京成本線」。 */
  val label: String get() = lines.joinToString(" → ")

  /** 「渋谷駅 半蔵門線 大手町駅 丸ノ内線 東京駅」。駅の名前がなければ [label] と同じ。 */
  val detail: String get() = parts.joinToString(" ") { it.text }

  /** [detail] を駅と路線に分けたもの。画面で、名前の途中で折り返さないよう 1 つずつ並べるのに使う。 */
  val parts: List<RailPart>
    get() {
      if (stations.size != lines.size + 1) return listOf(RailPart(label, isStation = false))
      return buildList {
        lines.forEachIndexed { i, line ->
          add(RailPart(station(stations[i]), isStation = true))
          add(RailPart(line, isStation = false))
        }
        add(RailPart(station(stations.last()), isStation = true))
      }
    }

  private fun station(names: List<String>): String = names.joinToString("・") { if (it.endsWith("駅")) it else "${it}駅" }
}

/** 乗り継ぎを書くときの 1 語。駅か路線の名前。 */
data class RailPart(
  val text: String,
  val isStation: Boolean,
)

/**
 * 電車での移動に、乗った路線を推測する。
 * 乗る前と降りた後の点の近くの駅を出発と到着の候補にし、2 つをつなぐ路線の乗り継ぎを探す。
 * 乗り継ぎの候補が複数あれば、移動中に記録した点に近い線路を選ぶ。
 * 地下鉄では点がほぼ取れないので、点がなければ乗り換えの少ない、遠回りでない乗り継ぎを選ぶ。
 * 間違った路線名を出すより出さない方がよいので、候補が絞れなければ null を返す。
 */
object RailGuess {
  /** 乗る前と降りた後の点から、これより近い駅を候補にする。 */
  private const val STATION_M = 200.0

  /** 駅を探すのに使う点の精度。 */
  private const val ANCHOR_ACCURACY_M = 150f

  /** 線路との近さを測るのに使う点の精度。地下では精度の悪い点しか取れない。 */
  private const val FIT_ACCURACY_M = 100f

  /** 乗る前と降りた後とみなす時間。動きの知らせは実際より遅れて届く。 */
  private const val BEFORE_RIDE_MS = 3 * 60_000L
  private const val AFTER_RIDE_MS = 2 * 60_000L

  /** 乗る前の時間に点がないとき、これだけさかのぼって直前の点を探す。止まっている間は 10 分おきにしか点を取らない。 */
  private const val LOOKBACK_MS = 15 * 60_000L

  /** 出発と到着の駅からこれより近い点は、駅の構内を歩いた点とみなし、線路との近さに数えない。 */
  private const val NEAR_STATION_M = 300.0

  /** 点と線路の離れ具合をこれより大きく数えない。1 点の外れ値で決まらないようにする。 */
  private const val FIT_CAP_M = 3000.0

  /** 点と線路の離れ具合の平均がこれより大きければ、電車ではないか、データにない線路とみなす。 */
  private const val MAX_FIT_M = 250.0

  /** 電車と分かっていない（乗り物としか分からない）ときは、車やバスと見分けるため厳しくする。 */
  private const val VEHICLE_MAX_FIT_M = 100.0

  /** 乗り換え 1 回を、点と線路の離れ具合のいくらに当てるか。 */
  private const val TRANSFER_PENALTY_M = 150.0

  /** 線路の道のりのうち、駅と駅の直線より長い分の重み。 */
  private const val DETOUR_WEIGHT = 0.05

  /** 線路の道のりが、駅と駅の直線のこの倍と [DETOUR_SLACK_M] の和を超えたら遠回りとして外す。 */
  private const val DETOUR_RATIO = 2.0
  private const val DETOUR_SLACK_M = 3000.0

  /** 最もよい乗り継ぎと次の乗り継ぎの差がこれより小さければ、絞れないとみなす。 */
  private const val MARGIN_M = 100.0

  /** 出発と到着の駅がこれより近ければ、電車の移動とみなさない。 */
  private const val MIN_DISTANCE_M = 500.0

  /** 乗っている間に精度のよい点が 1 つもなく、これより長く乗っていれば、地下にいたとみなす。 */
  private const val UNDERGROUND_MS = 6 * 60_000L

  /** 駅で待つか歩いているとみなす速さの上限（秒速 2.2m、時速 8km）。これより速ければ電車で進んでいる。 */
  private const val STOP_SPEED = 8_000.0 / 3600

  /** 乗り物としか分からない短い移動で、乗る前と降りた後の点が駅の前にあるとみなす距離。 */
  private const val HOP_STATION_M = 150.0

  /**
   * 乗り物としか分からない短い移動を電車とみなす速さの下限（秒速 5.6m、時速 20km）。
   * 駅の前から駅の前へ走る路線バスは、停留所で止まるので時速 10〜15km ほどにしかならない。
   * 電車は 1〜3 駅の間でも時速 25〜45km で走る。速さは駅で最後に取れた点から次の駅で最初に取れた点までで測るので、
   * ホームで待った分も入り、実際より遅く出る。
   */
  private const val HOP_MIN_SPEED = 20_000.0 / 3600

  /**
   * 乗り物としか分からない短い移動を電車とみなす速さの上限（秒速 27.8m、時速 100km）。
   * 在来線の最高速度はほとんどが時速 130km 以下で、数駅の間では加速と減速が入るので、駅から駅の平均は時速 100km に届かない。
   * これを超えるのは、点が飛んだか、時刻のずれた点である。新幹線の短い乗車は認めない。
   */
  private const val HOP_MAX_SPEED = 100_000.0 / 3600

  /** 乗り物としか分からない短い移動では、線路の道のりが駅と駅の直線のこの倍を超えたら、線路に沿って進んだとみなさない。 */
  private const val HOP_DETOUR_RATIO = 1.5

  /**
   * 乗り換え 1 回にかかる最低の時間。短い乗車でほかの乗り継ぎを比べる相手にするか決めるときに使う。
   * 同じホームの向かいでも、降りてから次の電車が出るまでに 1〜2 分はかかり、別のホームや別の会社の駅へ歩けばさらにかかる。
   */
  private const val TRANSFER_MIN_MS = 2 * 60_000L

  /**
   * 短い乗車で、ほかの乗り継ぎの駅が、本物の候補の駅よりこれだけ遠くても、乗り降りした点からはどちらとも決められないとみなす。
   * 鉄道データの駅はホームの中ほどの 1 点で、ホームは 100〜200m あり、市街地の位置の誤差も数十 m ある。
   * 決まった距離で切ると、点が 2 つの駅の中ほどにあるとき、境目のわずかな差で片方だけが残る。
   */
  private const val RIVAL_SLACK_M = 100.0

  /**
   * 短い乗車で、乗る前の最後の点か降りた後の最初の点から [CONFLICT_MS] のうちに、選んだ駅の前にない点があり、それがほかの駅の前にあるか、
   * 選んだ駅から [RIVAL_MAX_M] より離れていれば、端の位置が決まらないとみなす。
   * 取り込んだ記録では、離れた所の点が同じ時刻で入っていることがある。精度の値の大小では、どちらにいたのかを決めない。
   * 選んだ駅の前を少しだけ外れ、ほかの駅の前でもない点は、同じ駅のそばの位置のぶれとみなす。
   */
  private const val CONFLICT_MS = 5_000L

  /**
   * 短い乗車で、乗り物の区切りの点を順にたどった道のりが、線路の道のりのこの倍を超えたら、その線路では区切りの移動を説明できないとみなす。
   * 駅で待つ間の位置のぶれや、区切りの端に混じる歩きの分を見込んでも、同じ線路を進んだならこれほど長くはならない。
   */
  private const val HOP_PATH_RATIO = 1.3

  /** 短い乗車で比べる相手にする駅の、乗り降りした点からの距離の上限。 */
  private const val RIVAL_MAX_M = 300.0

  /**
   * 短い乗車で、降りた後から区切りの終わりまでの点を、駅を出て歩き出した点とみなす、降りた駅からの距離の上限。
   * 鉄道データの駅はホームの中ほどの 1 点で、出口はそこから 100m を超えて離れることがあり、出てすぐの点が駅の前（[HOP_STATION_M]）を外れる。
   * 降りた点から測る速さでは決めない。降りた点がホームのどこで取れたかで、出口までの距離が変わるため。
   * そのため、降りた駅の前に着いてから、線路を離れてこの距離の内をタクシーなどで進んだ場合は、歩き出したのと見分けられない。
   */
  private const val HOP_WALK_OUT_M = 200.0

  /**
   * 短い乗車で、降りた後の駅の前にない点を駅を出て歩き出した点とみなすのに、降りた駅の路線の線路から離れていなければならない距離。
   * 降りた駅に止まった電車がそのまま次の駅へ走り出すと、線路の上で駅から 150〜200m 先の点が取れ、歩き出した点と見分けられない。
   * 市街地の位置の誤差は数十 m なので、線路の上を進んだ点はこれより線路に近く出る。
   * 乗った駅と降りた駅を決めるときも、駅を通り過ぎた先の線路の上の点を見分けるのに使う（[passed]）。
   */
  private const val HOP_WALK_OFF_TRACK_M = 50.0

  private const val SHINKANSEN = "新幹線"

  /** 乗り換え 2 回の候補を調べる上限。これを超えたら絞れないとみなす。 */
  private const val MAX_CANDIDATES = 5000

  /**
   * [move] のうち、[rideStart] から [rideEnd] までの区切り（[Leg]）で乗った路線を推測する。[mode] はその区切りの手段。
   * 電車か、種類の分からない乗り物のときだけ推測する。
   * 乗った駅と降りた駅は、区切りの前後の点（前後の徒歩の区切りの点を含む）から探すので、[move] は移動の全体を渡す。
   */
  fun guess(
    move: Move,
    rideStart: Long,
    rideEnd: Long,
    mode: MoveMode,
    network: RailNetwork,
  ): RailRoute? {
    val knownTrain = mode == MoveMode.TRAIN
    if (!knownTrain && mode != MoveMode.VEHICLE) return null

    val anchors = move.path.filter { it.accuracyM <= ANCHOR_ACCURACY_M }
    // 乗った駅と降りた駅は、遅く動いていたのが速く動き出した点と、速く動いていたのが遅くなった点にいちばん近い駅とする。
    // 知らせは遅れて届くので、知らせの時刻の点は、もう電車が出たあとの車内の点のことがある
    // 途中の駅で 1 分ほど止まると、そこでも速さが変わるので、乗った駅はいちばん早く、降りた駅はいちばん遅く変わった点とする。
    // 探すのは乗る前後の数分だけにする。広げると、駅へ来た自転車やバスが動き出した点を、電車の出た点と取り違える
    val boardedAt = turns(anchors, rideStart - BEFORE_RIDE_MS, rideStart + AFTER_RIDE_MS, toFast = true).firstOrNull()
    val leftAt = turns(anchors, rideEnd - AFTER_RIDE_MS, rideEnd + BEFORE_RIDE_MS, toFast = false).lastOrNull()
    // 速さの変わった点のそばの駅も候補にする。知らせが遅れると、乗る前後の時間に駅にいた点が入らないため
    val origins = stationsNear(network, (boarding(anchors, rideStart) + boardedAt.orEmpty()).distinct())
    val destinations = stationsNear(network, (alighting(anchors, rideEnd) + leftAt.orEmpty()).distinct())
    if (origins.isEmpty() || destinations.isEmpty()) return null

    val ridePoints = move.path.filter { it.accuracyM <= FIT_ACCURACY_M && it.timeMs > rideStart && it.timeMs < rideEnd }
    val maxFit = if (knownTrain) MAX_FIT_M else VEHICLE_MAX_FIT_M
    // 線路と比べる点がない候補は、電車と分かっているときか、地下にいたらしいときだけ認める。
    // 乗り物としか分からない短い移動では、車やバスでも比べる点が残らないことがあるため
    val middle = move.path.filter { it.accuracyM <= FIT_ACCURACY_M && it.timeMs > rideStart + AFTER_RIDE_MS && it.timeMs < rideEnd - AFTER_RIDE_MS }
    val allowNoFit = knownTrain || (rideEnd - rideStart >= UNDERGROUND_MS && middle.isEmpty())
    // 短い移動でも、駅の前から同じ路線の駅の前へ電車らしい速さで着いていれば、比べる点がなくても認める。
    // 比べる点がない候補をもともと認める場面（電車と分かっているか、地下にいたらしい）では使わず、これまでと同じ決め方にする
    val hop = if (allowNoFit) null else Hop(network, anchors, move.path, rideStart, rideEnd)
    val scorer = Scorer(network, ridePoints, hop)
    // 駅を通り過ぎた先の線路の上の点がないかは、速さの変わった点と隣の点に、それと同じ時刻の点も足して見る。
    // 同じ時刻の点は並び順で速さの変わった点が入れ替わるので、どの順に並んでいても同じ答えにする
    val twins = { ps: List<LocationPoint>? -> ps.orEmpty().flatMap { p -> anchors.filter { it.timeMs == p.timeMs } }.distinct() }
    val boardedNear = twins(boardedAt)
    val leftNear = twins(leftAt)
    val sure = { c: Scored -> c.hop || (nearest(network, boardedAt, c.origin) && nearest(network, leftAt, c.destination)) }
    // 通り過ぎた先の点は、候補を絞るのには使わず、駅の名前を出すかどうかだけに使う。
    // 降りた駅の両側に乗り換えの駅があると、通り過ぎた先の点が片方の向きから来た候補の線路の上に乗り、その候補だけが残るため
    val passes = { c: Scored ->
      !c.hop &&
        (
          boardedNear.any { passed(network, anchors, it, c.origin, cut(c.tracks.first(), c.origin, keepStart = false), alighted = false) } ||
            leftNear.any { passed(network, anchors, it, c.destination, cut(c.tracks.last(), c.destination, keepStart = true), alighted = true) }
        )
    }
    // 出発の駅から乗れる路線に途中で乗り換える乗り継ぎや、到着の駅を通る路線から乗り換える乗り継ぎは、遠回りなので外す
    val originLines = origins.map { it.line }.toSet()
    val destinationLines = destinations.map { it.line }.toSet()
    val sensible = { c: Candidate ->
      c.legs.drop(1).none { it.first.line in originLines } && c.legs.dropLast(1).none { it.first.line in destinationLines }
    }

    val few = mutableListOf<Candidate>()
    for (o in origins) {
      for (d in destinations) {
        direct(o, d)?.let { few += it }
        few += oneTransfer(network, o, d)
      }
    }
    when (
      val decision =
        decide(
          few.filter(sensible).mapNotNull(scorer::score),
          few.filter(sensible).mapNotNull(scorer::rival),
          maxFit,
          allowNoFit,
          sure,
          passes,
        )
    ) {
      is Decision.Accept -> return decision.route
      Decision.Ambiguous -> return null
      Decision.None -> Unit
    }

    // 乗り換えが 0 回か 1 回で線路に合う乗り継ぎがなければ、2 回まで広げる
    val more = few.toMutableList()
    for (o in origins) {
      for (d in destinations) {
        more += twoTransfers(network, o, d)
        if (more.size > MAX_CANDIDATES) return null
      }
    }
    return (
      decide(
        more.filter(sensible).mapNotNull(scorer::score),
        more.filter(sensible).mapNotNull(scorer::rival),
        maxFit,
        allowNoFit,
        sure,
        passes,
      ) as? Decision.Accept
    )?.route
  }

  /**
   * [fromMs] から [toMs] までの点のうち、動きの速さが変わった点。[toFast] なら遅いのから速いのへ、そうでなければ速いのから遅いのへ変わった点とする。
   * 前か後ろに点がなければ、その側は遅かったとみなす。時刻順に返す。
   * 返すのは、変わった点と、遅かった側の隣の点の組である。駅で待つ間は点がまばらなので、
   * 遅い区間の点の間に発車があると、変わった点はもう駅を出た車内の点になり、遅かった側の隣の点が駅にいた点になる。
   */
  private fun turns(
    points: List<LocationPoint>,
    fromMs: Long,
    toMs: Long,
    toFast: Boolean,
  ): List<List<LocationPoint>> {
    fun slow(
      a: LocationPoint?,
      b: LocationPoint?,
    ): Boolean {
      if (a == null || b == null || b.timeMs <= a.timeMs) return true
      return Geo.distanceM(a, b) / ((b.timeMs - a.timeMs) / 1000.0) <= STOP_SPEED
    }
    return points.indices
      .filter { i -> points[i].timeMs in fromMs..toMs }
      .filter { i ->
        val before = slow(points.getOrNull(i - 1), points[i])
        val after = slow(points[i], points.getOrNull(i + 1))
        if (toFast) before && !after else !before && after
      }.map { i -> listOfNotNull(points[i], points.getOrNull(if (toFast) i - 1 else i + 1)) }
  }

  /**
   * [station] が、[points] のうち同じ路線の駅がそばにある最初の点から、いちばん近い同じ路線の駅か。
   * [points] は速さの変わった点と、その遅かった側の隣の点である。
   */
  private fun nearest(
    network: RailNetwork,
    points: List<LocationPoint>?,
    station: RailStation,
  ): Boolean {
    val near =
      points.orEmpty().firstNotNullOfOrNull { p ->
        network
          .stationsNear(p.latitude, p.longitude, STATION_M)
          .filter { it.line == station.line }
          .minByOrNull { Geo.distanceM(p.latitude, p.longitude, it.latitude, it.longitude) }
      }
    return near?.id == station.id
  }

  /**
   * [p] が、[station] を通り過ぎた先の線路の上の点か。降りる側なら、駅に止まった電車がそのまま次の駅の方へ走り出した点、
   * 乗る側なら、前の駅の方からまだ走ってきている点である。
   * [station] の前（[HOP_STATION_M] 以内）の外で、[station] の路線の線路から [HOP_WALK_OFF_TRACK_M] 以内にあり、
   * 乗り降りした区間の線路 [ridden] からは離れている点をそうみなす。線路の上の点は、電車で進んだ点と見分けられない。
   * ただし、駅の構内とみなす範囲（[NEAR_STATION_M]）の内の点で、降りる側ならすぐ後の点、乗る側ならすぐ前の点から見て止まっていれば、
   * ホームの端や、線路沿いの出口へ向かう所にいたとみなす。ホームは 100〜300m あり、駅はその中ほどの 1 点だからである。
   * すぐ後（前）の点は [LOOKBACK_MS] のうちで探し、なければ記録が途切れたとみなす。同じ時刻の点がいくつかあれば、どれか 1 つで止まっていればよい。
   */
  private fun passed(
    network: RailNetwork,
    anchors: List<LocationPoint>,
    p: LocationPoint,
    station: RailStation,
    ridden: Track,
    alighted: Boolean,
  ): Boolean {
    val distanceM = Geo.distanceM(p.latitude, p.longitude, station.latitude, station.longitude)
    if (distanceM <= HOP_STATION_M) return false
    if (distanceToTrack(p, ridden) <= HOP_WALK_OFF_TRACK_M) return false
    if (distanceToLine(p, network.lines[station.line]) > HOP_WALK_OFF_TRACK_M) return false
    if (distanceM > NEAR_STATION_M) return true
    val window = if (alighted) p.timeMs + 1..p.timeMs + LOOKBACK_MS else p.timeMs - LOOKBACK_MS..<p.timeMs
    val nearby = anchors.filter { it.timeMs in window }
    val nextMs = (if (alighted) nearby.minOfOrNull { it.timeMs } else nearby.maxOfOrNull { it.timeMs }) ?: return true
    return nearby.filter { it.timeMs == nextMs }.none { Geo.distanceM(p, it) / (abs(it.timeMs - p.timeMs) / 1000.0) <= STOP_SPEED }
  }

  /**
   * [track] を、線路の上で [station] にいちばん近い所で切る。[keepStart] なら始まりからその所まで、そうでなければその所から終わりまでを残す。
   * 線路の網の端は、駅にいちばん近い線路の点で、駅から 100m を超えて先へずれていることがある。
   */
  private fun cut(
    track: Track,
    station: RailStation,
    keepStart: Boolean,
  ): Track {
    val n = track.latitudes.size
    if (n < 2) return track
    val k = cos(Math.toRadians(station.latitude))

    fun x(i: Int) = (track.longitudes[i] - station.longitude) * k

    fun y(i: Int) = track.latitudes[i] - station.latitude
    var best = Double.POSITIVE_INFINITY
    var at = 0
    var along = 0.0
    for (i in 0 until n - 1) {
      val dx = x(i + 1) - x(i)
      val dy = y(i + 1) - y(i)
      val length2 = dx * dx + dy * dy
      val t = if (length2 == 0.0) 0.0 else ((-x(i) * dx - y(i) * dy) / length2).coerceIn(0.0, 1.0)
      val d = hypot(x(i) + t * dx, y(i) + t * dy)
      if (d < best) {
        best = d
        at = i
        along = t
      }
    }
    val lat = track.latitudes[at] + (track.latitudes[at + 1] - track.latitudes[at]) * along
    val lon = track.longitudes[at] + (track.longitudes[at + 1] - track.longitudes[at]) * along
    return if (keepStart) {
      Track(0.0, track.latitudes.copyOfRange(0, at + 1) + lat, track.longitudes.copyOfRange(0, at + 1) + lon)
    } else {
      Track(0.0, doubleArrayOf(lat) + track.latitudes.copyOfRange(at + 1, n), doubleArrayOf(lon) + track.longitudes.copyOfRange(at + 1, n))
    }
  }

  /** 乗る前後の点。直前の点も足す。駅で待つ間は点がまばらになるので。 */
  private fun boarding(
    points: List<LocationPoint>,
    rideStart: Long,
  ): List<LocationPoint> {
    val around = points.filter { it.timeMs in rideStart - BEFORE_RIDE_MS..rideStart + AFTER_RIDE_MS }
    val last = points.lastOrNull { it.timeMs in rideStart - LOOKBACK_MS..rideStart }
    return (around + listOfNotNull(last)).distinct()
  }

  /** 降りる前後の点。直後の点も足す。 */
  private fun alighting(
    points: List<LocationPoint>,
    rideEnd: Long,
  ): List<LocationPoint> {
    val around = points.filter { it.timeMs in rideEnd - AFTER_RIDE_MS..rideEnd + BEFORE_RIDE_MS }
    val first = points.firstOrNull { it.timeMs in rideEnd..rideEnd + LOOKBACK_MS }
    return (around + listOfNotNull(first)).distinct()
  }

  private fun stationsNear(
    network: RailNetwork,
    points: List<LocationPoint>,
  ): List<RailStation> = points.flatMap { network.stationsNear(it.latitude, it.longitude, STATION_M) }.distinct()

  /** 乗り継ぎの候補。[legs] は乗った駅と降りた駅の組を順に並べたもの。 */
  private class Candidate(
    val legs: List<Pair<RailStation, RailStation>>,
  )

  private fun direct(
    o: RailStation,
    d: RailStation,
  ): Candidate? = if (o.line == d.line && o.id != d.id) Candidate(listOf(o to d)) else null

  private fun oneTransfer(
    network: RailNetwork,
    o: RailStation,
    d: RailStation,
  ): List<Candidate> {
    if (o.line == d.line) return emptyList()
    return network.stationsOf(o.line).flatMap { off ->
      network
        .transfers(off)
        .filter { on -> on.line == d.line && off.id != o.id && on.id != d.id }
        .map { on -> Candidate(listOf(o to off, on to d)) }
    }
  }

  private fun twoTransfers(
    network: RailNetwork,
    o: RailStation,
    d: RailStation,
  ): List<Candidate> {
    if (o.line == d.line) return emptyList()
    val straight = distance(o, d)
    val found = mutableListOf<Candidate>()
    for (off1 in network.stationsOf(o.line)) {
      if (off1.id == o.id) continue
      for (on2 in network.transfers(off1)) {
        if (on2.line == d.line) continue
        for (off2 in network.stationsOf(on2.line)) {
          if (off2.id == on2.id) continue
          for (on3 in network.transfers(off2)) {
            if (on3.line != d.line || on3.id == d.id) continue
            // 線路を引く前に、駅の直線距離で大きな遠回りを外す
            val roughM = distance(o, off1) + distance(on2, off2) + distance(on3, d)
            if (roughM <= DETOUR_RATIO * straight + DETOUR_SLACK_M) found += Candidate(listOf(o to off1, on2 to off2, on3 to d))
          }
        }
      }
    }
    return found
  }

  private fun distance(
    a: RailStation,
    b: RailStation,
  ): Double = Geo.distanceM(a.latitude, a.longitude, b.latitude, b.longitude)

  /**
   * [points] を時刻順にたどった道のり。同じ時刻の点は、どの順に並べてもこれより長くならない長さで測り、並び順で答えが変わらないようにする。
   * 時刻の隣り合う 2 つの組の間は、組の点どうしのいちばん遠い距離とし、同じ時刻の組の中は、組の差し渡しを点の数より 1 少ない回数だけ足す。
   * 同じ時刻の点がなければ、点を順に結んだ道のりと同じになる。
   */
  private fun longestPathM(points: List<LocationPoint>): Double {
    val groups =
      points
        .groupBy { it.timeMs }
        .toSortedMap()
        .values
        .toList()
    val farthest = { a: List<LocationPoint>, b: List<LocationPoint> -> a.maxOf { p -> b.maxOf { q -> Geo.distanceM(p, q) } } }
    return groups.zipWithNext(farthest).sum() + groups.sumOf { (it.size - 1) * farthest(it, it) }
  }

  /**
   * 乗り物としか分からない短い移動を、線路と比べる点がなくても電車とみなすかを決める。
   * 取り込んだ日や地下鉄では、2〜3 駅だけの乗車に途中の点が残らない。車やバスと取り違えないよう、次をすべて満たすときだけ認める。
   * - 乗り換えなしで、線路の道のりが駅と駅の直線から大きく外れない
   * - 乗る前に最後に取れた点が、出発の駅の前（[HOP_STATION_M] 以内）にあり、その路線ではその駅がいちばん近い
   * - そのあとに最初に取れた到着の駅の前の点も同じで、その路線ではその駅がいちばん近い
   * - その 2 点の間（乗り物の区切りの外も含む）の点が、どれも乗った駅か降りた駅の近くにあるか、精度のよい点なら線路の近くに、
   *   精度の粗い点なら線路の上の途中の駅の近くにある。
   *   知らせは遅れて届くので、走り出した直後の点は前の徒歩の区切りに入る。線路から離れた道を走った車を外すため、区切りの外の点も見る
   * - その 2 点の間の時間で線路の道のりを進む速さが、路線バスでは出ない速さ（[HOP_MIN_SPEED]）以上で、在来線で出る速さ（[HOP_MAX_SPEED]）以下
   * - その 2 点と同じころ（[CONFLICT_MS] のうち）に、駅を探すのに使わない精度の粗い点がない。精度の値の大小では、どちらにいたのかを決めない
   * これを満たしても、路線名を出すのは、出発と到着の駅の候補をつなぐ乗り継ぎ（乗り換えのあるものを含む）が 1 通りしかなく、
   * 途中の点が線路に合う候補もないときだけである（[decide]）。並ぶ路線の線路が少し長いだけで、速さの下限を片方だけが上回ることがあるので、
   * 速さで候補を絞ってから比べることはしない。
   */
  private class Hop(
    private val network: RailNetwork,
    private val points: List<LocationPoint>,
    /** 精度で絞る前の点。間に線路を離れた点がないかを見るのに使う。 */
    private val all: List<LocationPoint>,
    private val rideStart: Long,
    private val rideEnd: Long,
  ) {
    /** 条件を満たせば、乗る前に最後に取れた点と降りた後に最初に取れた点を返す。満たさなければ null。 */
    fun span(
      origin: RailStation,
      destination: RailStation,
      track: Track,
    ): HopSpan? {
      if (origin.line != destination.line || track.lengthM > HOP_DETOUR_RATIO * distance(origin, destination)) return null
      // 同じ時刻の点が重なっていても、精度の値ではどれかを選ばない。比べる相手は、端と同じころのすべての点から見る（[HopSpan.rivals]）
      val left = points.lastOrNull { it.timeMs in rideStart - LOOKBACK_MS..rideEnd && fronts(it, origin) } ?: return null
      // 降りた後に最初に取れた時刻の点が駅の前でなければ認めない。駅の前の点を探して先へ進むと、降りてから隣の駅の前まで歩いた点を拾う
      val arrivedMs = points.firstOrNull { it.timeMs > left.timeMs }?.timeMs?.takeIf { it <= rideEnd + LOOKBACK_MS } ?: return null
      val arrived = points.firstOrNull { it.timeMs == arrivedMs && fronts(it, destination) } ?: return null
      // 端と同じころに、ほかの駅の前の点か、選んだ駅から大きく離れた点があれば、どちらにいたのか分からない
      val conflicting = { end: LocationPoint, station: RailStation ->
        points.any { p ->
          abs(p.timeMs - end.timeMs) <= CONFLICT_MS &&
            !fronts(p, station) &&
            (
              Geo.distanceM(p.latitude, p.longitude, station.latitude, station.longitude) > RIVAL_MAX_M ||
                network.stationsNear(p.latitude, p.longitude, HOP_STATION_M).any { it.id != station.id }
            )
        }
      }
      if (conflicting(left, origin) || conflicting(arrived, destination)) return null
      // 精度の粗い点は駅を探すのに使わないので、端と同じころにあれば、精度の値で端の点を選んだことになる
      val coarse = { end: LocationPoint -> all.any { abs(it.timeMs - end.timeMs) <= CONFLICT_MS && it.accuracyM > ANCHOR_ACCURACY_M } }
      if (coarse(left) || coarse(arrived)) return null
      // 乗り物の区切りの始まりから乗る前の点までは、どれも駅の前になければならない。
      // 区切りの途中で乗り換えの駅の前を通った点を乗る前の点にすると、乗り換える前の路線が抜ける。
      // ここからは、精度の粗い点も含めて見る。精度の値で、どの点を見るかを決めないため
      if (all.any { it.timeMs >= rideStart && it.timeMs < left.timeMs && !fronts(it, origin) }) return null
      // 降りた後の点から区切りの終わりまでは、駅の前の点のほかに、駅を出て歩き出したとみなせる、降りた駅のそばの点だけを認める。
      // 駅から離れた点や、同じ路線のほかの駅の前の点は、降りた駅からさらに乗り物で進んだ点とみなす
      // 線路の上の点は、降りた駅に止まった電車がそのまま次の駅へ走り出した点かもしれないので認めない
      val walkedOut = { p: LocationPoint ->
        Geo.distanceM(p.latitude, p.longitude, destination.latitude, destination.longitude) <= HOP_WALK_OUT_M &&
          network.stationsNear(p.latitude, p.longitude, HOP_STATION_M).none { it.line == destination.line } &&
          distanceToLine(p, network.lines[destination.line]) > HOP_WALK_OFF_TRACK_M
      }
      if (all.any { it.timeMs > arrived.timeMs && it.timeMs <= rideEnd && !fronts(it, destination) && !walkedOut(it) }) return null
      if (longestPathM(all.filter { it.timeMs in rideStart..rideEnd }) > HOP_PATH_RATIO * track.lengthM) return null
      val between = all.filter { it.timeMs > left.timeMs && it.timeMs < arrived.timeMs }
      val near = { p: LocationPoint, stations: List<RailStation> ->
        stations.any { Geo.distanceM(p.latitude, p.longitude, it.latitude, it.longitude) <= NEAR_STATION_M }
      }
      // 地下では精度の粗い点が途中の駅のそばで取れることがあるので、粗い点に限って線路の上の途中の駅のそばも認める
      val stops = network.stationsOf(origin.line).filter { distanceToTrack(it.latitude, it.longitude, track) <= VEHICLE_MAX_FIT_M }
      val onRoute = { p: LocationPoint ->
        near(p, listOf(origin, destination)) ||
          if (p.accuracyM <= FIT_ACCURACY_M) distanceToTrack(p, track) <= VEHICLE_MAX_FIT_M else near(p, stops)
      }
      if (!between.all(onRoute)) return null
      val around = { end: LocationPoint -> points.filter { abs(it.timeMs - end.timeMs) <= CONFLICT_MS } }
      return HopSpan(left, arrived, origin, destination, around(left), around(arrived)).takeIf {
        track.lengthM / (it.ms / 1000.0) in
          HOP_MIN_SPEED..HOP_MAX_SPEED
      }
    }

    /** [p] が [station] の前にあり、[station] の路線の駅のうち [station] がいちばん近いか。 */
    private fun fronts(
      p: LocationPoint,
      station: RailStation,
    ): Boolean =
      network
        .stationsNear(p.latitude, p.longitude, HOP_STATION_M)
        .filter { it.line == station.line }
        .minByOrNull { Geo.distanceM(p.latitude, p.longitude, it.latitude, it.longitude) }
        ?.id == station.id
  }

  /**
   * 短い乗車として認めた候補の、乗る前に最後に取れた点 [left] と、降りた後に最初に取れた点 [arrived]。
   * [lefts] と [arriveds] は、それぞれの点と同じころ（[CONFLICT_MS] のうち）に取れたすべての点で、自分を含む。
   */
  private class HopSpan(
    val left: LocationPoint,
    val arrived: LocationPoint,
    private val origin: RailStation,
    private val destination: RailStation,
    private val lefts: List<LocationPoint>,
    private val arriveds: List<LocationPoint>,
  ) {
    val ms: Long get() = arrived.timeMs - left.timeMs

    /**
     * [c] を、この乗車の比べる相手にするか。乗った駅と降りた駅の両方の端で、乗り降りした点から見て本物の候補が相手に勝っているときだけ、相手にしない。
     * 勝っているとは、どちらの端でも相手の駅の方が [RIVAL_SLACK_M] を超えて近くはなく、少なくとも一方の端で本物の駅の方が [RIVAL_SLACK_M] を超えて近いことである。
     * 点が 2 つの駅の中ほどにあるときや、乗る側と降りる側で近い駅が逆になるときは、相手にする。
     * ただし、相手の駅が乗り降りした点から [RIVAL_MAX_M] より遠いか、線路を在来線の上限の速さで走り、乗り換えに最低の時間をかけても、
     * 乗り降りした点の間の時間のうちに乗り切れない乗り継ぎは相手にしない。速さの下限や線路との合い方では絞らない。
     * 端と同じころに点がいくつもあれば、どの組み合わせから見ても本物の候補が勝っているか乗り切れないときだけ相手にしない。
     * 乗り切れるかも、組み合わせごとにその 2 点の間の時間で決める。精度の値ではどれかを選ばない
     */
    fun rivals(c: Rival): Boolean = lefts.any { l -> arriveds.any { a -> rivalsFrom(l, a, c) } }

    private fun rivalsFrom(
      left: LocationPoint,
      arrived: LocationPoint,
      c: Rival,
    ): Boolean {
      val ends = listOf(distance(left, origin) to distance(left, c.origin), distance(arrived, destination) to distance(arrived, c.destination))
      if (ends.any { (_, rival) -> rival > RIVAL_MAX_M }) return false
      // 乗り切れるかは、この組み合わせの 2 点の間の時間で決める。端と同じころの別の点からなら、乗り切れることがある
      if (c.lengthM / HOP_MAX_SPEED * 1000 + TRANSFER_MIN_MS * c.transfers > arrived.timeMs - left.timeMs) return false
      val rivalNearer = ends.any { (mine, rival) -> rival + RIVAL_SLACK_M < mine }
      val mineNearer = ends.any { (mine, rival) -> mine + RIVAL_SLACK_M < rival }
      return rivalNearer || !mineNearer
    }

    private fun distance(
      p: LocationPoint,
      s: RailStation,
    ): Double = Geo.distanceM(p.latitude, p.longitude, s.latitude, s.longitude)
  }

  /** 短い乗車の比べる相手にするかを決めるための乗り継ぎ。駅と駅が近すぎたり遠回りだったりして点数を付けないものも含む。 */
  private class Rival(
    val lines: List<String>,
    val origin: RailStation,
    val destination: RailStation,
    val lengthM: Double,
    val transfers: Int,
  )

  /** 線路を引いて点を当てた候補。[fit] は点と線路の離れ具合の平均で、当てる点がなければ null。 */
  private class Scored(
    val route: RailRoute,
    val score: Double,
    val fit: Double?,
    /** 同じ名前の駅で JR の在来線どうしを乗り継いでいる。正式な線名の境目で、乗り換えていないことが多い。 */
    val jrThrough: Boolean,
    val origin: RailStation,
    val destination: RailStation,
    /** 線路の道のりの和。 */
    val lengthM: Double,
    /** 乗り換えの回数。 */
    val transfers: Int,
    /** 乗った順の、乗った駅から降りた駅までの線路。 */
    val tracks: List<Track>,
    /** 線路と比べる点がないが、駅の前から駅の前への短い移動として認めたとき（[Hop]）、乗る前と降りた後の点。 */
    val hopSpan: HopSpan? = null,
  ) {
    val hop: Boolean get() = hopSpan != null

    fun withoutHop(): Scored = Scored(route, score, fit, jrThrough, origin, destination, lengthM, transfers, tracks)

    fun withStations(stations: List<List<String>>): Scored =
      Scored(route.copy(stations = stations), score, fit, jrThrough, origin, destination, lengthM, transfers, tracks, hopSpan)
  }

  private class Scorer(
    private val network: RailNetwork,
    private val points: List<LocationPoint>,
    private val hop: Hop?,
  ) {
    /** [candidate] を比べる相手として見るための形。線路が引けなければ null。駅と駅の近さや遠回りでは外さない。 */
    fun rival(candidate: Candidate): Rival? {
      val length = candidate.legs.sumOf { (from, to) -> network.track(from, to)?.lengthM ?: return null }
      val lines = candidate.legs.map { network.lines[it.first.line].name }
      return Rival(lines, candidate.legs.first().first, candidate.legs.last().second, length, candidate.legs.size - 1)
    }

    fun score(candidate: Candidate): Scored? {
      val o = candidate.legs.first().first
      val d = candidate.legs.last().second
      val straight = distance(o, d)
      if (straight < MIN_DISTANCE_M) return null
      val tracks = candidate.legs.map { (from, to) -> network.track(from, to) ?: return null }
      val length = tracks.sumOf { it.lengthM }
      if (length > DETOUR_RATIO * straight + DETOUR_SLACK_M) return null
      val counted =
        points.filter {
          Geo.distanceM(it.latitude, it.longitude, o.latitude, o.longitude) > NEAR_STATION_M &&
            Geo.distanceM(it.latitude, it.longitude, d.latitude, d.longitude) > NEAR_STATION_M
        }
      val fit = if (counted.isEmpty()) null else counted.map { p -> min(FIT_CAP_M, tracks.minOf { distanceToTrack(p, it) }) }.average()
      val score = (fit ?: 0.0) + TRANSFER_PENALTY_M * (candidate.legs.size - 1) + DETOUR_WEIGHT * (length - straight)
      val jrThrough = candidate.legs.zipWithNext().any { (a, b) -> isJrThrough(a.second, b.first) }
      val transfers = candidate.legs.zipWithNext { a, b -> listOf(a.second.name, b.first.name).distinct() }
      val stations = listOf(listOf(o.name)) + transfers + listOf(listOf(d.name))
      val hopSpan = if (fit == null && candidate.legs.size == 1) hop?.span(o, d, tracks.single()) else null
      val route = RailRoute(candidate.legs.map { network.lines[it.first.line].name }, stations)
      return Scored(route, score, fit, jrThrough, o, d, length, candidate.legs.size - 1, tracks, hopSpan)
    }

    /**
     * N02 の JR の路線は正式な線名なので、山手線や京浜東北線の電車は東京駅などで東海道線と東北線に分かれる。
     * 同じ名前の駅で在来線どうしを乗り継ぐ候補は、乗っていない乗り換えを出しかねないので選ばない。
     */
    private fun isJrThrough(
      off: RailStation,
      on: RailStation,
    ): Boolean {
      val from = network.lines[off.line]
      val to = network.lines[on.line]
      return from.operator == RailLine.JR &&
        to.operator == RailLine.JR &&
        off.name == on.name &&
        !from.name.contains(SHINKANSEN) &&
        !to.name.contains(SHINKANSEN)
    }
  }

  private sealed interface Decision {
    data class Accept(
      val route: RailRoute,
    ) : Decision

    /** 線路に合う候補がない。 */
    data object None : Decision

    /** 線路に合う候補が複数あって絞れない。 */
    data object Ambiguous : Decision
  }

  private fun decide(
    scored: List<Scored>,
    rivals: List<Rival>,
    maxFit: Double,
    allowNoFit: Boolean,
    sure: (Scored) -> Boolean,
    passes: (Scored) -> Boolean,
  ): Decision {
    // 比べる点のない短い移動の候補（[Hop]）は、点数の上では線路にぴったり合うのと同じになる。
    // そのため、点が線路に合う候補があるか、ほかの乗り継ぎ（乗り換え 1 回までで、速さや点で外れるものも含む）があれば、Hop の印を使わない。
    // 印を外すと、順位付けも駅の決め方も、短い移動を認めないときと同じになる
    val fitted = scored.any { it.fit != null && it.fit <= maxFit }
    // 乗り換えのある乗り継ぎや、駅と駅が近すぎて点数を付けない乗り継ぎも比べる相手にするが、
    // 本物の候補が乗り降りした点から見て勝っているものや、その時間では乗り切れないものは数えない
    val spans = scored.mapNotNull { it.hopSpan }
    val onlyRoute =
      spans.isNotEmpty() &&
        (scored.filter { it.hop }.map { it.route.lines } + rivals.filter { r -> spans.any { it.rivals(r) } }.map { it.lines })
          .distinct()
          .size == 1
    val candidates = if (!fitted && onlyRoute) scored else scored.map { it.withoutHop() }
    // 同じ路線の並びは、乗り換えた駅が違っても同じ答えなので、いちばんよいものだけを残す
    val ranked =
      candidates
        .filter { if (it.fit == null) allowNoFit || it.hop else it.fit <= maxFit }
        .groupBy { it.route.lines }
        .map { (_, same) -> withStations(same.sortedBy { it.score }, sure, passes) }
        .sortedBy { it.score }
    val best = ranked.firstOrNull() ?: return Decision.None
    if (best.jrThrough) return Decision.Ambiguous
    val second = ranked.getOrNull(1)
    if (second != null && second.score - best.score < MARGIN_M) return Decision.Ambiguous
    return Decision.Accept(best.route)
  }

  /**
   * 同じ路線の並びの候補をまとめ、駅の名前を決める。[same] は点数のよい順に並んでいる。
   * 乗る前後の点には、電車が出てから次の駅のそばで取った点や、降りてから次の駅の方へ歩いた点も入るので、
   * 同じ路線の隣の駅も候補に残り、点数ではほとんど差がつかない。
   * そこで、点数の差が小さい候補のうち、乗った駅と降りた駅が、電車が出た点と着いた点（速さの変わった点）にいちばん近い駅であるものを選ぶ。
   * それが 1 通りに決まらなければ（乗り換えた駅だけが違う候補が残ったときを含む）、駅の名前を出さない。
   * 選んだ候補のどれかで、電車が出た点や着いた点のそばに駅を通り過ぎた先の点があれば（[passes]）、やはり駅の名前を出さない。
   */
  private fun withStations(
    same: List<Scored>,
    sure: (Scored) -> Boolean,
    passes: (Scored) -> Boolean,
  ): Scored {
    val best = same.first()
    val chosen = same.filter { it.score - best.score < MARGIN_M && sure(it) }
    val stations =
      chosen
        .takeIf { it.none(passes) }
        .orEmpty()
        .map { it.route.stations }
        .distinct()
        .singleOrNull()
        .orEmpty()
    return best.withStations(stations)
  }

  /** 点から路線の線路のいちばん近い所までの距離（メートル）。 */
  private fun distanceToLine(
    p: LocationPoint,
    line: RailLine,
  ): Double =
    line.polylines.minOfOrNull { coords ->
      val n = coords.size / 2
      val track = Track(0.0, DoubleArray(n) { coords[2 * it] / RailNetwork.SCALE }, DoubleArray(n) { coords[2 * it + 1] / RailNetwork.SCALE })
      distanceToTrack(p, track)
    } ?: Double.POSITIVE_INFINITY

  /** 点から線路までの距離（メートル）。点のまわりを平面に写して測る。 */
  private fun distanceToTrack(
    p: LocationPoint,
    track: Track,
  ): Double = distanceToTrack(p.latitude, p.longitude, track)

  private fun distanceToTrack(
    latitude: Double,
    longitude: Double,
    track: Track,
  ): Double {
    val k = cos(Math.toRadians(latitude))

    fun x(i: Int) = (track.longitudes[i] - longitude) * k * METERS_PER_DEGREE

    fun y(i: Int) = (track.latitudes[i] - latitude) * METERS_PER_DEGREE
    if (track.latitudes.size == 1) return hypot(x(0), y(0))
    var best = Double.POSITIVE_INFINITY
    for (i in 0 until track.latitudes.size - 1) {
      val ax = x(i)
      val ay = y(i)
      val dx = x(i + 1) - ax
      val dy = y(i + 1) - ay
      val length2 = dx * dx + dy * dy
      val t = if (length2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / length2).coerceIn(0.0, 1.0)
      best = min(best, hypot(ax + t * dx, ay + t * dy))
    }
    return best
  }

  private const val METERS_PER_DEGREE = 111_195.0
}
