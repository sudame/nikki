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
import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.core.ShownOnly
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
      val columns = projection!!.toList()
      val source = if (uri == Calendars.CONTENT_URI) calendarRows else rows
      return MatrixCursor(projection).apply { source.forEach { r -> addRow(Array(columns.size) { r[columns[it]] }) } }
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
      /** 予定の行。列名から値を引く。 */
      var rows: List<Map<String, Any?>> = emptyList()

      /** カレンダーの一覧の行。列名から値を引く。 */
      var calendarRows: List<Map<String, Any?>> = emptyList()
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
    chosen: Set<String>? = null,
  ): List<CalendarEvent> {
    FakeCalendar.rows = rows.toList()
    return source.read(1_000, 2_000, chosen)
  }

  private fun calendarRow(
    id: Long,
    display: String?,
    account: String?,
    owner: String? = account,
    type: String? = "com.example",
    name: String? = display,
    visible: Int = 1,
  ): Map<String, Any?> =
    mapOf(
      Calendars._ID to id,
      Calendars.CALENDAR_DISPLAY_NAME to display,
      Calendars.ACCOUNT_NAME to account,
      Calendars.OWNER_ACCOUNT to owner,
      Calendars.ACCOUNT_TYPE to type,
      Calendars.NAME to name,
      Calendars.VISIBLE to visible,
    )

  private fun calendars(vararg rows: Map<String, Any?>): List<DeviceCalendar> {
    FakeCalendar.calendarRows = rows.toList()
    return source.calendars()
  }

  private fun key(
    display: String,
    account: String,
  ) = CalendarEvents.calendarKey("com.example", account, account, display)

  @Before
  fun setUp() {
    Robolectric.setupContentProvider(FakeCalendar::class.java, CalendarContract.AUTHORITY)
    FakeCalendar.rows = emptyList()
    FakeCalendar.calendarRows = emptyList()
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
        CalendarEvent(ShownOnly("定例会議"), 1_100, 1_200),
        CalendarEvent(ShownOnly(""), 1_300, 1_400, allDay = true),
        CalendarEvent(ShownOnly("取り消した会議"), 1_100, 1_200, canceled = true),
        CalendarEvent(ShownOnly("確定した会議"), 1_100, 1_200),
        CalendarEvent(ShownOnly("断った会議"), 1_100, 1_200, declined = true),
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
    assertEquals(listOf("散歩"), events.map { it.title.forScreen })
  }

  @Test
  fun `選んだカレンダーの予定だけを、カレンダーの鍵で読む`() {
    FakeCalendar.calendarRows =
      listOf(
        calendarRow(1, "家族", "a@example.com"),
        calendarRow(2, "仕事", "b@example.com"),
      )
    val rows =
      arrayOf(
        row("散歩", 1_100, 1_200, calendar = 1),
        row("定例会議", 1_100, 1_200, calendar = 2),
        row("祝日の名前", 1_000, 2_000, allDay = 1, owner = "ja.japanese#holiday@group.v.calendar.google.com", calendar = 3),
      )
    assertEquals(listOf("散歩", "定例会議"), read(*rows).map { it.title.forScreen })
    assertEquals(listOf("散歩"), read(*rows, chosen = setOf(key("家族", "a@example.com"))).map { it.title.forScreen })
    assertEquals(emptyList<String>(), read(*rows, chosen = emptySet()).map { it.title.forScreen })
  }

  @Test
  fun `アカウントを入れ直して行 ID が変わっても、選んだカレンダーを読む`() {
    val chosen = setOf(key("家族", "a@example.com"))
    FakeCalendar.calendarRows = listOf(calendarRow(1, "家族", "a@example.com"), calendarRow(2, "仕事", "b@example.com"))
    assertEquals(listOf("散歩"), read(row("散歩", 1_100, 1_200, calendar = 1), row("会議", 1_100, 1_200, calendar = 2), chosen = chosen).map { it.title.forScreen })
    // 入れ直すと、同じカレンダーに新しい行 ID が付く
    FakeCalendar.calendarRows = listOf(calendarRow(7, "家族", "a@example.com"), calendarRow(8, "仕事", "b@example.com"))
    assertEquals(listOf("散歩"), read(row("散歩", 1_100, 1_200, calendar = 7), row("会議", 1_100, 1_200, calendar = 8), chosen = chosen).map { it.title.forScreen })
  }

  @Test
  fun `選んだカレンダーが一つも端末になければ、すべて読む`() {
    FakeCalendar.calendarRows = listOf(calendarRow(1, "仕事", "b@example.com"))
    val events = read(row("会議", 1_100, 1_200, calendar = 1), chosen = setOf(key("消えたカレンダー", "gone@example.com")))
    assertEquals(listOf("会議"), events.map { it.title.forScreen })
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
    assertEquals(listOf(4L, 1L, 3L), list.map { it.id })
    assertEquals(listOf("", "家族", "仕事"), list.map { it.name })
    assertEquals(listOf("", "a@example.com", "b@example.com"), list.map { it.account })
    assertEquals(key("家族", "a@example.com"), list[1].key)
    assertEquals(Calendars.CONTENT_URI, FakeCalendar.lastUri)
  }

  @Test
  fun `許可がなければカレンダーの一覧を問い合わせない`() {
    shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
    FakeCalendar.lastUri = null
    assertTrue(source.calendars().isEmpty())
    assertEquals(null, FakeCalendar.lastUri)
  }

  @Test
  fun `カレンダーの名前がなければ、表示名で鍵を作る`() {
    val list = calendars(calendarRow(5, "旅行", "c@example.com", name = null))
    assertEquals(key("旅行", "c@example.com"), list.single().key)
  }

  @Test
  fun `設定の一覧は表示中のカレンダーだけで、非表示のものも含めた一覧も読める`() {
    FakeCalendar.calendarRows = listOf(calendarRow(1, "家族", "a@example.com"), calendarRow(2, "仕事", "b@example.com", visible = 0))
    assertEquals(listOf("家族"), source.calendars().map { it.name })
    assertEquals(listOf("家族", "仕事"), source.calendars(visibleOnly = false).map { it.name })
  }

  @Test
  fun `選んだカレンダーを非表示にしただけなら、外したカレンダーは出さない`() {
    // 仕事だけを選んだあと、仕事のカレンダーを非表示にした。非表示のカレンダーの予定は、端末が返さない
    FakeCalendar.calendarRows = listOf(calendarRow(1, "家族", "a@example.com"), calendarRow(2, "仕事", "b@example.com", visible = 0))
    val events = read(row("散歩", 1_100, 1_200, calendar = 1), chosen = setOf(key("仕事", "b@example.com")))
    assertEquals(emptyList<String>(), events.map { it.title.forScreen })
  }

  @Test
  fun `名前がなく表示名も同じカレンダーは、鍵を分けて片方だけ選べる`() {
    FakeCalendar.calendarRows =
      listOf(
        calendarRow(1, "予定", "a@example.com", name = null),
        calendarRow(2, "予定", "a@example.com", name = null),
      )
    val list = source.calendars()
    assertEquals(2, list.map { it.key }.toSet().size)
    val events = read(row("一つ目", 1_100, 1_200, calendar = 1), row("二つ目", 1_100, 1_200, calendar = 2), chosen = setOf(list[0].key))
    assertEquals(listOf("一つ目"), events.map { it.title.forScreen })
  }

  @Test
  fun `選んだカレンダーと鍵のぶつかるカレンダーがあとから増えても、選んだ方だけを読む`() {
    val chosen = setOf(key("予定", "a@example.com"))
    val rows = arrayOf(row("一つ目", 1_100, 1_200, calendar = 3), row("増えた方", 1_100, 1_200, calendar = 8))
    FakeCalendar.calendarRows = listOf(calendarRow(3, "予定", "a@example.com", name = null))
    assertEquals(listOf("一つ目"), read(*rows, chosen = chosen).map { it.title.forScreen })
    // 同じアカウントに、名前がなく表示名も同じカレンダーが増えた。行 ID は前からある方が小さい
    FakeCalendar.calendarRows = listOf(calendarRow(3, "予定", "a@example.com", name = null), calendarRow(8, "予定", "a@example.com", name = null))
    assertEquals(listOf("一つ目"), read(*rows, chosen = chosen).map { it.title.forScreen })
  }
}
