package net.sudame.nikki.core

import java.time.LocalDate
import java.time.ZoneId

val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
val DAY: LocalDate = LocalDate.of(2026, 12, 6)
const val MINUTE = 60_000L

/** 点のできごとの行を「時刻 言葉」にして「 · 」でつなぐ。 */
fun markLines(
  marks: List<TimeMark>,
  date: LocalDate = DAY,
  zone: ZoneId = TOKYO,
): String = Format.markLines(marks, date, zone).joinToString(" · ") { it.text }

/** [DAY] の [hour] 時 [minute] 分（東京）の Unix 時刻。 */
fun at(
  hour: Int,
  minute: Int = 0,
  date: LocalDate = DAY,
): Long =
  date
    .atTime(hour, minute)
    .atZone(TOKYO)
    .toInstant()
    .toEpochMilli()

private const val BASE_LAT = 35.68
private const val BASE_LON = 139.76
private const val METERS_PER_DEGREE = 111_320.0

/** 基準の地点から、北へ [northM]、東へ [eastM] だけ離れた点。 */
fun point(
  timeMs: Long,
  northM: Double = 0.0,
  eastM: Double = 0.0,
  accuracyM: Float = 10f,
): LocationPoint =
  LocationPoint(
    timeMs = timeMs,
    latitude = BASE_LAT + northM / METERS_PER_DEGREE,
    longitude = BASE_LON + eastM / (METERS_PER_DEGREE * Math.cos(Math.toRadians(BASE_LAT))),
    accuracyM = accuracyM,
  )

/** [fromMs] から [toMs] まで、[everyMs] ごとに同じ場所の点を打つ。 */
fun still(
  fromMs: Long,
  toMs: Long,
  northM: Double = 0.0,
  eastM: Double = 0.0,
  everyMs: Long = MINUTE,
): List<LocationPoint> = (fromMs..toMs step everyMs).map { point(it, northM, eastM) }

/** [fromMs] から [toMs] まで、1 分ごとに北から北へまっすぐ進む点を打つ。両端は含めない。 */
fun walk(
  fromMs: Long,
  toMs: Long,
  fromNorthM: Double,
  toNorthM: Double,
): List<LocationPoint> {
  val steps = ((toMs - fromMs) / MINUTE).toInt()
  return (1 until steps).map { i ->
    val ratio = i.toDouble() / steps
    point(fromMs + i * MINUTE, northM = fromNorthM + (toNorthM - fromNorthM) * ratio)
  }
}

/** [traces] の前後とすき間を記録なしで埋めて、[date] のタイムラインにする。足どりは時刻順に重ならず並べて渡す。 */
fun dayTimeline(
  traces: List<DayTrace>,
  totalSteps: Long = 0,
  photos: List<Photo> = emptyList(),
  notes: List<Note> = emptyList(),
  date: LocalDate = DAY,
): DayTimeline {
  val start = DayClock.startOf(date, TOKYO)
  val end = DayClock.endOf(date, TOKYO)
  val filled = mutableListOf<DayTrace>()
  var cursor = start
  for (trace in traces) {
    if (trace.startMs > cursor) filled += DayGap(Gap(cursor, trace.startMs))
    filled += trace
    cursor = trace.endMs
  }
  if (cursor < end) filled += DayGap(Gap(cursor, end))
  return DayTimeline(date, start, end, totalSteps, emptyList(), filled, photos, notes)
}
