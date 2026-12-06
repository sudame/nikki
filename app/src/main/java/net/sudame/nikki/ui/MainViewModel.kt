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
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.DayInput
import net.sudame.nikki.core.DaySummary
import net.sudame.nikki.core.DayTimeline
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.ImportedVisits
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.Months
import net.sudame.nikki.core.PlaceCandidates
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.core.RankedCandidate
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.StayEntry
import net.sudame.nikki.core.Timeline
import net.sudame.nikki.nikki
import net.sudame.nikki.sources.ImportResult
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
) {
  /** 記録そのものに要る許可。欠けていたら「きょう」の画面で知らせる。ほかの許可は設定の画面で扱う。 */
  val essential: Boolean get() = location && background && notifications
}

data class DayState(
  val date: LocalDate,
  val timeline: DayTimeline? = null,
  /** 名前付きの場所に当たらなかった滞在の地名。滞在の始まりの時刻で引く。 */
  val geocoded: Map<Long, String> = emptyMap(),
  val dayNote: String = "",
  /** 1 日の一言を読み終えたか。読み終わる前に開くと、空の欄で上書きしてしまう。 */
  val dayNoteLoaded: Boolean = false,
)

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
  val setup: Setup = Setup(),
  val importing: ImportState = ImportState(),
  val candidates: CandidatesState = CandidatesState(),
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

  /** シートで出した候補。同じ場所でシートを開き直したときに、問い合わせ直さない。 */
  private val candidateCache = mutableMapOf<String, List<RankedCandidate>>()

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
            return@launch
          }
        _state.update { it.copy(day = it.day.copy(timeline = timeline)) }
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
      )
    return Timeline.build(date, zone, input)
  }

  private suspend fun nameStays(
    date: LocalDate,
    timeline: DayTimeline,
  ) {
    // 取り込んだ日なら、Google の滞在の場所 ID から施設の名前を引ける
    val visits = withContext(Dispatchers.IO) { app.repository.importedVisits(timeline.startMs, timeline.endMs) }
    timeline.entries.filterIsInstance<StayEntry>().filter { it.place == null }.forEach { entry ->
      val stay = entry.segment
      val placeId = ImportedVisits.placeIdFor(stay, visits)
      val name = withContext(Dispatchers.IO) { app.placeNamer.name(stay.latitude, stay.longitude, placeId) } ?: return@forEach
      _state.update {
        if (it.day.date != date) it else it.copy(day = it.day.copy(geocoded = it.day.geocoded + (entry.startMs to name)))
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
      _state.update { it.copy(places = places) }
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

  /** 滞在の場所に名前を付ける。すでに名前のある場所なら名前を変える。 */
  fun namePlace(
    stay: Stay,
    current: KnownPlace?,
    name: String,
  ) {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    write {
      if (current != null) {
        app.repository.updatePlace(current.copy(name = trimmed))
      } else {
        app.repository.addPlace(trimmed, stay.latitude, stay.longitude)
      }
    }
  }

  fun renamePlace(
    place: KnownPlace,
    name: String,
  ) {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    write { app.repository.updatePlace(place.copy(name = trimmed)) }
  }

  fun deletePlace(place: KnownPlace) = write { app.repository.deletePlace(place.id) }

  /** 滞在の近くの店や施設を、名前を選ぶ候補として読む。シートを開いたときだけ問い合わせる。 */
  fun loadCandidates(stay: Stay) {
    val key = PlaceNames.cacheKey(stay.latitude, stay.longitude)
    candidateCache[key]?.let { cached ->
      _state.update { it.copy(candidates = CandidatesState(stay.startMs, list = cached)) }
      return
    }
    if (!app.places.available()) {
      _state.update { it.copy(candidates = CandidatesState(stay.startMs)) }
      return
    }
    _state.update { it.copy(candidates = CandidatesState(stay.startMs, loading = true)) }
    viewModelScope.launch {
      val found = withContext(Dispatchers.IO) { app.placeNamer.candidates(stay.latitude, stay.longitude) }
      val ranked = found?.let { PlaceCandidates.rank(stay.latitude, stay.longitude, it) }
      if (ranked != null) candidateCache[key] = ranked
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
    )
  }
}

private const val TAG = "MainViewModel"
