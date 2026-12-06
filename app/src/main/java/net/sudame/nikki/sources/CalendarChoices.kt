package net.sudame.nikki.sources

import android.content.Context
import androidx.core.content.edit

/**
 * 予定を出すカレンダーとして本人が選んだカレンダーの ID。SharedPreferences に保存する。予定の中身は保存しない。
 * まだ一度も選んでいなければ null で、表示中のカレンダーをすべて出す。
 */
class CalendarChoices(
  context: Context,
) {
  private val prefs = context.getSharedPreferences("calendar", Context.MODE_PRIVATE)

  fun chosen(): Set<Long>? = prefs.getStringSet(KEY, null)?.mapNotNull { it.toLongOrNull() }?.toSet()

  fun save(chosen: Set<Long>?) {
    prefs.edit {
      if (chosen == null) remove(KEY) else putStringSet(KEY, chosen.map { it.toString() }.toSet())
    }
  }

  private companion object {
    const val KEY = "chosen"
  }
}
