package net.sudame.nikki.data

import android.content.ContentValues
import android.database.Cursor
import net.sudame.nikki.core.ActivityEvent
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.core.Note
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
    query("SELECT time_ms, latitude, longitude, accuracy FROM point WHERE time_ms >= ? AND time_ms < ? ORDER BY time_ms", fromMs, toMs) {
      LocationPoint(it.getLong(0), it.getDouble(1), it.getDouble(2), it.getFloat(3))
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

  /** [fromMs] から [toMs] までの知らせ。その前から続いている動きが分かるよう、直前の 1 件も含める。 */
  fun activities(
    fromMs: Long,
    toMs: Long,
  ): List<ActivityEvent> {
    val before = query("SELECT time_ms, kind FROM activity WHERE time_ms < ? ORDER BY time_ms DESC LIMIT 1", fromMs, transform = ::activityOf)
    val within = query("SELECT time_ms, kind FROM activity WHERE time_ms >= ? AND time_ms < ? ORDER BY time_ms", fromMs, toMs, transform = ::activityOf)
    return (before + within).filterNotNull()
  }

  private fun activityOf(cursor: Cursor): ActivityEvent? =
    ActivityKind.entries.firstOrNull { it.name == cursor.getString(1) }?.let { ActivityEvent(cursor.getLong(0), it) }

  fun places(): List<KnownPlace> =
    query("SELECT id, name, latitude, longitude, radius FROM place ORDER BY name") {
      KnownPlace(it.getLong(0), it.getString(1), it.getDouble(2), it.getDouble(3), it.getDouble(4))
    }

  fun addPlace(
    name: String,
    latitude: Double,
    longitude: Double,
    radiusM: Double = KnownPlace.DEFAULT_RADIUS_M,
  ): Long =
    db.writableDatabase.insert(
      "place",
      null,
      ContentValues().apply {
        put("name", name)
        put("latitude", latitude)
        put("longitude", longitude)
        put("radius", radiusM)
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
      },
      "id = ?",
      arrayOf(place.id.toString()),
    )
  }

  fun deletePlace(id: Long) {
    db.writableDatabase.delete("place", "id = ?", arrayOf(id.toString()))
  }

  fun notes(
    fromMs: Long,
    toMs: Long,
  ): List<Note> =
    query("SELECT id, time_ms, text FROM note WHERE time_ms >= ? AND time_ms < ? ORDER BY time_ms", fromMs, toMs) {
      Note(it.getLong(0), it.getLong(1), it.getString(2))
    }

  /** 一言を書く。[id] があれば書き換え、空なら消す。 */
  fun saveNote(
    id: Long?,
    timeMs: Long,
    text: String,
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
            put("time_ms", timeMs)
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

  private fun <T> query(
    sql: String,
    vararg args: Any,
    transform: (Cursor) -> T,
  ): List<T> =
    db.readableDatabase.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { cursor ->
      buildList { while (cursor.moveToNext()) add(transform(cursor)) }
    }
}
