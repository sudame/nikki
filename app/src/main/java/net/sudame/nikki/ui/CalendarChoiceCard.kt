package net.sudame.nikki.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.sudame.nikki.sources.DeviceCalendar

/**
 * タイムラインに予定を出すカレンダーを選ぶカード。端末の表示中のカレンダーを、カレンダー名とアカウント名で並べる。
 * まだ一度も選んでいなければ（[chosen] が null）、すべてにチェックが付いている。
 */
@Composable
fun CalendarChoiceCard(
  calendars: List<DeviceCalendar>,
  chosen: Set<String>?,
  onShow: (String, Boolean) -> Unit,
) {
  Card(Modifier.padding(top = 12.dp)) {
    Text("タイムラインに出すカレンダー", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
    Text(
      "チェックを付けたカレンダーの予定を、その時刻の滞在に小さく添えます。予定の中身は保存しません。",
      fontSize = 12.sp,
      color = Palette.sub,
      lineHeight = 18.sp,
      modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
    )
    if (calendars.isEmpty()) {
      Text("表示中のカレンダーがありません。", fontSize = 13.sp, color = Palette.sub, modifier = Modifier.padding(top = 4.dp))
    }
    calendars.forEach { calendar ->
      val shown = chosen == null || calendar.key in chosen
      Row(
        Modifier
          .fillMaxWidth()
          .toggleable(value = shown, role = Role.Checkbox) { onShow(calendar.key, it) }
          .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Checkbox(
          checked = shown,
          onCheckedChange = null,
          colors = CheckboxDefaults.colors(checkedColor = Palette.stay, uncheckedColor = Palette.faint),
          modifier = Modifier.padding(end = 12.dp),
        )
        Column(Modifier.weight(1f)) {
          Text(
            calendar.name.ifBlank { "名前のないカレンダー" },
            fontSize = 14.sp,
            color = Palette.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (calendar.account.isNotBlank() && calendar.account != calendar.name) {
            Text(calendar.account, fontSize = 11.sp, color = Palette.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }
    }
  }
}
