package net.sudame.nikki.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** 架空の路線網を `scripts/rail_data.py` と同じ形式で書き、[RailNetwork.read] で読む。位置は [point] と同じく基準の地点からのメートルで書く。 */
class RailFixture {
  private class Line(
    val name: String,
    val operator: String,
    val polylines: List<List<Pair<Double, Double>>>,
  )

  private val lines = mutableListOf<Line>()
  private val stations = mutableListOf<Triple<String, Int, Pair<Double, Double>>>()

  /** 路線を足して番号を返す。[polylines] の点は（北へのメートル, 東へのメートル）。 */
  fun line(
    name: String,
    vararg polylines: List<Pair<Double, Double>>,
    operator: String = "見本鉄道",
  ): Int {
    lines += Line(name, operator, polylines.toList())
    return lines.lastIndex
  }

  fun station(
    name: String,
    line: Int,
    northM: Double,
    eastM: Double,
  ) {
    stations += Triple(name, line, northM to eastM)
  }

  fun build(source: String = "TEST"): RailNetwork {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { out ->
      out.write("NRL2".toByteArray())
      out.writeText(source)
      out.writeInt(lines.size)
      for (line in lines) {
        out.writeText(line.name)
        out.writeText(line.operator)
        out.writeInt(line.polylines.size)
        for (polyline in line.polylines) {
          val q = polyline.map { quantize(it) }
          out.writeInt(q.size)
          out.writeInt(q[0].first)
          out.writeInt(q[0].second)
          q.zipWithNext().forEach { (a, b) ->
            out.writeShort(b.first - a.first)
            out.writeShort(b.second - a.second)
          }
        }
      }
      out.writeInt(stations.size)
      for ((name, line, at) in stations) {
        val q = quantize(at)
        out.writeText(name)
        out.writeInt(line)
        out.writeInt(q.first)
        out.writeInt(q.second)
      }
    }
    return RailNetwork.read(ByteArrayInputStream(bytes.toByteArray()))
  }

  private fun quantize(at: Pair<Double, Double>): Pair<Int, Int> {
    val p = point(0, at.first, at.second)
    return Math.round(p.latitude * RailNetwork.SCALE).toInt() to Math.round(p.longitude * RailNetwork.SCALE).toInt()
  }

  private fun DataOutputStream.writeText(text: String) {
    val data = text.toByteArray(Charsets.UTF_8)
    writeInt(data.size)
    write(data)
  }
}

/** [from] から [to] まで、[everyM] ごとに点を打った線。両端を含む。 */
fun straightLine(
  from: Pair<Double, Double>,
  to: Pair<Double, Double>,
  everyM: Double = 1000.0,
): List<Pair<Double, Double>> {
  val length = Math.hypot(to.first - from.first, to.second - from.second)
  val steps = maxOf(1, Math.ceil(length / everyM).toInt())
  return (0..steps).map { i ->
    val r = i.toDouble() / steps
    (from.first + (to.first - from.first) * r) to (from.second + (to.second - from.second) * r)
  }
}
