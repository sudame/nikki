package net.sudame.nikki.core

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * 鉄道の路線。[polylines] は線路の形で、緯度と経度を 10 万分の 1 度の整数にして交互に並べる。
 * 名前は事業者が違っても同じことがある（東武と京急の「大師線」など）。[operator] は事業者で、JR は会社を分けず [JR] とする。
 */
class RailLine(
  val name: String,
  val polylines: List<IntArray>,
  val operator: String = "",
) {
  companion object {
    const val JR = "JR"
  }
}

/** 路線ごとの駅。乗り換えのできる駅は、路線の数だけある。 */
data class RailStation(
  val id: Int,
  val name: String,
  val line: Int,
  val latitude: Double,
  val longitude: Double,
)

/** 2 つの駅の間の線路。[latitudes] と [longitudes] は線路に沿った点。 */
class Track(
  val lengthM: Double,
  val latitudes: DoubleArray,
  val longitudes: DoubleArray,
)

/**
 * 国土数値情報の鉄道データ（N02）を絞った、路線と駅の一覧。
 * 書き出しは `scripts/rail_data.py` が行う。[source] はもとにしたデータの版（例 N02-25）。
 * 線路の網は使う路線の分だけ作って覚える。いくつかのスレッドから使ってよい。
 */
class RailNetwork(
  val source: String,
  val lines: List<RailLine>,
  stations: List<RailStation>,
) {
  val stations: List<RailStation> = stations.mapIndexed { i, s -> s.copy(id = i) }

  private val byLine: Map<Int, List<RailStation>> = this.stations.groupBy { it.line }
  private val grid: Map<Long, List<RailStation>> = this.stations.groupBy { cellOf(it.latitude, it.longitude) }
  private val graphs = HashMap<Int, LineGraph>()
  private val transferCache = HashMap<Int, List<RailStation>>()

  fun stationsOf(line: Int): List<RailStation> = byLine[line].orEmpty()

  /** 中心から [radiusM] 以内の駅。 */
  fun stationsNear(
    latitude: Double,
    longitude: Double,
    radiusM: Double,
  ): List<RailStation> {
    val latCells = ceil(radiusM / CELL_M).toInt()
    val lonCells = ceil(radiusM / (CELL_M * cos(Math.toRadians(latitude)))).toInt()
    val row = floor(latitude / CELL_DEG).toLong()
    val col = floor(longitude / CELL_DEG).toLong()
    val found = mutableListOf<RailStation>()
    for (r in row - latCells..row + latCells) {
      for (c in col - lonCells..col + lonCells) {
        grid[key(r, c)]?.filterTo(found) { Geo.distanceM(latitude, longitude, it.latitude, it.longitude) <= radiusM }
      }
    }
    return found
  }

  /** [station] から歩いて乗り換えられる、ほかの路線の駅。 */
  @Synchronized
  fun transfers(station: RailStation): List<RailStation> =
    transferCache.getOrPut(station.id) {
      stationsNear(station.latitude, station.longitude, TRANSFER_M).filter { it.line != station.line }
    }

  /** 同じ路線の 2 つの駅の間の線路。線路がつながっていなければ null。 */
  @Synchronized
  fun track(
    from: RailStation,
    to: RailStation,
  ): Track? {
    if (from.line != to.line) return null
    val graph = graphs.getOrPut(from.line) { LineGraph(lines[from.line]) }
    return graph.track(graph.nearest(from.latitude, from.longitude), graph.nearest(to.latitude, to.longitude))
  }

  companion object {
    /** 駅と駅がこれより近ければ、歩いて乗り換えられるとみなす。 */
    const val TRANSFER_M = 300.0

    const val SCALE = 100_000.0
    private const val CELL_DEG = 0.01
    private const val CELL_M = CELL_DEG * 111_000
    private val MAGIC = "NRL2".toByteArray()

    private fun key(
      row: Long,
      col: Long,
    ): Long = (row shl 32) xor (col and 0xffffffffL)

    private fun cellOf(
      latitude: Double,
      longitude: Double,
    ): Long = key(floor(latitude / CELL_DEG).toLong(), floor(longitude / CELL_DEG).toLong())

    /** `scripts/rail_data.py` の書き出した形式を読む。 */
    fun read(input: InputStream): RailNetwork {
      val data = DataInputStream(input.buffered())
      val magic = ByteArray(MAGIC.size).also { data.readFully(it) }
      if (!magic.contentEquals(MAGIC)) throw IOException("鉄道データの形式が違う")
      val source = data.readText()
      val lines =
        List(data.readInt()) {
          val name = data.readText()
          val operator = data.readText()
          val polylines =
            List(data.readInt()) {
              val count = data.readInt()
              val coords = IntArray(count * 2)
              coords[0] = data.readInt()
              coords[1] = data.readInt()
              for (i in 1 until count) {
                coords[2 * i] = coords[2 * i - 2] + data.readShort()
                coords[2 * i + 1] = coords[2 * i - 1] + data.readShort()
              }
              coords
            }
          RailLine(name, polylines, operator)
        }
      val stations =
        List(data.readInt()) { i ->
          val name = data.readText()
          val line = data.readInt()
          val lat = data.readInt() / SCALE
          val lon = data.readInt() / SCALE
          RailStation(i, name, line, lat, lon)
        }
      return RailNetwork(source, lines, stations)
    }

    private fun DataInputStream.readText(): String {
      val bytes = ByteArray(readInt())
      readFully(bytes)
      return bytes.toString(Charsets.UTF_8)
    }
  }
}

/** 1 つの路線の線路を、点をつないだ網にしたもの。分かれ目のある路線でも、線路に沿った道のりを出せる。 */
private class LineGraph(
  line: RailLine,
) {
  private val lat: DoubleArray
  private val lon: DoubleArray
  private val edges: List<MutableList<Pair<Int, Double>>>
  private val searched = HashMap<Int, Pair<DoubleArray, IntArray>>()

  init {
    val index = HashMap<Long, Int>()
    val lats = mutableListOf<Double>()
    val lons = mutableListOf<Double>()
    val owner = mutableListOf<Int>()
    val links = mutableListOf<Pair<Int, Int>>()
    val ends = mutableListOf<Int>()
    line.polylines.forEachIndexed { p, coords ->
      var prev = -1
      for (i in 0 until coords.size / 2) {
        val k = (coords[2 * i].toLong() shl 32) xor (coords[2 * i + 1].toLong() and 0xffffffffL)
        val node =
          index.getOrPut(k) {
            lats += coords[2 * i] / RailNetwork.SCALE
            lons += coords[2 * i + 1] / RailNetwork.SCALE
            owner += p
            lats.size - 1
          }
        if (prev >= 0 && prev != node) links += prev to node
        prev = node
        if (i == 0 || i == coords.size / 2 - 1) ends += node
      }
    }
    lat = lats.toDoubleArray()
    lon = lons.toDoubleArray()
    edges = List(lat.size) { mutableListOf() }

    fun link(
      a: Int,
      b: Int,
    ) {
      val d = Geo.distanceM(lat[a], lon[a], lat[b], lon[b])
      edges[a] += b to d
      edges[b] += a to d
    }
    links.forEach { (a, b) -> link(a, b) }
    // 区間の端がほかの線とわずかにずれていることがあるので、近くの点とつなぐ
    for (end in ends.distinct()) {
      if (edges[end].size != 1) continue
      val near = (lat.indices).filter { owner[it] != owner[end] }.minByOrNull { Geo.distanceM(lat[end], lon[end], lat[it], lon[it]) }
      if (near != null && Geo.distanceM(lat[end], lon[end], lat[near], lon[near]) <= SNAP_M) link(end, near)
    }
  }

  fun nearest(
    latitude: Double,
    longitude: Double,
  ): Int {
    // 近さを比べるだけなので、平面に写した近似で足りる
    val k = cos(Math.toRadians(latitude))
    return lat.indices.minBy { hypot((lat[it] - latitude), (lon[it] - longitude) * k) }
  }

  fun track(
    from: Int,
    to: Int,
  ): Track? {
    val (dist, prev) = searched.getOrPut(from) { search(from) }
    if (dist[to].isInfinite()) return null
    val nodes = generateSequence(to) { prev[it].takeIf { p -> p >= 0 } }.toList().asReversed()
    return Track(dist[to], DoubleArray(nodes.size) { lat[nodes[it]] }, DoubleArray(nodes.size) { lon[nodes[it]] })
  }

  private fun search(from: Int): Pair<DoubleArray, IntArray> {
    val dist = DoubleArray(lat.size) { Double.POSITIVE_INFINITY }
    val prev = IntArray(lat.size) { -1 }
    dist[from] = 0.0
    val queue = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
    queue += 0.0 to from
    while (queue.isNotEmpty()) {
      val (d, node) = queue.poll()
      if (d > dist[node]) continue
      for ((next, w) in edges[node]) {
        if (d + w < dist[next]) {
          dist[next] = d + w
          prev[next] = node
          queue += dist[next] to next
        }
      }
    }
    return dist to prev
  }

  companion object {
    private const val SNAP_M = 50.0
  }
}
