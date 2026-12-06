package net.sudame.nikki.sources

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.core.content.ContextCompat
import net.sudame.nikki.core.CalendarEvent
import net.sudame.nikki.core.CalendarEvents

/**
 * 端末のカレンダーの予定を読む。読むだけで書き換えず、DB にも保存しない。
 * 表示中のカレンダーの予定を読み、Google カレンダーの祝日のカレンダーは除く（祝日はアプリの中で別に出す）。
 */
class CalendarSource(
  private val context: Context,
) {
  fun granted(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

  /**
   * [fromMs] から [toMs] までにかかる予定。繰り返しの予定は 1 回ずつに分けて返す。
   * 終日の予定は UTC の 0 時で持つので、端末の時刻帯によっては範囲の外に落ちる。呼ぶ側で前後に 1 日ずつ広げて読む。
   */
  fun read(
    fromMs: Long,
    toMs: Long,
  ): List<CalendarEvent> {
    if (!granted()) return emptyList()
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
      )
    val events = mutableListOf<CalendarEvent>()
    try {
      context.contentResolver
        .query(uri, projection, "${Instances.VISIBLE} = 1", null, "${Instances.BEGIN} ASC")
        ?.use { cursor ->
          while (cursor.moveToNext()) {
            if (CalendarEvents.isHolidayCalendar(cursor.getString(6))) continue
            events +=
              CalendarEvent(
                title = cursor.getString(0).orEmpty(),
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
