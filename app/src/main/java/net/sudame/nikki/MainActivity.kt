package net.sudame.nikki

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.sudame.nikki.core.Entry
import net.sudame.nikki.core.StayEntry
import net.sudame.nikki.ui.CalendarScreen
import net.sudame.nikki.ui.DayNoteSheet
import net.sudame.nikki.ui.EntrySheet
import net.sudame.nikki.ui.MainViewModel
import net.sudame.nikki.ui.NikkiTheme
import net.sudame.nikki.ui.Palette
import net.sudame.nikki.ui.PlacesScreen
import net.sudame.nikki.ui.SetupActions
import net.sudame.nikki.ui.TodayActions
import net.sudame.nikki.ui.TodayScreen

private val TABS = listOf("きょう", "カレンダー", "場所")

class MainActivity : ComponentActivity() {
  private val viewModel: MainViewModel by viewModels()

  private val requestOne = registerForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refresh() }
  private val requestMany = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { viewModel.refresh() }
  private val requestHealth = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { viewModel.refresh() }

  private val setupActions by lazy {
    SetupActions(
      location = { requestMany.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
      // 「常に許可」は、位置の許可を得たあとに別に求める。システムの設定画面が開く
      background = { requestOne.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
      notifications = { requestOne.launch(Manifest.permission.POST_NOTIFICATIONS) },
      activity = { requestOne.launch(Manifest.permission.ACTIVITY_RECOGNITION) },
      photos = {
        requestMany.launch(
          arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
          ),
        )
      },
      steps = { requestHealth.launch(nikki.steps.permissions) },
    )
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val paper = Palette.paper.toArgb()
    enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(paper, paper), navigationBarStyle = SystemBarStyle.light(paper, paper))
    setContent { NikkiTheme { App(viewModel, setupActions) } }
  }
}

@Composable
private fun App(
  viewModel: MainViewModel,
  setupActions: SetupActions,
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  var tab by rememberSaveable { mutableIntStateOf(0) }
  var openEntry by remember { mutableStateOf<Entry?>(null) }
  var editingDayNote by remember { mutableStateOf(false) }
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

  Scaffold(
    containerColor = Palette.paper,
    topBar = { Box(Modifier.statusBarsPadding()) },
    bottomBar = { BottomTabs(tab) { tab = it } },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) {
      when (tab) {
        0 -> {
          TodayScreen(
            state,
            TodayActions(
              onPrev = { viewModel.selectDate(state.day.date.minusDays(1)) },
              onNext = { viewModel.selectDate(state.day.date.plusDays(1)) },
              onEntry = { openEntry = it },
              onDayNote = { editingDayNote = true },
              setup = setupActions,
            ),
          )
        }

        1 -> {
          CalendarScreen(state, viewModel::loadMonth) {
            viewModel.selectDate(it)
            tab = 0
          }
        }

        else -> {
          PlacesScreen(state.places, viewModel::renamePlace, viewModel::deletePlace)
        }
      }
    }
  }

  openEntry?.let { entry ->
    val geocoded = state.day.geocoded[entry.startMs]
    EntrySheet(entry, geocoded, state.day.date, state.zone, onDismiss = { openEntry = null }) { placeName, note ->
      if (placeName != null && entry is StayEntry) viewModel.namePlace(entry.segment, entry.place, placeName)
      val existing = entry.notes.firstOrNull()
      if (existing != null || note.isNotBlank()) viewModel.saveNote(existing?.id, existing?.timeMs ?: entry.startMs, note)
      openEntry = null
    }
  }
  if (editingDayNote) {
    DayNoteSheet(state.day.date, state.day.dayNote, onDismiss = { editingDayNote = false }) {
      viewModel.saveDayNote(it)
      editingDayNote = false
    }
  }
}

@Composable
private fun BottomTabs(
  selected: Int,
  onSelect: (Int) -> Unit,
) {
  Column(Modifier.fillMaxWidth().background(Palette.card).navigationBarsPadding()) {
    HorizontalDivider(color = Palette.line)
    Row(Modifier.fillMaxWidth().height(56.dp)) {
      TABS.forEachIndexed { i, label ->
        Column(
          Modifier.weight(1f).height(56.dp).clickable { onSelect(i) },
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
            color = if (i == selected) Palette.stay else Palette.sub,
          )
          Box(
            Modifier
              .padding(top = 4.dp)
              .width(18.dp)
              .height(3.dp)
              .clip(RoundedCornerShape(2.dp))
              .background(if (i == selected) Palette.stay else Palette.card),
          )
        }
      }
    }
  }
}
