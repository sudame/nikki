package net.sudame.nikki.sources

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.core.CalendarEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CalendarSourceTest {
  private val app: Application = ApplicationProvider.getApplicationContext()
  private val source = CalendarSource(app)

  /** 問い合わせを覚え、渡された行を返すカレンダーの偽物。 */
  class FakeCalendar : ContentProvider() {
    override fun onCreate() = true

    override fun query(
      uri: Uri,
      projection: Array<out String>?,
      selection: String?,
      selectionArgs: Array<out String>?,
      sortOrder: String?,
    ): Cursor {
      lastUri = uri
      lastProjection = projection?.toList()
      lastSelection = selection
      return MatrixCursor(projection).apply { rows.forEach { addRow(it) } }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(
      uri: Uri,
      values: ContentValues?,
    ): Uri? = error("書き込まない")

    override fun delete(
      uri: Uri,
      selection: String?,
      selectionArgs: Array<out String>?,
    ): Int = error("書き込まない")

    override fun update(
      uri: Uri,
      values: ContentValues?,
      selection: String?,
      selectionArgs: Array<out String>?,
    ): Int = error("書き込まない")

    companion object {
      var rows: List<Array<Any?>> = emptyList()
      var lastUri: Uri? = null
      var lastProjection: List<String>? = null
      var lastSelection: String? = null
    }
  }

  /** 射影の列名から値を引いて、1 行を射影の並びで作る。 */
  private fun row(
    title: String?,
    begin: Long,
    end: Long,
    allDay: Int = 0,
    status: Int? = null,
    self: Int? = null,
    owner: String? = "someone@example.com",
    calendar: Long = 1,
  ): Map<String, Any?> =
    mapOf(
      Instances.TITLE to title,
      Instances.BEGIN to begin,
      Instances.END to end,
      Instances.ALL_DAY to allDay,
      Instances.STATUS to status,
      Instances.SELF_ATTENDEE_STATUS to self,
      Instances.OWNER_ACCOUNT to owner,
      Instances.CALENDAR_ID to calendar,
    )

  private fun read(
    vararg rows: Map<String, Any?>,
    chosen: Set<Long>? = null,
  ): List<CalendarEvent> {
    // 射影の並びは読む側が決めるので、1 度読んで列の並びを知ってから行を作る
    FakeCalendar.rows = emptyList()
    source.read(0, 1)
    val columns = FakeCalendar.lastProjection!!
    FakeCalendar.rows = rows.map { r -> Array(columns.size) { r[columns[it]] } }
    return source.read(1_000, 2_000, chosen)
  }

  private fun calendarRow(
    id: Long,
    name: String?,
    account: String?,
    owner: String? = account,
  ): Map<String, Any?> =
    mapOf(
      Calendars._ID to id,
      Calendars.CALENDAR_DISPLAY_NAME to name,
      Calendars.ACCOUNT_NAME to account,
      Calendars.OWNER_ACCOUNT to owner,
    )

  private fun calendars(vararg rows: Map<String, Any?>): List<DeviceCalendar> {
    FakeCalendar.rows = emptyList()
    source.calendars()
    val columns = FakeCalendar.lastProjection!!
    FakeCalendar.rows = rows.map { r -> Array(columns.size) { r[columns[it]] } }
    return source.calendars()
  }

  @Before
  fun setUp() {
    Robolectric.setupContentProvider(FakeCalendar::class.java, CalendarContract.AUTHORITY)
    shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
  }

  @Test
  fun `許可がなければ問い合わせずに空を返す`() {
    shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
    FakeCalendar.lastUri = null
    assertTrue(source.read(1_000, 2_000).isEmpty())
    assertEquals(null, FakeCalendar.lastUri)
  }

  @Test
  fun `範囲を付けて表示中のカレンダーの予定を問い合わせる`() {
    read()
    assertEquals(
      listOf("1000", "2000"),
      FakeCalendar.lastUri!!
        .pathSegments
        .takeLast(2),
    )
    assertEquals("${Instances.VISIBLE} = 1", FakeCalendar.lastSelection)
  }

  @Test
  fun `行を予定に読み替える`() {
    val events =
      read(
        row("定例会議", 1_100, 1_200),
        row(null, 1_300, 1_400, allDay = 1),
        row("取り消した会議", 1_100, 1_200, status = Events.STATUS_CANCELED),
        row("確定した会議", 1_100, 1_200, status = Events.STATUS_CONFIRMED, self = Attendees.ATTENDEE_STATUS_ACCEPTED),
        row("断った会議", 1_100, 1_200, self = Attendees.ATTENDEE_STATUS_DECLINED),
      )
    assertEquals(
      listOf(
        CalendarEvent("定例会議", 1_100, 1_200),
        CalendarEvent("", 1_300, 1_400, allDay = true),
        CalendarEvent("取り消した会議", 1_100, 1_200, canceled = true),
        CalendarEvent("確定した会議", 1_100, 1_200),
        CalendarEvent("断った会議", 1_100, 1_200, declined = true),
      ),
      events,
    )
  }

  @Test
  fun `祝日のカレンダーの予定は読まない`() {
    val events =
      read(
        row("祝日の名前", 1_000, 2_000, allDay = 1, owner = "ja.japanese#holiday@group.v.calendar.google.com"),
        row("散歩", 1_100, 1_200, owner = null),
      )
    assertEquals(listOf("散歩"), events.map { it.title })
  }

  @Test
  fun `選んだカレンダーの予定だけを読む`() {
    val rows =
      arrayOf(
        row("散歩", 1_100, 1_200, calendar = 1),
        row("定例会議", 1_100, 1_200, calendar = 2),
        row("祝日の名前", 1_000, 2_000, allDay = 1, owner = "ja.japanese#holiday@group.v.calendar.google.com", calendar = 3),
      )
    assertEquals(listOf("散歩", "定例会議"), read(*rows).map { it.title })
    assertEquals(listOf("散歩"), read(*rows, chosen = setOf(1)).map { it.title })
    assertEquals(emptyList<String>(), read(*rows, chosen = setOf(3)).map { it.title })
  }

  @Test
  fun `表示中のカレンダーの一覧をアカウントと名前の順に読み、祝日のカレンダーは除く`() {
    val list =
      calendars(
        calendarRow(3, "仕事", "b@example.com"),
        calendarRow(1, "家族", "a@example.com"),
        calendarRow(2, "日本の祝日", "a@example.com", owner = "ja.japanese#holiday@group.v.calendar.google.com"),
        calendarRow(4, null, null),
      )
    assertEquals(
      listOf(DeviceCalendar(4, "", ""), DeviceCalendar(1, "家族", "a@example.com"), DeviceCalendar(3, "仕事", "b@example.com")),
      list,
    )
    assertEquals(Calendars.CONTENT_URI, FakeCalendar.lastUri)
    assertEquals("${Calendars.VISIBLE} = 1", FakeCalendar.lastSelection)
  }

  @Test
  fun `許可がなければカレンダーの一覧を問い合わせない`() {
    shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
    FakeCalendar.lastUri = null
    assertTrue(source.calendars().isEmpty())
    assertEquals(null, FakeCalendar.lastUri)
  }
}
