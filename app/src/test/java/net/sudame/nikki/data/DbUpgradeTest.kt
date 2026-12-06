package net.sudame.nikki.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.FirstVisit
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.SleepSegment
import net.sudame.nikki.core.SleepStatus
import net.sudame.nikki.core.SpotWeather
import net.sudame.nikki.core.WeatherSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DbUpgradeTest {
  private val context: Context = ApplicationProvider.getApplicationContext()

  @Test
  fun `版 1 の DB を開くと、これまでの記録は自分の記録として残る`() {
    val name = "upgrade.db"
    context.deleteDatabase(name)
    // 版 1 の点と動きの知らせの表には、出どころの列がない
    SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null).use { db ->
      db.execSQL("CREATE TABLE point (time_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, accuracy REAL NOT NULL)")
      db.execSQL("CREATE TABLE activity (time_ms INTEGER NOT NULL, kind TEXT NOT NULL)")
      db.execSQL("CREATE TABLE geocode (key TEXT PRIMARY KEY, name TEXT NOT NULL)")
      db.execSQL(
        "CREATE TABLE place (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, radius REAL NOT NULL)",
      )
      db.execSQL("INSERT INTO point VALUES (100, 35.0, 139.0, 10.0)")
      db.execSQL("INSERT INTO activity VALUES (100, 'STILL')")
      db.version = 1
    }

    val repository = Repository(Db(context, name))
    assertEquals(100L, repository.firstRecordedTime())
    assertEquals(0, repository.importedSummary().first)
    assertEquals(1, repository.activities(0, 1000).size)
    // 版 3 と 4 で足した表も使える
    assertEquals(0, repository.importedVisits(0, 1000).size)
    assertNull(repository.placeRef("x"))
  }

  @Test
  fun `版 7 から上げると、場所で点を引く索引と天気の表が足され、点はそのまま残る`() {
    val name = "upgrade7.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP INDEX point_spot")
      db.execSQL("DROP TABLE weather_day")
      db.execSQL("DROP TABLE weather_hour")
      db.execSQL("INSERT INTO point (time_ms, latitude, longitude, accuracy) VALUES (100, 35.0, 139.0, 10.0)")
      db.version = 7
    }

    val db = Db(context, name)
    val indexes =
      db.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'point'", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0)) }
      }
    assertTrue("point_spot" in indexes)
    val repository = Repository(db)
    assertTrue(repository.visitedBefore(FirstVisit.Probe(35.0, 139.0, FirstVisit.NEAR_M, beforeMs = 1000)))
    assertWeatherWorks(repository)
  }

  @Test
  fun `版 8 から上げると天気の表が足され、覚えた施設は消さない`() {
    val name = "upgrade8.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE weather_day")
      db.execSQL("DROP TABLE weather_hour")
      db.execSQL("INSERT INTO place_ref VALUES ('1,2', 'pid-a')")
      db.version = 8
    }

    val repository = Repository(Db(context, name))
    assertEquals("pid-a", repository.placeRef("1,2"))
    assertWeatherWorks(repository)
  }

  @Test
  fun `天気の表がすでにある版 8 からでも上げられる`() {
    // 天気の表を版 8 で足していた途中のビルドの DB。版 9 で表を作り直そうとして落ちないことを確かめる
    val name = "upgrade8-weather.db"
    context.deleteDatabase(name)
    val date = LocalDate.of(2026, 11, 1)
    val spot = WeatherSpot.of(35.0, 139.0)
    Repository(Db(context, name)).saveWeather(date, SpotWeather(spot, DayWeather(1, 10.0, 2.0), listOf(HourWeather(100, 5.0, 1))))
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.version = 8
    }

    assertWeatherWorks(Repository(Db(context, name)))
  }

  @Test
  fun `版 10 から上げると保存した天気を消し、ほかの記録は残す`() {
    // 前の版では予報の API の値も保存していた。どれが予報の値か見分けられないので、すべて引き直す
    val name = "upgrade10-weather.db"
    context.deleteDatabase(name)
    val date = LocalDate.of(2026, 11, 1)
    val spot = WeatherSpot.of(35.0, 139.0)
    Repository(Db(context, name)).run {
      saveWeather(date, SpotWeather(spot, DayWeather(1, 10.0, 2.0), listOf(HourWeather(100, 5.0, 1))))
      addSleepSegment(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL))
    }
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("INSERT INTO place_ref VALUES ('1,2', 'x')")
      db.version = 10
    }

    val repository = Repository(Db(context, name))
    assertTrue(repository.weather(date, listOf(spot)).isEmpty())
    val hours =
      SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("SELECT COUNT(*) FROM weather_hour", null).use { c ->
          c.moveToFirst()
          c.getInt(0)
        }
      }
    assertEquals(0, hours)
    assertEquals("x", repository.placeRef("1,2"))
    assertEquals(listOf(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL)), repository.sleepSegments(0, 10_000))
    assertWeatherWorks(repository)
  }

  @Test
  fun `天気の表がない版 10 の DB を上げても落ちず、天気を保存できる`() {
    // 版の番号がぶつかって移行が飛んだ DB でも、天気を消す前に表を作る
    val name = "upgrade10-no-weather.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE weather_day")
      db.execSQL("DROP TABLE weather_hour")
      db.version = 10
    }

    assertWeatherWorks(Repository(Db(context, name)))
  }

  /** 天気の表があり、保存して読み戻せる。 */
  private fun assertWeatherWorks(repository: Repository) {
    val date = LocalDate.of(2026, 11, 1)
    val spot = WeatherSpot.of(35.0, 139.0)
    assertEquals(0, repository.weather(date, listOf(spot)).size)
    repository.saveWeather(date, SpotWeather(spot, DayWeather(1, 10.0, 2.0), listOf(HourWeather(100, 5.0, 1))))
    assertEquals(
      1,
      repository
        .weather(date, listOf(spot))
        .single()
        .hours.size,
    )
  }

  @Test
  fun `版が最新のまま場所の索引がなくても、開くときに作り直す`() {
    val name = "missing-spot.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP INDEX point_spot")
      db.execSQL("INSERT INTO point (time_ms, latitude, longitude, accuracy) VALUES (100, 35.0, 139.0, 10.0)")
    }

    val repository = Repository(Db(context, name))
    assertTrue(repository.visitedBefore(FirstVisit.Probe(35.0, 139.0, FirstVisit.NEAR_M, beforeMs = 1000)))
  }

  @Test
  fun `版 3 から上げると、保存していた施設の名前を消し、町名は残す`() {
    val name = "upgrade3.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE place_ref")
      db.execSQL("DROP TABLE sleep_segment")
      db.execSQL("DROP TABLE weather_day")
      db.execSQL("DROP TABLE weather_hour")
      db.execSQL("DROP TABLE place")
      db.execSQL(
        "CREATE TABLE place (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, radius REAL NOT NULL)",
      )
      db.execSQL("INSERT INTO place (name, latitude, longitude, radius) VALUES ('自宅', 35.68, 139.76, 150)")
      db.execSQL("INSERT INTO geocode VALUES ('pid:a', '見本の喫茶店')")
      db.execSQL("INSERT INTO geocode VALUES ('near:1,2', '見本の公園')")
      db.execSQL("INSERT INTO geocode VALUES ('1,2', '見本の町')")
      db.version = 3
    }

    val repository = Repository(Db(context, name))
    assertNull(repository.geocoded("pid:a"))
    assertNull(repository.geocoded("near:1,2"))
    assertEquals("見本の町", repository.geocoded("1,2"))
    assertNull(repository.placeRef("1,2"))
    // 名前付きの場所の範囲は 30m に狭まり、場所 ID の列が足される
    val home = repository.places().single()
    assertEquals(30.0, home.radiusM, 0.0)
    assertNull(home.placeId)
  }

  @Test
  fun `版 9 から上げると、Sleep API の眠りを残す表が足され、同じ区間は新しい判定で上書きする`() {
    val name = "upgrade9.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE sleep_segment")
      db.execSQL("INSERT INTO place_ref VALUES ('1,2', 'x')")
      db.version = 9
    }

    val repository = Repository(Db(context, name))
    // 前の版までの覚えは消さない
    assertEquals("x", repository.placeRef("1,2"))
    assertEquals(0, repository.sleepSegments(0, 10_000).size)
    repository.addSleepSegment(SleepSegment(1_000, 5_000, SleepStatus.MISSING_DATA))
    repository.addSleepSegment(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL))
    repository.addSleepSegment(SleepSegment(8_000, 9_000, SleepStatus.NOT_DETECTED))
    assertEquals(
      listOf(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL), SleepSegment(8_000, 9_000, SleepStatus.NOT_DETECTED)),
      repository.sleepSegments(0, 10_000),
    )
    // 範囲に重なる区間だけを返す
    assertEquals(listOf(SleepSegment(8_000, 9_000, SleepStatus.NOT_DETECTED)), repository.sleepSegments(5_000, 8_500))
  }

  @Test
  fun `版 7 から上げても、覚えた施設を残したまま眠りの表が足される`() {
    val name = "upgrade7.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE sleep_segment")
      db.execSQL("INSERT INTO place_ref VALUES ('1,2', 'x')")
      db.version = 7
    }

    val repository = Repository(Db(context, name))
    assertEquals("x", repository.placeRef("1,2"))
    repository.addSleepSegment(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL))
    assertEquals(listOf(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL)), repository.sleepSegments(0, 10_000))
  }

  @Test
  fun `眠りの表がすでにある DB を上げても開け、残っていた区間はそのまま読める`() {
    val name = "upgrade-existing.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("INSERT INTO sleep_segment VALUES (1000, 5000, 'SUCCESSFUL')")
      db.version = 9
    }

    val repository = Repository(Db(context, name))
    assertEquals(listOf(SleepSegment(1_000, 5_000, SleepStatus.SUCCESSFUL)), repository.sleepSegments(0, 10_000))
  }

  @Test
  fun `版 11 から上げると、一言に書いた時刻の列が足され、前の一言は指す時刻のまま書いた時刻が分からない`() {
    val name = "upgrade11.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE note")
      db.execSQL("CREATE TABLE note (id INTEGER PRIMARY KEY AUTOINCREMENT, time_ms INTEGER NOT NULL, text TEXT NOT NULL)")
      db.execSQL("INSERT INTO note (time_ms, text) VALUES (1000, '前に書いた一言')")
      db.version = 11
    }

    val repository = Repository(Db(context, name))
    assertEquals(listOf(Note(1, 1000, null, "前に書いた一言")), repository.notes(0, 10_000))
    repository.saveNote(null, 2000, "新しい一言", writtenMs = 9_000)
    assertEquals(Note(2, 2000, 9_000, "新しい一言"), repository.notes(0, 10_000).last())
  }

  @Test
  fun `書いた時刻の列がすでにある DB を上げても開け、書いた時刻はそのまま残る`() {
    val name = "upgrade-note.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("INSERT INTO note (time_ms, text, written_ms) VALUES (1000, '一言', 5000)")
      db.version = 11
    }

    val repository = Repository(Db(context, name))
    assertEquals(listOf(Note(1, 1000, 5000, "一言")), repository.notes(0, 10_000))
  }

  @Test
  fun `一言の表がない古い DB を上げると、表を作る`() {
    val name = "upgrade-nonote.db"
    context.deleteDatabase(name)
    Db(context, name).writableDatabase.close()
    SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP TABLE note")
      db.version = 11
    }

    val repository = Repository(Db(context, name))
    assertTrue(repository.notes(0, 10_000).isEmpty())
  }
}
