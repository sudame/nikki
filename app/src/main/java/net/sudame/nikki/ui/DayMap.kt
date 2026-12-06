package net.sudame.nikki.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import net.sudame.nikki.BuildConfig
import net.sudame.nikki.core.DayTimeline
import net.sudame.nikki.core.MoveEntry
import net.sudame.nikki.core.StayEntry

/**
 * その日の経路と滞在地の地図。一覧の中でスクロールを邪魔しないよう、動かせないライトモードで描く。
 * API キーがなければ地図の代わりに案内を出す。
 */
@Composable
fun DayMap(timeline: DayTimeline?) {
  val shape = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp))
  val standIn = LocalMapStandIn.current
  if (standIn == null && !BuildConfig.HAS_MAPS_KEY) {
    Card {
      Text("地図を出すには、GOOGLE_MAPS_API_KEY か local.properties の maps.apiKey に API キーを入れてビルドし直してください。", fontSize = 13.sp, color = Palette.sub)
    }
    return
  }
  val stays = timeline?.entries.orEmpty().filterIsInstance<StayEntry>()
  val moves = timeline?.entries.orEmpty().filterIsInstance<MoveEntry>()
  val all =
    stays.map { LatLng(it.segment.latitude, it.segment.longitude) } +
      moves.flatMap { move -> move.segment.path.map { LatLng(it.latitude, it.longitude) } }
  if (all.isEmpty()) return
  if (standIn != null) {
    standIn(shape)
    return
  }

  val camera = rememberCameraPositionState()
  var loaded by remember { mutableStateOf(false) }
  val padding = with(LocalDensity.current) { 32.dp.roundToPx() }
  LaunchedEffect(all, loaded) {
    if (!loaded) return@LaunchedEffect
    val update =
      if (all.distinct().size == 1) {
        CameraUpdateFactory.newLatLngZoom(all.first(), 15f)
      } else {
        CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().apply { all.forEach(::include) }.build(), padding)
      }
    camera.move(update)
  }

  Box(shape, contentAlignment = Alignment.Center) {
    GoogleMap(
      modifier = Modifier.fillMaxSize(),
      cameraPositionState = camera,
      googleMapOptionsFactory = { GoogleMapOptions().liteMode(true) },
      uiSettings = MapUiSettings(mapToolbarEnabled = false, zoomControlsEnabled = false),
      onMapLoaded = { loaded = true },
    ) {
      // 区切りごとに手段の色で引く
      moves.flatMap { it.legs }.filter { it.path.size >= 2 }.forEach { leg ->
        Polyline(
          points = leg.path.map { LatLng(it.latitude, it.longitude) },
          color = leg.mode.color(),
          width = 10f,
        )
      }
      stays.forEach { stay ->
        Circle(
          center = LatLng(stay.segment.latitude, stay.segment.longitude),
          radius = 60.0,
          fillColor = Palette.stay.copy(alpha = 0.35f),
          strokeColor = Palette.stay,
          strokeWidth = 4f,
        )
      }
      timeline?.entries.orEmpty().flatMap { it.photos }.filter { it.latitude != null && it.longitude != null }.forEach { photo ->
        Circle(
          center = LatLng(photo.latitude!!, photo.longitude!!),
          radius = 20.0,
          fillColor = Palette.accent,
          strokeColor = Palette.card,
          strokeWidth = 3f,
        )
      }
    }
    if (!loaded) Text("地図を読み込んでいます", fontSize = 12.sp, color = Palette.sub, modifier = Modifier.padding(8.dp))
  }
}
