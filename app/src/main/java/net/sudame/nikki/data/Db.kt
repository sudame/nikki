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
) : SQLiteOpenHelper(context, name, null, 12) {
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
    createPointSpot(db)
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
        radius REAL NOT NULL,
        place_id TEXT
      )
      """,
    )
    createNote(db)
    db.execSQL(
      """
      CREATE TABLE day_note (
        date TEXT PRIMARY KEY,
        text TEXT NOT NULL
      )
      """,
    )
    // 地名を引いた結果。同じ場所で何度も問い合わせないようにする。鍵の頭で引き方を分ける（PlaceNamer）
    db.execSQL(
      """
      CREATE TABLE geocode (
        key TEXT PRIMARY KEY,
        name TEXT NOT NULL
      )
      """,
    )
    createImportedVisit(db)
    createPlaceRef(db)
    createWeather(db)
    createSleepSegment(db)
  }

  /**
   * 一言。`time_ms` は指す時刻（タイムラインに置く時刻）、`written_ms` は書いた時刻で、分からなければ NULL。
   * 版を上げるときにも呼ぶので、表と索引がすでにあれば作らない。
   */
  private fun createNote(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS note (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        time_ms INTEGER NOT NULL,
        text TEXT NOT NULL,
        written_ms INTEGER
      )
      """,
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS note_time ON note(time_ms)")
  }

  /**
   * Sleep API が知らせた眠りの区間。登録した後の分しか届かないので、届いたものをすべて残す。
   * `status` は `SleepStatus` の名前で、成功以外も残す（使うのは成功だけ）。同じ区間がまた届いたら上書きする。
   * 版の番号を入れ替えた途中のビルドで、表がすでにある DB を上げても開けるよう、あれば作らない。
   */
  private fun createSleepSegment(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS sleep_segment (
        start_ms INTEGER NOT NULL,
        end_ms INTEGER NOT NULL,
        status TEXT NOT NULL,
        PRIMARY KEY (start_ms, end_ms)
      )
      """,
    )
  }

  /**
   * Open-Meteo から引いた天気。鍵は丸めた地点（`WeatherSpot.key`）と日付。保存するのは過去の天気の API から取った、そろったものだけ（`Weathers.storable`）。
   * `weather_day` に行があれば、その日の地点はもう問い合わせない。
   * 表を別の版で足していたビルドの DB もあるので、すでにあれば作らない。
   */
  private fun createWeather(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS weather_day (
        spot TEXT NOT NULL,
        date TEXT NOT NULL,
        code INTEGER NOT NULL,
        max REAL NOT NULL,
        min REAL NOT NULL,
        PRIMARY KEY (spot, date)
      )
      """,
    )
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS weather_hour (
        spot TEXT NOT NULL,
        date TEXT NOT NULL,
        time_ms INTEGER NOT NULL,
        temperature REAL NOT NULL,
        code INTEGER NOT NULL,
        PRIMARY KEY (spot, date, time_ms)
      )
      """,
    )
  }

  /**
   * 滞在の場所がどの施設か。鍵は `PlaceNames.placeKey`、値は Google の場所 ID で、近くに施設がなければ空文字。
   * Places API の規約で無期限に保存してよいのは場所 ID だけなので、名前は保存せず、開くたびに引く。
   */
  private fun createPlaceRef(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE place_ref (
        key TEXT PRIMARY KEY,
        place_id TEXT NOT NULL
      )
      """,
    )
  }

  /**
   * 場所で点を引く索引。はじめて来た場所かを確かめるとき、近くの点だけを読むのに使う（`Repository.visitedBefore`）。
   * 時刻の索引だけでは、過去の点をすべて読むことになる。時刻と精度も含め、表を読まずに索引だけで絞れるようにする。
   */
  private fun createPointSpot(db: SQLiteDatabase) {
    db.execSQL("CREATE INDEX IF NOT EXISTS point_spot ON point(latitude, longitude, time_ms, accuracy)")
  }

  /** 取り込んだ Google のタイムラインの滞在。施設の名前を引くために、場所 ID を残す。 */
  private fun createImportedVisit(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE imported_visit (
        start_ms INTEGER NOT NULL,
        end_ms INTEGER NOT NULL,
        latitude REAL NOT NULL,
        longitude REAL NOT NULL,
        place_id TEXT NOT NULL
      )
      """,
    )
    db.execSQL("CREATE INDEX imported_visit_start ON imported_visit(start_ms)")
  }

  /**
   * 場所の索引は、開くたびにあることを確かめる。`Repository.visitedBefore` は `INDEXED BY` でこの索引を指すので、ないと問い合わせが失敗する。
   * 別の変更と版の番号がぶつかって移行が飛んだ DB でも、ここで作り直す。
   */
  override fun onOpen(db: SQLiteDatabase) {
    super.onOpen(db)
    if (!db.isReadOnly) createPointSpot(db)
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
    // 版 3：取り込んだ滞在の場所 ID を残し、施設の名前を引けるようにする。場所 ID は取り込み直すと入る
    if (oldVersion < 3) createImportedVisit(db)
    // 版 4：Places API の規約で、施設の名前は保存できない。場所 ID だけを残す表を足し、版 3 で保存した名前を消す
    if (oldVersion < 4) {
      createPlaceRef(db)
      db.execSQL("DELETE FROM geocode WHERE key LIKE 'pid:%' OR key LIKE 'near:%'")
    }
    // 版 5：候補から選んだ施設は、名前ではなく場所 ID で覚える（Places API の規約）
    // あわせて、名前付きの場所の範囲を 150m から 30m に狭める。駅と近くの店のような、隣り合う場所を分けるため
    if (oldVersion < 5) {
      db.execSQL("ALTER TABLE place ADD COLUMN place_id TEXT")
      db.execSQL("UPDATE place SET radius = 30 WHERE radius = 150")
    }
    // 版 6・7：自動で当てる施設の選び方を変えた（近くの鉄道の駅を別に探して優先する）。覚えた対応を消し、次に開いたときに選び直す
    if (oldVersion < 7) {
      db.execSQL("DELETE FROM place_ref")
    }
    // 版 8：はじめて来た場所かを確かめるため、場所で点を引く索引を足す
    if (oldVersion < 8) createPointSpot(db)
    // 版 9：引いた天気を保存し、同じ日を二度問わない
    if (oldVersion < 9) createWeather(db)
    // 版 10：Sleep API が知らせた眠りを残す
    if (oldVersion < 10) createSleepSegment(db)
    // 版 11：保存する天気を過去の天気の API の値に限った。前の版で保存した天気には予報の API の値が混じり、どれかを見分けられないので、すべて消して引き直す
    if (oldVersion < 11) {
      createWeather(db)
      db.execSQL("DELETE FROM weather_hour")
      db.execSQL("DELETE FROM weather_day")
    }
    // 版 12：一言に書いた時刻を残す。前に書いた一言は書いた時刻が分からないので NULL のままにし、指す時刻（time_ms）は変えない
    if (oldVersion < 12) {
      createNote(db)
      addColumn(db, "note", "written_ms", "INTEGER")
    }
  }

  /** 列を足す。版の番号がぶつかったビルドで二重に流れても落ちないよう、列がすでにあれば何もしない。 */
  private fun addColumn(
    db: SQLiteDatabase,
    table: String,
    column: String,
    type: String,
  ) {
    val exists =
      db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
        val nameIndex = cursor.getColumnIndexOrThrow("name")
        generateSequence { if (cursor.moveToNext()) cursor.getString(nameIndex) else null }.any { it == column }
      }
    if (!exists) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
  }
}

const val SOURCE_RECORDED = 0
const val SOURCE_IMPORTED = 1
