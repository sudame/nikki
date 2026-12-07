package net.sudame.nikki.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.ShownOnly

/**
 * 設定の画面。上に記録の許可（[header]）、下に名前を付けた場所の一覧を出す。場所は押すと名前を変えたり消したりできる。
 * いちばん下に、同梱したデータの出典を出す。
 */
@Composable
fun PlacesScreen(
  places: List<KnownPlace>,
  placeNames: Map<Long, ShownOnly>,
  placeNamesLoaded: Boolean,
  onRename: (KnownPlace, String) -> Unit,
  onDelete: (KnownPlace) -> Unit,
  header: @Composable () -> Unit,
) {
  var editing by remember { mutableStateOf<KnownPlace?>(null) }
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item { header() }
    item {
      Text("名前を付けた場所", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink, modifier = Modifier.padding(top = 8.dp))
    }
    item {
      Text(
        "タイムラインの滞在を押すと、その場所に名前を付けられます。名前は、中心から 30m 以内の滞在に使います。近くに名前付きの場所がいくつかあるときは、いちばん近い場所の名前を使います。",
        fontSize = 13.sp,
        color = Palette.sub,
        modifier = Modifier.padding(bottom = 8.dp),
      )
    }
    if (places.isEmpty()) {
      item { Card { Text("まだ名前を付けた場所はありません。", fontSize = 14.sp, color = Palette.sub) } }
    }
    items(places, key = { it.id }) { place ->
      Card(Modifier.clip(RoundedCornerShape(16.dp)).clickable { editing = place }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            val own = place.name.ifBlank { null }
            val fetched = placeNames[place.id]?.forScreen
            // 候補から選んだだけの場所で名前が引けないとき（施設が消えた、通信できないなど）は、押して名前を付け直してもらう
            val fallback = if (placeNamesLoaded) "名前を引けません。押して名前を付けてください" else "（名前を読み込んでいます）"
            Text(own ?: fetched ?: fallback, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
            if (own == null && fetched != null) GoogleMapsAttribution()
            Text("%.4f, %.4f".format(java.util.Locale.US, place.latitude, place.longitude), fontSize = 11.sp, color = Palette.faint)
          }
          Text("›", fontSize = 20.sp, color = Palette.faint)
        }
      }
    }
    item { DataSources() }
  }
  editing?.let { place ->
    PlaceDialog(
      place,
      place.name.ifBlank {
        // 引いた名前を欄に入れるが、変えずに保存しても名前は保存しない（PlaceEdits.rename）
        placeNames[place.id]?.forScreen.orEmpty()
      },
      onDismiss = { editing = null },
      onRename = { onRename(place, it) },
      onDelete = { onDelete(place) },
    )
  }
}

@Composable
private fun PlaceDialog(
  place: KnownPlace,
  shownName: String,
  onDismiss: () -> Unit,
  onRename: (String) -> Unit,
  onDelete: () -> Unit,
) {
  var name by remember { mutableStateOf(shownName) }
  var confirmDelete by remember { mutableStateOf(false) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (confirmDelete) "「$shownName」を消しますか？" else "場所の名前") },
    text = {
      if (confirmDelete) {
        Text("記録は消えません。この辺りの滞在には、また自動で地名が付きます。")
      } else {
        OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = {
      if (confirmDelete) {
        TextButton(onClick = {
          onDelete()
          onDismiss()
        }) { Text("消す", color = Palette.accent) }
      } else {
        TextButton(onClick = {
          onRename(name)
          onDismiss()
        }) { Text("保存") }
      }
    },
    dismissButton = {
      if (confirmDelete) {
        TextButton(onClick = { confirmDelete = false }) { Text("やめる") }
      } else {
        TextButton(onClick = { confirmDelete = true }) { Text("消す…", color = Palette.sub) }
      }
    },
  )
}

/** 使っているデータの出典。国土数値情報と Open-Meteo の天気は CC BY 4.0（互換）なので、出典と加工したことを書く。 */
@Composable
private fun DataSources() {
  Column(Modifier.padding(top = 24.dp)) {
    Text("データの出典", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
    Text(
      "電車の路線名は、「国土数値情報（鉄道データ）」（国土交通省）（https://nlftp.mlit.go.jp/ksj/gml/datalist/KsjTmplt-N02-2025.html）を加工して推測しています。" +
        "推測は端末の中だけで行い、位置はどこにも送りません。",
      fontSize = 12.sp,
      color = Palette.sub,
      modifier = Modifier.padding(top = 4.dp),
    )
    Text(
      "天気と気温は Open-Meteo.com（https://open-meteo.com/）のデータで、CC BY 4.0（https://creativecommons.org/licenses/by/4.0/）で提供されています。" +
        "天気の番号を日本語の言葉に置き換え、気温を整数に丸めて出しています。" +
        "問い合わせには、滞在の位置を小数 2 桁（約 1km）に丸めた座標と日付、端末の時刻帯を送ります。",
      fontSize = 12.sp,
      color = Palette.sub,
      modifier = Modifier.padding(top = 8.dp),
    )
  }
}
