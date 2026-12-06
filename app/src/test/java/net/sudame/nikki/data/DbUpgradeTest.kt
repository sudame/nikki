package net.sudame.nikki.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
      db.execSQL("INSERT INTO point VALUES (100, 35.0, 139.0, 10.0)")
      db.execSQL("INSERT INTO activity VALUES (100, 'STILL')")
      db.version = 1
    }

    val repository = Repository(Db(context, name))
    assertEquals(100L, repository.firstRecordedTime())
    assertEquals(0, repository.importedSummary().first)
    assertEquals(1, repository.activities(0, 1000).size)
    // 版 3 で足した、取り込んだ滞在の表も使える
    assertEquals(0, repository.importedVisits(0, 1000).size)
  }
}
