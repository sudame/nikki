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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import net.sudame.nikki.core.DayGap
import net.sudame.nikki.core.DayMove
import net.sudame.nikki.core.DayStay
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceChoice
import net.sudame.nikki.core.PlaceEdit
import net.sudame.nikki.core.PlaceEdits
import net.sudame.nikki.core.RankedCandidate
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.TraceRow
import net.sudame.nikki.sources.PlaceName
import java.time.LocalDate
import java.time.ZoneId

/**
 * タイムラインの行を押したときのシート。滞在なら場所の名前を、どの行でも一言を書ける。
 * 一言は、行の足どりの始まりを指す一言を書き換え、なければその時刻を指す一言を足す。
 * 行にはほかの時刻を指す一言も添えて見せるが、それはここでは書き換えない（一言を押して開く [NoteSheet] で書き換える）。
 *
 * 滞在では、どこの滞在かが分かるよう小さな地図を出し、近くの店や施設を候補として並べる。
 * 候補を押すと名前の欄に入り、地図にその場所のピンが立つ。
 */
@Composable
fun TraceSheet(
  row: TraceRow,
  autoName: PlaceName?,
  candidates: CandidatesState,
  date: LocalDate,
  zone: ZoneId,
  onDismiss: () -> Unit,
  onSave: (place: PlaceEdit?, note: String) -> Unit,
) {
  // 画面の保存状態は行ごとに分ける。画面を作り直すとシートは閉じ、受け取られなかった前の行の欄の文字や押した候補が、
  // 次に開いた別の行のシートに渡ってしまう。そのまま保存すると、前の滞在で押した候補の場所 ID が別の滞在に入る
  val holder = rememberSaveableStateHolder()
  holder.SaveableStateProvider(row.startMs) { TraceSheetContent(row, autoName, candidates, date, zone, onDismiss, onSave) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TraceSheetContent(
  row: TraceRow,
  autoName: PlaceName?,
  candidates: CandidatesState,
  date: LocalDate,
  zone: ZoneId,
  onDismiss: () -> Unit,
  onSave: (place: PlaceEdit?, note: String) -> Unit,
) {
  val note = row.ownNote
  val stay = row.trace as? DayStay
  val shownName = stay?.place?.name?.ifBlank { null } ?: autoName?.text?.forScreen
  // 開いた時点の名前を覚えておき、保存するときはこれと比べる。開いている間に自動の名前が変わっても、本人が触っていなければ保存しない
  val openedName by rememberSaveable(row.startMs) { mutableStateOf(shownName.orEmpty()) }
  var placeName by rememberSaveable(row.startMs) { mutableStateOf(openedName) }
  var text by rememberSaveable(row.startMs) { mutableStateOf(note?.text.orEmpty()) }
  // 最後に押した候補。欄を書き換えても覚えておき、欄の文字が候補の名前と同じなら選んだことにする（PlaceEdits.picked）。
  // 今の名前と同じ候補を選んでも名前付きの場所として残せるよう、押したことを覚える。画面を作り直しても欄と一緒に戻す
  var tapped by rememberSaveable(row.startMs, stateSaver = CandidateSaver) { mutableStateOf<PlaceCandidate?>(null) }
  val shownCandidates = candidates.list.map { it.candidate }
  val picked = PlaceEdits.picked(placeName, openedName, tapped, shownCandidates)
  // 名前付きの場所に当たった滞在で名前を変えるとき、その場所の名前を変えるか、別の場所として登録するか
  val current = stay?.place
  var separate by rememberSaveable(row.startMs) { mutableStateOf(current != null && PlaceChoice.suggestSeparate(stay.trace, current)) }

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
        when (val trace = row.trace) {
          is DayStay -> shownName ?: "名前のない場所"
          is DayMove -> trace.summary
          is DayGap -> "記録なし"
        }
      Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
      if (stay?.place?.name.isNullOrBlank() && autoName?.fromGoogle == true) GoogleMapsAttribution()
      Text(
        "${Format.clock(row.startMs, date, zone)}〜${Format.clock(row.endMs, date, zone)}",
        fontSize = 13.sp,
        color = Palette.sub,
      )
      Spacer(Modifier.height(16.dp))
      if (stay != null) {
        StayMap(stay.trace.latitude, stay.trace.longitude, picked)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
          value = placeName,
          onValueChange = { placeName = it },
          label = { Text("この場所の名前") },
          supportingText = { Text("付けると、次からこの辺り（30m 以内）の滞在にこの名前を使います") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        val editing = picked != null || placeName.trim() != openedName
        if (current != null && editing) {
          SeparateChoice(currentName = openedName, separate = separate) { separate = it }
        }
        CandidateList(candidates, picked) {
          tapped = it.candidate
          // 欄に入れた名前は、候補の名前のまま保存すれば場所 ID だけを残す（PlaceEdits.fromSheet）
          placeName = it.candidate.name.forScreen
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
        Button(onClick = { onSave(PlaceEdits.fromSheet(placeName, openedName, tapped, separate, shownCandidates).takeIf { stay != null }, text) }) {
          Text("保存")
        }
      }
    }
  }
}

/** 添えた一言 1 つを書き換えるシート。空にして保存すると消す。指す時刻は変えない。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteSheet(
  note: Note,
  date: LocalDate,
  zone: ZoneId,
  onDismiss: () -> Unit,
  onSave: (String) -> Unit,
) {
  var text by rememberSaveable(note.id) { mutableStateOf(note.text) }
  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Palette.paper) {
    Column(
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp)
        .imePadding(),
    ) {
      Text("${Format.clock(note.atMs, date, zone)}の一言", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
      Spacer(Modifier.height(16.dp))
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("一言") },
        supportingText = { Text("空にして保存すると消します") },
        minLines = 2,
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

/**
 * 押した候補を、画面を作り直しても戻せるように残す。名前の欄の文字も同じように残っている。
 * 戻せないと、欄に候補の名前だけが残り、変えずに保存しても施設の名前が本人の名前として残ってしまう。
 */
private val CandidateSaver =
  Saver<PlaceCandidate?, ArrayList<Any?>>(
    save = { c -> c?.let { arrayListOf(it.name.forScreen, it.latitude, it.longitude, it.placeId, ArrayList(it.types), it.type, it.primaryType) } },
    restore = { v ->
      @Suppress("UNCHECKED_CAST")
      PlaceCandidate(
        name = ShownOnly(v[0] as String),
        latitude = v[1] as Double,
        longitude = v[2] as Double,
        placeId = v[3] as String?,
        types = v[4] as List<String>,
        type = v[5] as String?,
        primaryType = v[6] as String?,
      )
    },
  )

/** 滞在の場所の小さな地図。滞在の範囲を円で、選んだ候補をピンで示す。 */
@Composable
private fun StayMap(
  latitude: Double,
  longitude: Double,
  picked: PlaceCandidate?,
) {
  val shape =
    Modifier
      .fillMaxWidth()
      .height(180.dp)
      .clip(RoundedCornerShape(16.dp))
  LocalMapStandIn.current?.let {
    it(shape)
    return
  }
  if (!BuildConfig.HAS_MAPS_KEY) return
  val center = LatLng(latitude, longitude)
  val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(center, MAP_ZOOM) }
  GoogleMap(
    modifier = shape,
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
    picked?.let { Marker(state = rememberUpdatedMarkerState(LatLng(it.latitude, it.longitude)), title = it.name.forScreen) }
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
            Text(ranked.candidate.name.forScreen, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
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
