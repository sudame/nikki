package net.sudame.nikki.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.sudame.nikki.core.Entry
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.MoveEntry
import net.sudame.nikki.core.StayEntry
import java.time.LocalDate
import java.time.ZoneId

/**
 * 区間を押したときのシート。滞在なら場所の名前、どちらも一言を書ける。
 * 一言は区間の最初の一言を書き換え、なければ区間の始まりの時刻で足す。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(
  entry: Entry,
  geocoded: String?,
  date: LocalDate,
  zone: ZoneId,
  onDismiss: () -> Unit,
  onSave: (placeName: String?, note: String) -> Unit,
) {
  val note = entry.notes.firstOrNull()
  val stay = entry as? StayEntry
  var placeName by rememberSaveable(entry.startMs) { mutableStateOf(stay?.place?.name ?: geocoded.orEmpty()) }
  var text by rememberSaveable(entry.startMs) { mutableStateOf(note?.text.orEmpty()) }

  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Palette.paper) {
    Column(
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp)
        .imePadding(),
    ) {
      val title =
        when (entry) {
          is StayEntry -> stay?.place?.name ?: geocoded ?: "名前のない場所"
          is MoveEntry -> entry.mode.label
        }
      Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
      Text(
        "${Format.clock(entry.startMs, date, zone)}〜${Format.clock(entry.endMs, date, zone)}",
        fontSize = 13.sp,
        color = Palette.sub,
      )
      Spacer(Modifier.height(16.dp))
      if (stay != null) {
        OutlinedTextField(
          value = placeName,
          onValueChange = { placeName = it },
          label = { Text("この場所の名前") },
          supportingText = { Text(if (stay.place == null) "付けると、次からこの辺りの滞在にこの名前を使います" else "名前を変えると、この場所のほかの日の記録も変わります") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
      }
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("一言") },
        minLines = 2,
        modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(16.dp))
      Row {
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onDismiss) { Text("やめる") }
        Button(onClick = {
          // 地名をそのまま残しただけなら、名前付きの場所は作らない
          val changed = stay != null && placeName.isNotBlank() && placeName != (stay.place?.name ?: geocoded.orEmpty())
          onSave(if (changed) placeName else null, text)
        }) { Text("保存") }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayNoteSheet(
  date: LocalDate,
  current: String,
  onDismiss: () -> Unit,
  onSave: (String) -> Unit,
) {
  // 日付が変われば欄を作り直す。前の日の一言を別の日に保存しないため
  var text by rememberSaveable(date) { mutableStateOf(current) }
  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Palette.paper) {
    Column(
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp)
        .imePadding(),
    ) {
      Text(Format.date(date), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
      Spacer(Modifier.height(12.dp))
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("きょうの一言") },
        minLines = 4,
        modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(16.dp))
      Row {
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onDismiss) { Text("やめる") }
        Button(onClick = { onSave(text) }) { Text("保存") }
      }
    }
  }
}
