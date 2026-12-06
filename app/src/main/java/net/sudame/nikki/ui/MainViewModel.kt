package net.sudame.nikki.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.core.CalendarSelection
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.DayInput
import net.sudame.nikki.core.DaySummary
import net.sudame.nikki.core.DayTimeline
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.ImportedVisits
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.Months
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceCandidates
import net.sudame.nikki.core.PlaceEdits
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.core.RankedCandidate
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.StayEntry
import net.sudame.nikki.core.Timeline
import net.sudame.nikki.nikki
import net.sudame.nikki.sources.DeviceCalendar
import net.sudame.nikki.sources.ImportResult
import net.sudame.nikki.sources.PlaceName
import net.sudame.nikki.tracking.Tracker
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** 記録に要る許可がそろっているか。 */
data class Setup(
  val location: Boolean = false,
  val background: Boolean = false,
  val notifications: Boolean = false,
  val activity: Boolean = false,
  /** すべての写真を読める。 */
  val photos: Boolean = false,
  /** 選んだ写真だけを読める。選び直す入り口を出す。 */
  val photosPartial: Boolean = false,
  val stepsAvailable: Boolean = false,
  val steps: Boolean = false,
  val calendar: Boolean = false,
) {
  /** 記録そのものに要る許可。欠けていたら「きょう」の画面で知らせる。ほかの許可は設定の画面で扱う。 */
  val essential: Boolean get() = location && background && notifications
}

data class DayState(
  val date: LocalDate,
  val timeline: DayTimeline? = null,
  /** 本人が付けた名前のない滞在に、自動で付けた名前。滞在の始まりの時刻で引く。 */
  val names: Map<Long, PlaceName> = emptyMap(),
  val dayNote: String = "",
  /** 1 日の一言を読み終えたか。読み終わる前に開くと、空の欄で上書きしてしまう。 */
  val dayNoteLoaded: Boolean = false,
  /** 端末のカレンダーの予定。保存せず、開くたびに読む。 */
  val events: DayEvents = DayEvents(),
  /** 「ほか n 件」を開いた予定の並び。滞在の始まりの時刻か [HEADER_EVENTS] で持つ。別の日を開くと畳む。 */
  val openEvents: Set<Long> = emptySet(),
)

/** [DayState.openEvents] で、日の見出しの下の予定を表す値。 */
const val HEADER_EVENTS = Long.MIN_VALUE

data class MonthState(
  val month: YearMonth,
  val days: Map<LocalDate, DaySummary> = emptyMap(),
  val notedDays: Set<LocalDate> = emptySet(),
)

/** タイムラインの取り込みの進み具合。[message] は終わったあとに出す一文。 */
data class ImportState(
  val running: Boolean = false,
  val segments: Int = 0,
  val message: String? = null,
)

/** シートに出す、場所の名前の候補。[stayStartMs] はどの滞在の候補か。 */
data class CandidatesState(
  val stayStartMs: Long? = null,
  val loading: Boolean = false,
  val list: List<RankedCandidate> = emptyList(),
  val failed: Boolean = false,
)

data class UiState(
  val zone: ZoneId,
  val today: LocalDate,
  val day: DayState,
  val month: MonthState,
  val places: List<KnownPlace> = emptyList(),
  /** 候補から選んだだけの場所の、引いた名前。場所の ID で引く。 */
  val placeNames: Map<Long, String> = emptyMap(),
  /** [placeNames] を引き終えたか。引いている間は「読み込んでいます」と出す。 */
  val placeNamesLoaded: Boolean = false,
  val setup: Setup = Setup(),
  val importing: ImportState = ImportState(),
  val candidates: CandidatesState = CandidatesState(),
  /** 端末の表示中のカレンダー。設定の画面で、予定を出すものを選ぶ。 */
  val calendars: List<DeviceCalendar> = emptyList(),
  /** 予定を出すカレンダーとして選んだ鍵（[DeviceCalendar.key]）。null ならすべて出す。 */
  val chosenCalendars: Set<String>? = null,
)

class MainViewModel(
  application: Application,
) : AndroidViewModel(application) {
  private val app = application.nikki
  private val zone: ZoneId = ZoneId.systemDefault()
  private val today = DayClock.dateOf(System.currentTimeMillis(), zone)
  private val _state = MutableStateFlow(UiState(zone, today, DayState(today), MonthState(YearMonth.from(today))))
  val state: StateFlow<UiState> = _state
  private var dayJob: Job? = null

  /** 予定を出すカレンダーの選択。チェックを変えたら保存する。 */
  private val selection = CalendarSelection { app.calendarChoices.save(it) }

  /** シートで出した候補。同じ場所でシートを開き直したときに、問い合わせ直さない。 */
  private val candidateCache = mutableMapOf<String, List<PlaceCandidate>>()

  /** 画面に戻るたびに呼ぶ。許可の状態と、いま見ている日と月を読み直す。 */
  fun refresh() {
    val now = DayClock.dateOf(System.currentTimeMillis(), zone)
    _state.update { it.copy(today = now) }
    // 画面にいるうちに始める。Health Connect の応答を待つと、その間に裏へ回ることがある
    Tracker.start(app)
    viewModelScope.launch {
      val setup = readSetup()
      _state.update { it.copy(setup = setup) }
    }
    loadDay(_state.value.day.date)
    loadMonth(_state.value.month.month)
    loadPlaces()
    loadCalendars()
  }

  private fun loadCalendars() {
    val token = selection.startLoad()
    viewModelScope.launch {
      val (calendars, stored) = withContext(Dispatchers.IO) { app.calendar.calendars() to app.calendarChoices.chosen() }
      val chosen = selection.loaded(token, calendars.map { it.key }, stored)
      _state.update { it.copy(calendars = calendars, chosenCalendars = chosen) }
    }
  }

  /**
   * カレンダー [key] の予定を出すかどうかを選ぶ。選んだら保存して、いま見ている日を読み直す。
   * 続けて押したときに書く順が入れ替わらないよう、画面のスレッドで書く（apply なので待たない）。
   */
  fun showCalendar(
    key: String,
    shown: Boolean,
  ) {
    val chosen = selection.set(key, shown)
    _state.update { it.copy(chosenCalendars = chosen) }
    loadDay(_state.value.day.date)
  }

  /** 予定の並び [key]（滞在の始まりの時刻か [HEADER_EVENTS]）の「ほか n 件」を開け閉めする。 */
  fun toggleEvents(key: Long) {
    _state.update {
      val open = it.day.openEvents
      it.copy(day = it.day.copy(openEvents = if (key in open) open - key else open + key))
    }
  }

  fun selectDate(date: LocalDate) {
    if (date.isAfter(_state.value.today)) return
    loadDay(date)
  }

  fun loadDay(date: LocalDate) {
    dayJob?.cancel()
    _state.update { if (it.day.date == date) it else it.copy(day = DayState(date)) }
    dayJob =
      viewModelScope.launch {
        // 1 日の一言は端末の DB だけから読むので、時間のかかるタイムラインより先に出す
        val dayNote = withContext(Dispatchers.IO) { app.repository.dayNote(date) }
        _state.update { it.copy(day = it.day.copy(date = date, dayNote = dayNote, dayNoteLoaded = true)) }
        val timeline =
          try {
            withContext(Dispatchers.IO) { buildDay(date) }
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "タイムラインを組み立てられなかった", e)
            // 前に読んだ予定を残すと、カレンダーで消した予定が出続ける
            _state.update { if (it.day.date != date) it else it.copy(day = it.day.copy(events = DayEvents())) }
            return@launch
          }
        _state.update { it.copy(day = it.day.copy(timeline = timeline)) }
        val events = withContext(Dispatchers.IO) { readEvents(date, timeline) }
        _state.update { if (it.day.date != date) it else it.copy(day = it.day.copy(events = events)) }
        nameStays(date, timeline)
      }
  }

  private suspend fun buildDay(date: LocalDate): DayTimeline {
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    // 日をまたぐ滞在を切れ目なく判定するため、前後の半日分の点も読む
    val margin = 12 * 3_600_000L
    val input =
      DayInput(
        points = app.repository.points(start - margin, end + margin),
        steps = app.steps.read(start, end),
        photos = app.photos.read(start, end),
        notes = app.repository.notes(start, end),
        places = app.repository.places(),
        activities = app.repository.activities(start - margin, end + margin),
        railways = app.railways,
      )
    return Timeline.build(date, zone, input)
  }

  /** カレンダーの予定を読み、滞在に添える。読めなくても、タイムラインはそのまま出す。 */
  private fun readEvents(
    date: LocalDate,
    timeline: DayTimeline,
  ): DayEvents {
    // 終日の予定は UTC の 0 時で持つので、時刻帯の分だけ範囲の外に落ちないよう、前後に 1 日ずつ広げて読む
    val margin = 24 * 3_600_000L
    return try {
      val events = app.calendar.read(timeline.startMs - margin, timeline.endMs + margin, app.calendarChoices.chosen())
      CalendarEvents.arrange(date, zone, events, timeline.entries)
    } catch (e: Exception) {
      Log.w(TAG, "カレンダーの予定を読めなかった", e)
      DayEvents()
    }
  }

  private suspend fun nameStays(
    date: LocalDate,
    timeline: DayTimeline,
  ) {
    // 取り込んだ日なら、Google の滞在の場所 ID から施設の名前を引ける
    val visits = withContext(Dispatchers.IO) { app.repository.importedVisits(timeline.startMs, timeline.endMs) }
    timeline.entries.filterIsInstance<StayEntry>().forEach { entry ->
      val stay = entry.segment
      val place = entry.place
      val name =
        withContext(Dispatchers.IO) {
          when {
            // 本人が付けた名前があれば、それを使う（画面は place.name を出す）
            place != null && place.name.isNotBlank() -> {
              null
            }

            // 候補から選んだだけの場所は、覚えた場所 ID から名前を引く。引けなければ（施設が消えた、キーがないなど）、近くの施設や町名で補う。本人が選んだ場所なので、Jev には問わない（滞在を渡さない）
            place?.placeId != null -> {
              app.placeNamer.nameOf(place.placeId!!)?.let { PlaceName(it, fromGoogle = true) }
                ?: app.placeNamer.name(stay.latitude, stay.longitude)
            }

            else -> {
              app.placeNamer.name(stay.latitude, stay.longitude, ImportedVisits.placeIdFor(stay, visits), stay)
            }
          }
        } ?: return@forEach
      _state.update {
        if (it.day.date != date) it else it.copy(day = it.day.copy(names = it.day.names + (entry.startMs to name)))
      }
    }
  }

  fun loadMonth(month: YearMonth) {
    _state.update { if (it.month.month == month) it else it.copy(month = MonthState(month)) }
    viewModelScope.launch {
      val range = Months.range(month, zone)
      val (days, noted) =
        withContext(Dispatchers.IO) {
          val steps = app.steps.read(range.first, range.last + 1, Duration.ofHours(1))
          val photos = app.photos.read(range.first, range.last + 1, withLocation = false)
          Months.summarize(month, zone, steps, photos) to app.repository.dayNoteDates(month.atDay(1), month.atEndOfMonth())
        }
      _state.update { if (it.month.month != month) it else it.copy(month = MonthState(month, days, noted)) }
    }
  }

  private fun loadPlaces() {
    viewModelScope.launch {
      val places = withContext(Dispatchers.IO) { app.repository.places() }
      _state.update { it.copy(places = places, placeNamesLoaded = false) }
      // 候補から選んだだけの場所は、名前を引いて一覧に出す
      val names =
        withContext(Dispatchers.IO) {
          places
            .filter { it.name.isBlank() && it.placeId != null }
            .mapNotNull { place -> app.placeNamer.nameOf(place.placeId!!)?.let { place.id to it } }
            .toMap()
        }
      _state.update { it.copy(placeNames = names, placeNamesLoaded = true) }
    }
  }

  /** 一言を書く。書いたら、いま見ている日を読み直す。 */
  fun saveNote(
    id: Long?,
    timeMs: Long,
    text: String,
  ) = write { app.repository.saveNote(id, timeMs, text) }

  fun saveDayNote(text: String) {
    val date = _state.value.day.date
    write { app.repository.saveDayNote(date, text) }
  }

  /**
   * 滞在の場所に名前を付ける。
   * [current] があって [separate] でなければ、その場所の名前を変える。そうでなければ、滞在の中心を新しい場所として登録する。
   * 候補から選んだだけなら [name] は空で、[placeId] を覚える（Places API の規約で、施設の名前は保存しない）。
   */
  fun namePlace(
    stay: Stay,
    current: KnownPlace?,
    name: String,
    placeId: String?,
    separate: Boolean,
  ) {
    val trimmed = name.trim()
    if (trimmed.isEmpty() && placeId == null) return
    write {
      if (current != null && !separate) {
        app.repository.updatePlace(current.copy(name = trimmed, placeId = placeId))
      } else {
        app.repository.addPlace(trimmed, stay.latitude, stay.longitude, placeId = placeId)
      }
    }
  }

  /** 場所の一覧で名前を変える。候補から選んだだけの場所で、引いた名前のままなら何も保存しない（Places API の規約）。 */
  fun renamePlace(
    place: KnownPlace,
    name: String,
  ) {
    val updated = PlaceEdits.rename(place, name, _state.value.placeNames[place.id]) ?: return
    write { app.repository.updatePlace(updated) }
  }

  fun deletePlace(place: KnownPlace) = write { app.repository.deletePlace(place.id) }

  /** 滞在の近くの店や施設を、名前を選ぶ候補として読む。シートを開いたときだけ問い合わせる。 */
  fun loadCandidates(stay: Stay) {
    // 並べる前の一覧を約 20m 四方で覚え、開くたびに今の滞在の中心から並べ直す
    val key = PlaceNames.placeKey(stay.latitude, stay.longitude)
    candidateCache[key]?.let { cached ->
      _state.update { it.copy(candidates = CandidatesState(stay.startMs, list = PlaceCandidates.rank(stay.latitude, stay.longitude, cached))) }
      return
    }
    if (!app.places.available()) {
      _state.update { it.copy(candidates = CandidatesState(stay.startMs)) }
      return
    }
    _state.update { it.copy(candidates = CandidatesState(stay.startMs, loading = true)) }
    viewModelScope.launch {
      val found = withContext(Dispatchers.IO) { app.placeNamer.candidates(stay.latitude, stay.longitude) }
      if (found != null) candidateCache[key] = found
      val ranked = found?.let { PlaceCandidates.rank(stay.latitude, stay.longitude, it) }
      _state.update {
        if (it.candidates.stayStartMs != stay.startMs) {
          it
        } else {
          it.copy(candidates = CandidatesState(stay.startMs, list = ranked.orEmpty(), failed = ranked == null))
        }
      }
    }
  }

  /** Google マップのタイムラインを書き出したファイルを取り込む。終わったら、見ている日と月を読み直す。 */
  fun importTimeline(uri: Uri) {
    if (_state.value.importing.running) return
    _state.update { it.copy(importing = ImportState(running = true)) }
    viewModelScope.launch {
      val message =
        try {
          val result =
            withContext(Dispatchers.IO) {
              val stream = app.contentResolver.openInputStream(uri) ?: error("ファイルを開けない")
              stream.use { input ->
                app.importer.import(input) { count ->
                  _state.update { it.copy(importing = it.importing.copy(segments = count)) }
                }
              }
            }
          importMessage(result)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w(TAG, "タイムラインを取り込めなかった", e)
          "取り込めませんでした。Google マップのタイムラインから書き出した JSON か確かめてください。前に取り込んだ分はそのまま残っています。"
        }
      _state.update { it.copy(importing = ImportState(message = message)) }
      loadDay(_state.value.day.date)
      loadMonth(_state.value.month.month)
      loadPlaces()
    }
  }

  private fun importMessage(result: ImportResult): String {
    if (result.fromMs == null || result.toMs == null) return "取り込める記録がありませんでした。"
    val from = DayClock.dateOf(result.fromMs, zone)
    val to = DayClock.dateOf(result.toMs, zone)
    val range = "${from.year}年${Format.date(from)}から${to.year}年${Format.date(to)}まで"
    val places = if (result.addedPlaces.isEmpty()) "" else "「${result.addedPlaces.joinToString("」「")}」を場所に足しました。"
    return "${range}の記録を取り込みました。$places"
  }

  private fun write(block: () -> Unit) {
    viewModelScope.launch {
      withContext(Dispatchers.IO) { block() }
      loadDay(_state.value.day.date)
      loadMonth(_state.value.month.month)
      loadPlaces()
    }
  }

  private suspend fun readSetup(): Setup {
    fun has(permission: String) = ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
    return Setup(
      location = has(Manifest.permission.ACCESS_FINE_LOCATION),
      background = has(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
      notifications = has(Manifest.permission.POST_NOTIFICATIONS),
      activity = has(Manifest.permission.ACTIVITY_RECOGNITION),
      photos = app.photos.fullAccess(),
      photosPartial = app.photos.granted() && !app.photos.fullAccess(),
      stepsAvailable = app.steps.available(),
      steps = app.steps.grantedAll(),
      calendar = app.calendar.granted(),
    )
  }
}

private const val TAG = "MainViewModel"
