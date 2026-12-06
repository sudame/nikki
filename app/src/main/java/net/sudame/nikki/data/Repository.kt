package net.sudame.nikki.data

import android.content.ContentValues
import android.database.Cursor
import androidx.core.database.sqlite.transaction
import net.sudame.nikki.core.ActivityEvent
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.Bounds
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.FirstVisit
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.ImportedVisit
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.SleepSegment
import net.sudame.nikki.core.SleepStatus
import net.sudame.nikki.core.SpotWeather
import net.sudame.nikki.core.WeatherSpot
import java.time.LocalDate

class Repository(
  private val db: Db,
) {
  fun addPoint(point: LocationPoint) {
    db.writableDatabase.insert(
      "point",
      null,
      ContentValues().apply {
        put("time_ms", point.timeMs)
        put("latitude", point.latitude)
        put("longitude", point.longitude)
        put("accuracy", point.accuracyM)
      },
    )
  }

  fun points(
    fromMs: Long,
    toMs: Long,
  ): List<LocationPoint> =
    query("SELECT time_ms, latitude, longitude, accuracy FROM point WHERE time_ms >= ? AND time_ms < ? ORDER BY time_ms, rowid", fromMs, toMs) {
      LocationPoint(it.getLong(0), it.getDouble(1), it.getDouble(2), it.getFloat(3))
    }

  /** [bounds] の範囲にある、[fromMs] から [toMs] までの点。同じ場所への過去の滞在を数えるのに使う。 */
  fun pointsWithin(
    bounds: Bounds,
    fromMs: Long,
    toMs: Long,
  ): List<LocationPoint> =
    query(
      "SELECT time_ms, latitude, longitude, accuracy FROM point WHERE time_ms >= ? AND time_ms < ? " +
        "AND latitude BETWEEN ? AND ? AND longitude BETWEEN ? AND ? ORDER BY time_ms",
      fromMs,
      toMs,
      bounds.minLatitude,
      bounds.maxLatitude,
      bounds.minLongitude,
      bounds.maxLongitude,
    ) { LocationPoint(it.getLong(0), it.getDouble(1), it.getDouble(2), it.getFloat(3)) }

  /** 記録（取り込んだ分を含む）のいちばん古い点の時刻。まだ記録がなければ null。 */
  fun firstPointTime(): Long? = query("SELECT MIN(time_ms) FROM point") { if (it.isNull(0)) null else it.getLong(0) }.firstOrNull()

  /**
   * [probe] の場所に、前に来たことがあるか。場所の索引（`point_spot`）で近くの点だけを読み、当たる点が見つかったところで読むのをやめる。
   * 索引は緯度の範囲でしか絞れないので、確実にそれを使うよう `INDEXED BY` で指す。
   */
  fun visitedBefore(probe: FirstVisit.Probe): Boolean {
    val b = probe.bounds
    val sql =
      "SELECT time_ms, latitude, longitude, accuracy FROM point INDEXED BY point_spot " +
        "WHERE latitude BETWEEN ? AND ? AND longitude BETWEEN ? AND ? AND time_ms < ? AND accuracy <= ?"
    val args = arrayOf<Any>(b.minLatitude, b.maxLatitude, b.minLongitude, b.maxLongitude, probe.beforeMs, FirstVisit.MAX_ACCURACY_M).map { it.toString() }
    return db.readableDatabase.rawQuery(sql, args.toTypedArray()).use { cursor ->
      val points =
        generateSequence { if (cursor.moveToNext()) LocationPoint(cursor.getLong(0), cursor.getDouble(1), cursor.getDouble(2), cursor.getFloat(3)) else null }
      !FirstVisit.isFirst(probe, points.asIterable())
    }
  }

  /** nikki 自身が記録したいちばん古い点の時刻。まだ記録がなければ null。 */
  fun firstRecordedTime(): Long? =
    query("SELECT MIN(time_ms) FROM point WHERE source = ?", SOURCE_RECORDED) { if (it.isNull(0)) null else it.getLong(0) }.firstOrNull()

  /** 取り込んだ点の数と、いちばん古い点・新しい点の時刻。 */
  fun importedSummary(): Triple<Int, Long?, Long?> =
    query("SELECT COUNT(*), MIN(time_ms), MAX(time_ms) FROM point WHERE source = ?", SOURCE_IMPORTED) {
      Triple(it.getInt(0), if (it.isNull(1)) null else it.getLong(1), if (it.isNull(2)) null else it.getLong(2))
    }.first()

  /**
   * 取り込んだ記録を入れ替える。前に取り込んだ分を消してから [block] で書き足し、まとめて確定する。
   * 途中で失敗したら、前に取り込んだ分がそのまま残る。
   */
  fun replaceImported(block: (ImportSink) -> Unit) {
    db.writableDatabase.transaction {
      val w = this
      w.delete("point", "source = ?", arrayOf(SOURCE_IMPORTED.toString()))
      w.delete("activity", "source = ?", arrayOf(SOURCE_IMPORTED.toString()))
      w.delete("imported_visit", null, null)
      val visitStatement = w.compileStatement("INSERT INTO imported_visit (start_ms, end_ms, latitude, longitude, place_id) VALUES (?, ?, ?, ?, ?)")
      val pointStatement = w.compileStatement("INSERT INTO point (time_ms, latitude, longitude, accuracy, source) VALUES (?, ?, ?, ?, $SOURCE_IMPORTED)")
      val activityStatement = w.compileStatement("INSERT INTO activity (time_ms, kind, source) VALUES (?, ?, $SOURCE_IMPORTED)")
      block(
        object : ImportSink {
          override fun points(points: List<LocationPoint>) {
            for (p in points) {
              pointStatement.bindLong(1, p.timeMs)
              pointStatement.bindDouble(2, p.latitude)
              pointStatement.bindDouble(3, p.longitude)
              pointStatement.bindDouble(4, p.accuracyM.toDouble())
              pointStatement.executeInsert()
            }
          }

          override fun activities(events: List<ActivityEvent>) {
            for (e in events) {
              activityStatement.bindLong(1, e.timeMs)
              activityStatement.bindString(2, e.kind.name)
              activityStatement.executeInsert()
            }
          }

          override fun visits(visits: List<ImportedVisit>) {
            for (v in visits) {
              visitStatement.bindLong(1, v.startMs)
              visitStatement.bindLong(2, v.endMs)
              visitStatement.bindDouble(3, v.latitude)
              visitStatement.bindDouble(4, v.longitude)
              visitStatement.bindString(5, v.placeId)
              visitStatement.executeInsert()
            }
          }
        },
      )
    }
  }

  /** [fromMs] から [toMs] までに重なる、取り込んだ滞在。 */
  fun importedVisits(
    fromMs: Long,
    toMs: Long,
  ): List<ImportedVisit> =
    query("SELECT start_ms, end_ms, latitude, longitude, place_id FROM imported_visit WHERE start_ms < ? AND end_ms > ?", toMs, fromMs) {
      ImportedVisit(it.getLong(0), it.getLong(1), it.getDouble(2), it.getDouble(3), it.getString(4))
    }

  fun lastPoint(): LocationPoint? =
    query("SELECT time_ms, latitude, longitude, accuracy FROM point ORDER BY time_ms DESC LIMIT 1") {
      LocationPoint(it.getLong(0), it.getDouble(1), it.getDouble(2), it.getFloat(3))
    }.firstOrNull()

  fun addActivity(event: ActivityEvent) {
    db.writableDatabase.insert(
      "activity",
      null,
      ContentValues().apply {
        put("time_ms", event.timeMs)
        put("kind", event.kind.name)
      },
    )
  }

  /**
   * [fromMs] から [toMs] までの知らせ。その前から続いている動きが分かるよう、直前の 1 件も含める。
   * 同じ時刻の知らせは、あとで入れたものを後ろに並べる。取り込みを区切って入れると、区間の終わりと次の区間の始まりが同じ時刻になることがあり、始まりを効かせるためである。
   */
  fun activities(
    fromMs: Long,
    toMs: Long,
  ): List<ActivityEvent> {
    val before =
      query("SELECT time_ms, kind, source FROM activity WHERE time_ms < ? ORDER BY time_ms DESC, rowid DESC LIMIT 1", fromMs, transform = ::activityOf)
    val within =
      query("SELECT time_ms, kind, source FROM activity WHERE time_ms >= ? AND time_ms < ? ORDER BY time_ms, rowid", fromMs, toMs, transform = ::activityOf)
    return (before + within).filterNotNull()
  }

  private fun activityOf(cursor: Cursor): ActivityEvent? =
    ActivityKind.entries.firstOrNull { it.name == cursor.getString(1) }?.let {
      ActivityEvent(
        cursor.getLong(0),
        it,
        imported =
          cursor.getInt(2) == SOURCE_IMPORTED,
      )
    }

  fun places(): List<KnownPlace> =
    query("SELECT id, name, latitude, longitude, radius, place_id FROM place ORDER BY name") {
      KnownPlace(it.getLong(0), it.getString(1), it.getDouble(2), it.getDouble(3), it.getDouble(4), if (it.isNull(5)) null else it.getString(5))
    }

  fun addPlace(
    name: String,
    latitude: Double,
    longitude: Double,
    radiusM: Double = KnownPlace.DEFAULT_RADIUS_M,
    placeId: String? = null,
  ): Long =
    db.writableDatabase.insert(
      "place",
      null,
      ContentValues().apply {
        put("name", name)
        put("latitude", latitude)
        put("longitude", longitude)
        put("radius", radiusM)
        put("place_id", placeId)
      },
    )

  fun updatePlace(place: KnownPlace) {
    db.writableDatabase.update(
      "place",
      ContentValues().apply {
        put("name", place.name)
        put("latitude", place.latitude)
        put("longitude", place.longitude)
        put("radius", place.radiusM)
        put("place_id", place.placeId)
      },
      "id = ?",
      arrayOf(place.id.toString()),
    )
  }

  fun deletePlace(id: Long) {
    db.writableDatabase.delete("place", "id = ?", arrayOf(id.toString()))
  }

  /** 指す時刻が [fromMs] から [toMs] まで（終わりは含まない）の一言。 */
  fun notes(
    fromMs: Long,
    toMs: Long,
  ): List<Note> =
    query("SELECT id, time_ms, written_ms, text FROM note WHERE time_ms >= ? AND time_ms < ? ORDER BY time_ms, rowid", fromMs, toMs) {
      Note(it.getLong(0), it.getLong(1), if (it.isNull(2)) null else it.getLong(2), it.getString(3))
    }

  /**
   * 一言を書く。[id] があれば書き換え、空なら消す。新しく書くときは、指す時刻 [atMs] と書いた時刻 [writtenMs] を残す。
   * 書き換えても、指す時刻と書いた時刻は変えない。書いた時刻は、はじめに書いた記録として残す。
   */
  fun saveNote(
    id: Long?,
    atMs: Long,
    text: String,
    writtenMs: Long = System.currentTimeMillis(),
  ) {
    val trimmed = text.trim()
    val w = db.writableDatabase
    when {
      id != null && trimmed.isEmpty() -> {
        w.delete("note", "id = ?", arrayOf(id.toString()))
      }

      id != null -> {
        w.update("note", ContentValues().apply { put("text", trimmed) }, "id = ?", arrayOf(id.toString()))
      }

      trimmed.isNotEmpty() -> {
        w.insert(
          "note",
          null,
          ContentValues().apply {
            put("time_ms", atMs)
            put("written_ms", writtenMs)
            put("text", trimmed)
          },
        )
      }
    }
  }

  fun dayNote(date: LocalDate): String = query("SELECT text FROM day_note WHERE date = ?", date.toString()) { it.getString(0) }.firstOrNull().orEmpty()

  fun saveDayNote(
    date: LocalDate,
    text: String,
  ) {
    val trimmed = text.trim()
    val w = db.writableDatabase
    if (trimmed.isEmpty()) {
      w.delete("day_note", "date = ?", arrayOf(date.toString()))
    } else {
      w.insertWithOnConflict(
        "day_note",
        null,
        ContentValues().apply {
          put("date", date.toString())
          put("text", trimmed)
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
      )
    }
  }

  /** 1 日の一言がある日付。カレンダーの印に使う。 */
  fun dayNoteDates(
    from: LocalDate,
    to: LocalDate,
  ): Set<LocalDate> =
    query("SELECT date FROM day_note WHERE date >= ? AND date <= ?", from.toString(), to.toString()) {
      LocalDate.parse(it.getString(0))
    }.toSet()

  /** 保存した施設の場所 ID が消えていたときに、その覚えを消す。次に開いたとき、近くの施設を探し直す。 */
  fun deletePlaceRef(key: String) {
    db.writableDatabase.delete("place_ref", "key = ?", arrayOf(key))
  }

  /** 滞在の場所の、施設の場所 ID。まだ調べていなければ null、近くに施設がなければ空文字。 */
  fun placeRef(key: String): String? = query("SELECT place_id FROM place_ref WHERE key = ?", key) { it.getString(0) }.firstOrNull()

  fun savePlaceRef(
    key: String,
    placeId: String,
  ) {
    db.writableDatabase.insertWithOnConflict(
      "place_ref",
      null,
      ContentValues().apply {
        put("key", key)
        put("place_id", placeId)
      },
      android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
    )
  }

  /** Sleep API が知らせた眠りの区間を残す。同じ区間がまた届いたら、新しい判定で上書きする。 */
  fun addSleepSegment(segment: SleepSegment) {
    db.writableDatabase.insertWithOnConflict(
      "sleep_segment",
      null,
      ContentValues().apply {
        put("start_ms", segment.startMs)
        put("end_ms", segment.endMs)
        put("status", segment.status.name)
      },
      android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
    )
  }

  /** [fromMs] から [toMs] までに重なる、Sleep API の眠りの区間。成功以外も返す。 */
  fun sleepSegments(
    fromMs: Long,
    toMs: Long,
  ): List<SleepSegment> =
    query("SELECT start_ms, end_ms, status FROM sleep_segment WHERE start_ms < ? AND end_ms > ? ORDER BY start_ms", toMs, fromMs) { cursor ->
      SleepStatus.entries.firstOrNull { it.name == cursor.getString(2) }?.let { SleepSegment(cursor.getLong(0), cursor.getLong(1), it) }
    }.filterNotNull()

  fun geocoded(key: String): String? = query("SELECT name FROM geocode WHERE key = ?", key) { it.getString(0) }.firstOrNull()

  fun saveGeocoded(
    key: String,
    name: String,
  ) {
    db.writableDatabase.insertWithOnConflict(
      "geocode",
      null,
      ContentValues().apply {
        put("key", key)
        put("name", name)
      },
      android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
    )
  }

  /** 保存した [date] の天気のうち、[spots] の地点のもの。保存していない地点は入らない。 */
  fun weather(
    date: LocalDate,
    spots: List<WeatherSpot>,
  ): List<SpotWeather> =
    spots.mapNotNull { spot ->
      val day =
        query("SELECT code, max, min FROM weather_day WHERE spot = ? AND date = ?", spot.key, date.toString()) {
          DayWeather(it.getInt(0), it.getDouble(1), it.getDouble(2))
        }.firstOrNull() ?: return@mapNotNull null
      val hours =
        query("SELECT time_ms, temperature, code FROM weather_hour WHERE spot = ? AND date = ? ORDER BY time_ms", spot.key, date.toString()) {
          HourWeather(it.getLong(0), it.getDouble(1), it.getInt(2))
        }
      SpotWeather(spot, day, hours)
    }

  /** [date] の天気を保存する。1 日分の値がない地点は保存しない。 */
  fun saveWeather(
    date: LocalDate,
    weather: SpotWeather,
  ) {
    val day = weather.day ?: return
    db.writableDatabase.transaction {
      val args = arrayOf(weather.spot.key, date.toString())
      delete("weather_hour", "spot = ? AND date = ?", args)
      for (hour in weather.hours) {
        insert(
          "weather_hour",
          null,
          ContentValues().apply {
            put("spot", weather.spot.key)
            put("date", date.toString())
            put("time_ms", hour.timeMs)
            put("temperature", hour.temperatureC)
            put("code", hour.code)
          },
        )
      }
      insertWithOnConflict(
        "weather_day",
        null,
        ContentValues().apply {
          put("spot", weather.spot.key)
          put("date", date.toString())
          put("code", day.code)
          put("max", day.maxC)
          put("min", day.minC)
        },
        android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
      )
    }
  }

  private fun <T> query(
    sql: String,
    vararg args: Any,
    transform: (Cursor) -> T,
  ): List<T> =
    db.readableDatabase.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { cursor ->
      buildList { while (cursor.moveToNext()) add(transform(cursor)) }
    }
}

/** 取り込んだ記録の書き込み先。[Repository.replaceImported] の中でだけ使う。 */
interface ImportSink {
  fun points(points: List<LocationPoint>)

  fun activities(events: List<ActivityEvent>)

  fun visits(visits: List<ImportedVisit>)
}
