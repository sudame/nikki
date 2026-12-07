package net.sudame.nikki

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import net.sudame.nikki.core.DayStay
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.TraceRow
import net.sudame.nikki.tracking.StoppedNotice
import net.sudame.nikki.ui.CalendarChoiceCard
import net.sudame.nikki.ui.CalendarScreen
import net.sudame.nikki.ui.DayNoteSheet
import net.sudame.nikki.ui.ImportCard
import net.sudame.nikki.ui.MainScreen
import net.sudame.nikki.ui.MainViewModel
import net.sudame.nikki.ui.NikkiTheme
import net.sudame.nikki.ui.NoteSheet
import net.sudame.nikki.ui.Palette
import net.sudame.nikki.ui.PlaceVisitsScreen
import net.sudame.nikki.ui.PlacesScreen
import net.sudame.nikki.ui.SETTINGS_TAB
import net.sudame.nikki.ui.SetupActions
import net.sudame.nikki.ui.SetupCard
import net.sudame.nikki.ui.TODAY_TAB
import net.sudame.nikki.ui.TodayActions
import net.sudame.nikki.ui.TodayScreen
import net.sudame.nikki.ui.TraceSheet
import net.sudame.nikki.ui.VisitsActions

/** 画面を開いている間に、きょうを読み直す間隔。止まっている間の記録の間隔（10 分）より短くする。 */
private const val RELOAD_TODAY_MS = 5 * 60_000L

class MainActivity : ComponentActivity() {
  private val viewModel: MainViewModel by viewModels()

  private val blocked by lazy { getSharedPreferences("permissions", MODE_PRIVATE) }

  /** いま求めている許可と、求める前にシステムが「理由を説明すべき」と言っていたか。 */
  private var pending: Pair<String, Boolean>? = null

  private val request =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      pending?.let { (permission, rationaleBefore) ->
        val denied = result[permission] == false
        // 1 回断られると「理由を説明すべき」になり、2 回目に断られると戻る。ダイアログを閉じただけなら変わらない
        if (denied && rationaleBefore && !shouldShowRequestPermissionRationale(permission)) {
          blocked.edit { putBoolean(permission, true) }
        }
        if (result[permission] == true) blocked.edit { remove(permission) }
      }
      pending = null
      viewModel.refresh()
    }

  private val pickTimeline = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importTimeline) }

  private val requestHealth =
    registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
      val count = if (granted.containsAll(nikki.steps.requested())) 0 else blocked.getInt(HEALTH_DENIALS, 0) + 1
      blocked.edit { putInt(HEALTH_DENIALS, count) }
      viewModel.refresh()
    }

  private val requestSleep =
    registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
      // 過去のデータを読む許可は歩数と共有で必須ではないので、睡眠を読む許可だけで断られたかを見る
      val count = if (granted.containsAll(nikki.sleep.permissions)) 0 else blocked.getInt(SLEEP_DENIALS, 0) + 1
      blocked.edit { putInt(SLEEP_DENIALS, count) }
      viewModel.refresh()
    }

  private val requestExercise =
    registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
      // 睡眠と同じく、運動を読む許可だけで断られたかを見る
      val count = if (granted.containsAll(nikki.exercise.permissions)) 0 else blocked.getInt(EXERCISE_DENIALS, 0) + 1
      blocked.edit { putInt(EXERCISE_DENIALS, count) }
      viewModel.refresh()
    }

  private val setupActions by lazy {
    SetupActions(
      location = { ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) },
      // 「常に許可」は、位置の許可を得たあとに別に求める。システムの設定画面が開く
      background = { ask(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
      notifications = { ask(Manifest.permission.POST_NOTIFICATIONS) },
      activity = { ask(Manifest.permission.ACTIVITY_RECOGNITION) },
      // 一部だけ許可しているときは、もう一度求めるとシステムが写真を選び直す画面を出す
      photos = { ask(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION) },
      steps = ::askSteps,
      sleep = ::askSleep,
      exercise = ::askExercise,
      calendar = { ask(Manifest.permission.READ_CALENDAR) },
    )
  }

  /**
   * 許可を求める。2 回断られた許可はシステムがダイアログを出さなくなるので、アプリの設定画面を開く。
   * 2 回断られたかどうかは、求める前後の「理由を説明すべきか」の変わり方で見分ける（[request]）。
   */
  private fun ask(vararg permissions: String) {
    val first = permissions.first()
    // 写真を一部だけ許可しているときは、求め直すとシステムが選び直す画面を出す
    val partialPhotos = first == Manifest.permission.READ_MEDIA_IMAGES && nikki.photos.granted()
    // 「常に許可」は、求めるとシステムの設定画面が開く
    val viaSettings = first == Manifest.permission.ACCESS_BACKGROUND_LOCATION
    if (blocked.getBoolean(first, false) && !partialPhotos && !viaSettings) {
      startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
      return
    }
    pending = first to shouldShowRequestPermissionRationale(first)
    request.launch(arrayOf(*permissions))
  }

  /** Health Connect は 2 回続けて断られると画面を出さなくなるので、その後は Health Connect の設定を開く。 */
  private fun askSteps() {
    if (blocked.getInt(HEALTH_DENIALS, 0) >= 2) {
      runCatching { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }
      return
    }
    requestHealth.launch(nikki.steps.requested())
  }

  /** 睡眠の許可も、歩数と同じく 2 回続けて断られたら Health Connect の設定を開く。 */
  private fun askSleep() {
    if (blocked.getInt(SLEEP_DENIALS, 0) >= 2) {
      runCatching { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }
      return
    }
    requestSleep.launch(nikki.sleep.requested())
  }

  /** 運動の許可も、睡眠と同じく 2 回続けて断られたら Health Connect の設定を開く。 */
  private fun askExercise() {
    if (blocked.getInt(EXERCISE_DENIALS, 0) >= 2) {
      runCatching { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }
      return
    }
    requestExercise.launch(nikki.exercise.requested())
  }

  private companion object {
    const val HEALTH_DENIALS = "health_denials"
    const val SLEEP_DENIALS = "sleep_denials"
    const val EXERCISE_DENIALS = "exercise_denials"
  }

  /** 許可の一覧を開くよう頼まれた回数。位置の許可がなくて記録が止まった通知から開いたときに増え、そのたび設定のタブへ移る。 */
  private val setupRequests = mutableIntStateOf(0)

  private fun takeSetupRequest(intent: Intent) {
    if (intent.getBooleanExtra(StoppedNotice.EXTRA_OPEN_SETUP, false)) setupRequests.intValue++
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val paper = Palette.paper.toArgb()
    enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(paper, paper), navigationBarStyle = SystemBarStyle.light(paper, paper))
    // 画面を回して作り直したときは、開いたときの頼みをもう一度は受けない
    if (savedInstanceState == null) takeSetupRequest(intent)
    addOnNewIntentListener(::takeSetupRequest)
    setContent { NikkiTheme { App(viewModel, setupActions, setupRequests.intValue) { pickTimeline.launch(arrayOf("*/*")) } } }
  }
}

@Composable
private fun App(
  viewModel: MainViewModel,
  setupActions: SetupActions,
  setupRequest: Int,
  onPickTimeline: () -> Unit,
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val context = LocalContext.current
  var tab by rememberSaveable { mutableIntStateOf(TODAY_TAB) }
  LaunchedEffect(setupRequest) {
    if (setupRequest > 0) {
      tab = SETTINGS_TAB
      // 許可の一覧は場所の一覧の上にあるので、訪れた日の画面を開いていたら閉じる
      viewModel.closeVisits()
    }
  }
  var openRow by remember { mutableStateOf<TraceRow?>(null) }
  var openNote by remember { mutableStateOf<Note?>(null) }
  var editingDayNote by remember { mutableStateOf(false) }
  // シートで書いている間は、4 時を過ぎても日を移さない。閉じたら移る
  val editing = openRow != null || openNote != null || editingDayNote
  LaunchedEffect(editing) { viewModel.setEditing(editing) }
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
  // 「きょう」のタブできょうを開いたまま置いておいても、新しい点と日付の変わり目を拾う
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  val watchingToday = tab == TODAY_TAB && state.day.date == state.today
  LaunchedEffect(lifecycle, watchingToday) {
    if (!watchingToday) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      while (true) {
        delay(RELOAD_TODAY_MS)
        viewModel.reloadToday()
      }
    }
  }

  // 訪れた日の一覧から日を開いたときの戻り先。タブを押して移ったら忘れる
  var returnTab by rememberSaveable { mutableStateOf<Int?>(null) }
  // 場所の一覧の位置。訪れた日の画面から戻ったとき、一番上からでなく元の位置で出す
  val placesList = rememberLazyListState()
  MainScreen(
    state,
    tab,
    onTab = {
      tab = it
      returnTab = null
    },
    onToday = viewModel::showToday,
    onBack = { viewModel.back() },
    returnTab = returnTab,
    onReturn = {
      tab = returnTab ?: TODAY_TAB
      returnTab = null
    },
  ) { shown ->
    when (shown) {
      TODAY_TAB -> {
        TodayScreen(
          state,
          TodayActions(
            onPrev = { viewModel.selectDate(state.day.date.minusDays(1)) },
            onNext = { viewModel.selectDate(state.day.date.plusDays(1)) },
            onRow = { openRow = it },
            onNote = { openNote = it },
            onDayNote = { editingDayNote = true },
            onToggleEvents = viewModel::toggleEvents,
            onDate = { viewModel.selectDate(it) },
            onYearsAgoShown = { viewModel.nameYearsAgo(it) },
            setup = setupActions,
          ),
        )
      }

      1 -> {
        CalendarScreen(state, viewModel::loadMonth) {
          viewModel.selectDate(it)
          tab = TODAY_TAB
        }
      }

      else -> {
        val visits = state.visits
        val visited = visits?.let { v -> state.places.firstOrNull { it.id == v.placeId } }
        if (visits != null && visited != null) {
          BackHandler(onBack = viewModel::closeVisits)
          PlaceVisitsScreen(
            visited,
            state.placeNames[visited.id],
            state.placeNamesLoaded,
            visits,
            state.today,
            state.zone,
            VisitsActions(
              onBack = viewModel::closeVisits,
              onMonth = viewModel::visitsMonth,
              onDate = {
                viewModel.selectDate(it)
                tab = TODAY_TAB
                returnTab = SETTINGS_TAB
              },
              onCopy = { text ->
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("nikki", text))
                // 入れたことはシステムが知らせる（Android 13 から。minSdk は 34）ので、重ねて知らせない
              },
              onRename = { viewModel.renamePlace(visited, it) },
              onDelete = { viewModel.deletePlace(visited) },
            ),
          )
        } else {
          PlacesScreen(state.places, state.placeNames, state.placeNamesLoaded, viewModel::openVisits, listState = placesList) {
            Column {
              SetupCard(state.setup, setupActions)
              ImportCard(state.importing, onPickTimeline)
              if (state.setup.calendar) CalendarChoiceCard(state.calendars, state.chosenCalendars, viewModel::showCalendar)
            }
          }
        }
      }
    }
  }

  openRow?.let { row ->
    val stay = row.trace as? DayStay
    // 滞在のシートを開いたら、近くの店や施設を候補として読む
    LaunchedEffect(row.startMs) { if (stay != null) viewModel.loadCandidates(stay.trace) }
    TraceSheet(row, state.day.names[row.startMs], state.candidates, state.day.date, state.zone, onDismiss = { openRow = null }) { edit, note ->
      if (edit != null && stay != null) viewModel.namePlace(stay.trace, stay.place, edit.name, edit.placeId, edit.separate)
      // 新しい一言は、行の足どりの始まりを指す。滞在のシートから書いたら、その滞在の始まりになる
      val existing = row.ownNote
      if (existing != null || note.isNotBlank()) viewModel.saveNote(existing?.id, existing?.atMs ?: row.startMs, note)
      openRow = null
    }
  }
  openNote?.let { note ->
    NoteSheet(note, state.day.date, state.zone, onDismiss = { openNote = null }) {
      viewModel.saveNote(note.id, note.atMs, it)
      openNote = null
    }
  }
  if (editingDayNote) {
    DayNoteSheet(state.day.date, state.day.dayNote, onDismiss = { editingDayNote = false }) {
      viewModel.saveDayNote(it)
      editingDayNote = false
    }
  }
}
