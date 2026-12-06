package net.sudame.nikki.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 時刻の列（`*_ms`）は Unix 時刻のミリ秒、日付の列（`date`）は 4 時区切りの日付の ISO 形式（例 `2026-12-06`）。
 * 点と動きの知らせの `source` は出どころで、[SOURCE_RECORDED] が nikki 自身の記録、[SOURCE_IMPORTED] が取り込んだもの。
 * Room は KSP が要るので使わない。
 */
class Db(
  context: Context,
  name: String? = "nikki.db",
) : SQLiteOpenHelper(context, name, null, 2) {
  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE point (
        time_ms INTEGER NOT NULL,
        latitude REAL NOT NULL,
        longitude REAL NOT NULL,
        accuracy REAL NOT NULL,
        source INTEGER NOT NULL DEFAULT 0
      )
      """,
    )
    db.execSQL("CREATE INDEX point_time ON point(time_ms)")
    db.execSQL(
      """
      CREATE TABLE activity (
        time_ms INTEGER NOT NULL,
        kind TEXT NOT NULL,
        source INTEGER NOT NULL DEFAULT 0
      )
      """,
    )
    db.execSQL("CREATE INDEX activity_time ON activity(time_ms)")
    db.execSQL(
      """
      CREATE TABLE place (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        name TEXT NOT NULL,
        latitude REAL NOT NULL,
        longitude REAL NOT NULL,
        radius REAL NOT NULL
      )
      """,
    )
    db.execSQL(
      """
      CREATE TABLE note (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        time_ms INTEGER NOT NULL,
        text TEXT NOT NULL
      )
      """,
    )
    db.execSQL("CREATE INDEX note_time ON note(time_ms)")
    db.execSQL(
      """
      CREATE TABLE day_note (
        date TEXT PRIMARY KEY,
        text TEXT NOT NULL
      )
      """,
    )
    // Geocoder の結果。同じ場所で何度も問い合わせないようにする
    db.execSQL(
      """
      CREATE TABLE geocode (
        key TEXT PRIMARY KEY,
        name TEXT NOT NULL
      )
      """,
    )
  }

  override fun onUpgrade(
    db: SQLiteDatabase,
    oldVersion: Int,
    newVersion: Int,
  ) {
    // 版 2：取り込んだ記録を見分けるため、点と動きの知らせに出どころ（source）を足す
    if (oldVersion < 2) {
      db.execSQL("ALTER TABLE point ADD COLUMN source INTEGER NOT NULL DEFAULT 0")
      db.execSQL("ALTER TABLE activity ADD COLUMN source INTEGER NOT NULL DEFAULT 0")
    }
  }
}

const val SOURCE_RECORDED = 0
const val SOURCE_IMPORTED = 1
