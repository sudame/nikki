package net.sudame.nikki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import net.sudame.nikki.BuildConfig
import net.sudame.nikki.core.Entry
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.MoveEntry
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceChoice
import net.sudame.nikki.core.RankedCandidate
import net.sudame.nikki.core.StayEntry
import net.sudame.nikki.sources.PlaceName
import java.time.LocalDate
import java.time.ZoneId

/**
 * 区間を押したときのシート。滞在なら場所の名前、どちらも一言を書ける。
 * 一言は区間の最初の一言を書き換え、なければ区間の始まりの時刻で足す。
 *
 * 滞在では、どこの滞在かが分かるよう小さな地図を出し、近くの店や施設を候補として並べる。
 * 候補を押すと名前の欄に入り、地図にその場所のピンが立つ。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(
  entry: Entry,
  autoName: PlaceName?,
  candidates: CandidatesState,
  date: LocalDate,
  zone: ZoneId,
  onDismiss: () -> Unit,
  onSave: (place: PlaceEdit?, note: String) -> Unit,
) {
  val note = entry.notes.firstOrNull()
  val stay = entry as? StayEntry
  val shownName = stay?.place?.name?.ifBlank { null } ?: autoName?.text
  var placeName by rememberSaveable(entry.startMs) { mutableStateOf(shownName.orEmpty()) }
  var text by rememberSaveable(entry.startMs) { mutableStateOf(note?.text.orEmpty()) }
  // 候補を選んだかどうか。今の名前と同じ候補を選んでも、名前付きの場所として残すために覚える
  var picked by remember(entry.startMs) { mutableStateOf<PlaceCandidate?>(null) }
  // 名前付きの場所に当たった滞在で名前を変えるとき、その場所の名前を変えるか、別の場所として登録するか
  val current = stay?.place
  var separate by rememberSaveable(entry.startMs) { mutableStateOf(current != null && PlaceChoice.suggestSeparate(stay.segment, current)) }

  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Palette.paper) {
    Column(
      Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp)
        .imePadding(),
    ) {
      val title =
        when (entry) {
          is StayEntry -> shownName ?: "名前のない場所"
          is MoveEntry -> entry.mode.label
        }
      Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
      if (stay?.place?.name.isNullOrBlank() && autoName?.fromGoogle == true) GoogleMapsAttribution()
      Text(
        "${Format.clock(entry.startMs, date, zone)}〜${Format.clock(entry.endMs, date, zone)}",
        fontSize = 13.sp,
        color = Palette.sub,
      )
      Spacer(Modifier.height(16.dp))
      if (stay != null) {
        StayMap(stay.segment.latitude, stay.segment.longitude, picked)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
          value = placeName,
          onValueChange = {
            placeName = it
            picked = null
          },
          label = { Text("この場所の名前") },
          supportingText = { Text("付けると、次からこの辺り（30m 以内）の滞在にこの名前を使います") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        val editing = picked != null || placeName.trim() != shownName.orEmpty()
        if (current != null && editing) {
          SeparateChoice(currentName = shownName.orEmpty(), separate = separate) { separate = it }
        }
        CandidateList(candidates, picked) {
          picked = it.candidate
          placeName = it.candidate.name
        }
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
          val trimmed = placeName.trim()
          // 自動で付いた名前をそのまま残しただけなら、名前付きの場所は作らない。候補を選んだときは作る
          val changed = stay != null && trimmed.isNotEmpty() && (picked != null || trimmed != shownName.orEmpty())
          val edit =
            if (!changed) {
              null
            } else {
              val chosen = picked
              // 候補を選んで名前を変えていなければ、施設の名前ではなく場所 ID を覚える（Places API の規約）
              if (chosen != null && chosen.placeId != null && trimmed == chosen.name) {
                PlaceEdit(name = "", placeId = chosen.placeId, separate = separate)
              } else {
                PlaceEdit(name = trimmed, placeId = null, separate = separate)
              }
            }
          onSave(edit, text)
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

/** 滞在の場所の小さな地図。滞在の範囲を円で、選んだ候補をピンで示す。 */
@Composable
private fun StayMap(
  latitude: Double,
  longitude: Double,
  picked: PlaceCandidate?,
) {
  if (!BuildConfig.HAS_MAPS_KEY) return
  val center = LatLng(latitude, longitude)
  val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(center, MAP_ZOOM) }
  GoogleMap(
    modifier =
      Modifier
        .fillMaxWidth()
        .height(180.dp)
        .clip(RoundedCornerShape(16.dp)),
    cameraPositionState = camera,
    googleMapOptionsFactory = { GoogleMapOptions().liteMode(true) },
    uiSettings = MapUiSettings(mapToolbarEnabled = false, zoomControlsEnabled = false),
  ) {
    Circle(
      center = center,
      radius = STAY_CIRCLE_M,
      fillColor = Palette.stay.copy(alpha = 0.2f),
      strokeColor = Palette.stay,
      strokeWidth = 4f,
    )
    picked?.let { Marker(state = rememberUpdatedMarkerState(LatLng(it.latitude, it.longitude)), title = it.name) }
  }
}

/** 近くの店や施設。押すとその名前を選ぶ。 */
@Composable
private fun CandidateList(
  state: CandidatesState,
  picked: PlaceCandidate?,
  onPick: (RankedCandidate) -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("近くの場所", fontSize = 13.sp, color = Palette.sub, modifier = Modifier.weight(1f))
    GoogleMapsAttribution()
  }
  when {
    state.loading -> {
      Text("探しています…", fontSize = 13.sp, color = Palette.faint)
    }

    state.failed -> {
      Text("近くの場所を読み込めませんでした。名前は欄に書いてください。", fontSize = 13.sp, color = Palette.faint)
    }

    state.list.isEmpty() -> {
      Text("近くに候補がありません。名前は欄に書いてください。", fontSize = 13.sp, color = Palette.faint)
    }

    else -> {
      state.list.forEach { ranked ->
        val selected = ranked.candidate == picked
        Row(
          Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Palette.stay.copy(alpha = 0.12f) else Palette.paper)
            .clickable { onPick(ranked) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(ranked.candidate.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
            Text(
              listOfNotNull(ranked.candidate.type, Format.distance(ranked.distanceM)).joinToString(" · "),
              fontSize = 12.sp,
              color = Palette.sub,
            )
          }
          if (selected) Text("✓", fontSize = 18.sp, color = Palette.stay)
        }
      }
    }
  }
}

/** 滞在の範囲を見渡せる縮尺。滞在の判定の半径（100m）が地図に収まる。 */
private const val MAP_ZOOM = 17f
private const val STAY_CIRCLE_M = 50.0

/**
 * シートで場所の名前を変えた内容。
 * [name] が空なら候補から選んだだけで、[placeId] の施設の名前を表示のたびに引く。
 * [separate] なら、当たっていた名前付きの場所は変えず、滞在の中心を新しい場所として登録する。
 */
data class PlaceEdit(
  val name: String,
  val placeId: String?,
  val separate: Boolean,
)

/** 名前付きの場所に当たった滞在で名前を変えるときの選択。 */
@Composable
private fun SeparateChoice(
  currentName: String,
  separate: Boolean,
  onChange: (Boolean) -> Unit,
) {
  Column(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
    ChoiceRow("この滞在を別の場所として登録する", "「$currentName」はそのまま残します", selected = separate) { onChange(true) }
    ChoiceRow("「$currentName」の名前を変える", "この場所のほかの日の記録も変わります", selected = !separate) { onChange(false) }
  }
}

@Composable
private fun ChoiceRow(
  title: String,
  detail: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(10.dp))
      .clickable(onClick = onClick)
      .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(selected = selected, onClick = onClick)
    Column {
      Text(title, fontSize = 14.sp, color = Palette.ink)
      Text(detail, fontSize = 12.sp, color = Palette.sub)
    }
  }
}

/**
 * Places API から引いた名前に添える帰属。規約で、Google Maps の内容であることを示す必要がある。
 * 地図（Google のロゴが入る）を出していない場所で、Places の名前や候補を出すときに使う。
 */
@Composable
fun GoogleMapsAttribution(modifier: Modifier = Modifier) {
  Text("Google Maps", fontSize = 11.sp, color = Palette.sub, modifier = modifier)
}
