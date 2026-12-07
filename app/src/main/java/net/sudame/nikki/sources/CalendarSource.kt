package net.sudame.nikki.sources

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.core.content.ContextCompat
import net.sudame.nikki.core.CalendarEvent
import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.core.ShownOnly

/**
 * 端末の表示中のカレンダー 1 つ。設定の画面で、予定を出すかどうかを選ぶ。
 * 選んだことは、アカウントを入れ直しても変わらない [key]（`CalendarEvents.calendarKey`）で覚える。
 */
data class DeviceCalendar(
  val id: Long,
  val key: String,
  val name: String,
  val account: String,
)

/**
 * 端末のカレンダーの予定を読む。読むだけで書き換えず、DB にも保存しない。
 * 表示中のカレンダーの予定を読み、Google カレンダーの祝日のカレンダーは除く（祝日はアプリの中で別に出す）。
 */
class CalendarSource(
  private val context: Context,
) {
  fun granted(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

  /**
   * 端末のカレンダーの一覧。[visibleOnly] なら表示中のものだけ（設定の画面に並べる）、そうでなければ非表示のものも含める。
   * 祝日のカレンダーは選んでも読まないので、一覧に入れない。
   * 鍵がぶつかったものを区別するため、表示中かどうかによらず、いつも全部を読んでから鍵を作る。
   */
  fun calendars(visibleOnly: Boolean = true): List<DeviceCalendar> {
    if (!granted()) return emptyList()
    val projection =
      arrayOf(
        Calendars._ID,
        Calendars.CALENDAR_DISPLAY_NAME,
        Calendars.ACCOUNT_NAME,
        Calendars.OWNER_ACCOUNT,
        Calendars.ACCOUNT_TYPE,
        Calendars.NAME,
        Calendars.VISIBLE,
      )

    class Row(
      val id: Long,
      val key: String,
      val name: String,
      val account: String,
      val visible: Boolean,
    )
    val rows = mutableListOf<Row>()
    try {
      context.contentResolver
        .query(Calendars.CONTENT_URI, projection, null, null, null)
        ?.use { cursor ->
          while (cursor.moveToNext()) {
            if (CalendarEvents.isHolidayCalendar(cursor.getString(3))) continue
            val display = cursor.getString(1).orEmpty()
            val account = cursor.getString(2).orEmpty()
            val key = CalendarEvents.calendarKey(cursor.getString(4), account, cursor.getString(3), cursor.getString(5) ?: display)
            rows += Row(cursor.getLong(0), key, display, account, cursor.getInt(6) == 1)
          }
        }
    } catch (e: SecurityException) {
      return emptyList()
    }
    val keys = CalendarEvents.distinctKeys(rows.map { it.id to it.key })
    return rows
      .filter { !visibleOnly || it.visible }
      .map { DeviceCalendar(it.id, keys.getValue(it.id), it.name, it.account) }
      .sortedWith(compareBy({ it.account }, { it.name }, { it.id }))
  }

  /**
   * [fromMs] から [toMs] までにかかる予定。繰り返しの予定は 1 回ずつに分けて返す。
   * [chosen] は本人が選んだカレンダーの鍵で、null ならすべての表示中のカレンダーを読む。
   * 選んだカレンダーが一つも端末になければ（非表示のものは端末にあると数える）、すべて読む（`CalendarEvents.effective`）。
   * 終日の予定は UTC の 0 時で持つので、端末の時刻帯によっては範囲の外に落ちる。呼ぶ側で前後に 1 日ずつ広げて読む。
   */
  fun read(
    fromMs: Long,
    toMs: Long,
    chosen: Set<String>? = null,
  ): List<CalendarEvent> {
    if (!granted()) return emptyList()
    // 予定の行にはカレンダーの行 ID しかないので、選んでいるときだけ一覧を読んで鍵に直す
    // 選んだものが端末にあるかは、非表示のものも含めて見る。選んだカレンダーを非表示にしただけで、ほかを出し始めないためである
    val keys = if (chosen == null) emptyMap() else calendars(visibleOnly = false).associate { it.id to it.key }
    // 鍵のぶつかるカレンダーが増えて選んだ鍵が変わっていたら、前からある方へ移して読む。保存は設定の読み込みに任せる
    val existing = keys.values.toList()
    val shown = CalendarEvents.effective(CalendarEvents.carry(chosen, existing), existing)
    val uri =
      Instances.CONTENT_URI
        .buildUpon()
        .also {
          ContentUris.appendId(it, fromMs)
          ContentUris.appendId(it, toMs)
        }.build()
    val projection =
      arrayOf(
        Instances.TITLE,
        Instances.BEGIN,
        Instances.END,
        Instances.ALL_DAY,
        Instances.STATUS,
        Instances.SELF_ATTENDEE_STATUS,
        Instances.OWNER_ACCOUNT,
        Instances.CALENDAR_ID,
      )
    val events = mutableListOf<CalendarEvent>()
    try {
      context.contentResolver
        .query(uri, projection, "${Instances.VISIBLE} = 1", null, "${Instances.BEGIN} ASC")
        ?.use { cursor ->
          while (cursor.moveToNext()) {
            if (!CalendarEvents.reads(keys[cursor.getLong(7)], cursor.getString(6), shown)) continue
            events +=
              CalendarEvent(
                title = ShownOnly(cursor.getString(0).orEmpty()),
                startMs = cursor.getLong(1),
                endMs = cursor.getLong(2),
                allDay = cursor.getInt(3) == 1,
                canceled = !cursor.isNull(4) && cursor.getInt(4) == Events.STATUS_CANCELED,
                declined = !cursor.isNull(5) && cursor.getInt(5) == Attendees.ATTENDEE_STATUS_DECLINED,
              )
          }
        }
    } catch (e: SecurityException) {
      // 確かめてから読むまでの間に許可を外されたとき
      return emptyList()
    }
    return events
  }
}
