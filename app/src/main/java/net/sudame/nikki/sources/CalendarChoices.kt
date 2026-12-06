package net.sudame.nikki.sources

import android.content.Context
import androidx.core.content.edit

/**
 * 予定を出すカレンダーとして本人が選んだカレンダーの鍵（`CalendarEvents.calendarKey`）。SharedPreferences に保存する。予定の中身は保存しない。
 * まだ一度も選んでいなければ null で、表示中のカレンダーをすべて出す。
 */
class CalendarChoices(
  context: Context,
) {
  private val prefs = context.getSharedPreferences("calendar", Context.MODE_PRIVATE)

  // getStringSet が返す集合は書き換えてはいけないので、写して返す
  fun chosen(): Set<String>? = prefs.getStringSet(KEY, null)?.toSet()

  fun save(chosen: Set<String>?) {
    prefs.edit {
      if (chosen == null) remove(KEY) else putStringSet(KEY, chosen.toSet())
    }
  }

  private companion object {
    const val KEY = "chosen_keys"
  }
}
