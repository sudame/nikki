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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.sudame.nikki.core.AutoPlace
import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.core.CalendarSelection
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.DayInput
import net.sudame.nikki.core.DayStay
import net.sudame.nikki.core.DaySummary
import net.sudame.nikki.core.DayTimeline
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.Exercise
import net.sudame.nikki.core.Exercises
import net.sudame.nikki.core.FirstVisit
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.ImportedVisit
import net.sudame.nikki.core.ImportedVisits
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.Months
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceCandidates
import net.sudame.nikki.core.PlaceEdits
import net.sudame.nikki.core.PlaceNames
import net.sudame.nikki.core.PlaceVisit
import net.sudame.nikki.core.PlaceVisits
import net.sudame.nikki.core.RainMark
import net.sudame.nikki.core.RainMarks
import net.sudame.nikki.core.RankedCandidate
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.Sleep
import net.sudame.nikki.core.SleepMark
import net.sudame.nikki.core.StartTrigger
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.StayDetector
import net.sudame.nikki.core.SunMark
import net.sudame.nikki.core.SunMarks
import net.sudame.nikki.core.Timeline
import net.sudame.nikki.core.Trace
import net.sudame.nikki.core.Weathers
import net.sudame.nikki.core.YearsAgo
import net.sudame.nikki.core.YearsAgoGlance
import net.sudame.nikki.nikki
import net.sudame.nikki.sources.DeviceCalendar
import net.sudame.nikki.sources.ImportResult
import net.sudame.nikki.sources.PlaceName
import net.sudame.nikki.tracking.SleepWatcher
import net.sudame.nikki.tracking.Tracker
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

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
  val sleep: Boolean = false,
  val exercise: Boolean = false,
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
  /** 見出しに出す天気。いちばん長くいた滞在の地点のもの。引けなければ null。 */
  val weather: DayWeather? = null,
  /** 見出しの天気を引いている途中か。引き終えるまで（引けなかったときも含む）は、見出しの高さを前に読み終えた日のまま保つ。 */
  val weatherLoading: Boolean = false,
  /** 予定を読んでいる途中か。見出しの下にも予定を並べるので、読み終えるまでは見出しの高さを前の日のまま保つ。 */
  val eventsLoading: Boolean = false,
  /** 窓の中の日の出と日の入り。その時刻にいた地点で求める。タイムラインに細い行で並べる。 */
  val sun: List<SunMark> = emptyList(),
  /** 窓の中の雨の降り始めとやみ。その時刻にいた地点の毎時の天気から求める。タイムラインに細い行で並べる。 */
  val rain: List<RainMark> = emptyList(),
  /** その日の就寝と起床の点。タイムラインに細い行で並べる。 */
  val sleep: List<SleepMark> = emptyList(),
  /** はじめて来た場所の滞在。滞在の始まりの時刻で引く。 */
  val firstVisits: Set<Long> = emptySet(),
  /** 1 年前・2 年前…の同じ日のふり返り。新しい順。 */
  val yearsAgo: List<YearsAgoGlance> = emptyList(),
  /** [yearsAgo] の滞在に自動で付けた名前。滞在の始まりの時刻で引く。 */
  val yearsAgoNames: Map<Long, PlaceName> = emptyMap(),
  /** 名前を引き終えたふり返り。引き終えるまでは、名前の代わりに控えめな「…」を出す。取り込みで組み直したふり返りは別のものとして扱う。 */
  val yearsAgoNamed: Set<YearsAgoGlance> = emptySet(),
  /** 端末のカレンダーの予定。保存せず、開くたびに読む。 */
  val events: DayEvents = DayEvents(),
  /** その日にかかる Health Connect の運動。時刻の重なる行に添える。保存せず、開くたびに読む。 */
  val exercises: List<Exercise> = emptyList(),
  /** 「ほか n 件」を開いた予定の並び。滞在の始まりの時刻か [HEADER_EVENTS] で持つ。別の日を開くと畳む。 */
  val openEvents: Set<Long> = emptySet(),
  /** タイムラインを組み立てられなかった。前に見ていた日を薄く残すのをやめる。 */
  val failed: Boolean = false,
)

/** 見出しに出すものをこれから読む日。 */
fun loadingDay(date: LocalDate): DayState = DayState(date, weatherLoading = true, eventsLoading = true)

/** 見出し（まとめ・天気・見出しの下の予定）を読み終えていないか。読み終えるまでは、見出しの高さを前の日のまま保つ。 */
val DayState.headerLoading: Boolean get() = timeline == null || weatherLoading || eventsLoading

/** 予定の並び [key]（滞在の始まりの時刻か [HEADER_EVENTS]）の「ほか n 件」を開け閉めした状態。 */
fun DayState.withEventsToggled(key: Long): DayState = copy(openEvents = if (key in openEvents) openEvents - key else openEvents + key)

/** [DayState.openEvents] で、日の見出しの下の予定を表す値。 */
const val HEADER_EVENTS = Long.MIN_VALUE

data class MonthState(
  val month: YearMonth,
  val days: Map<LocalDate, DaySummary> = emptyMap(),
  val notedDays: Set<LocalDate> = emptySet(),
)

/**
 * 場所を訪れた日の一覧。[placeId] の場所の [month] の分を出す。
 * [nowMs] は読んだときの時刻、[lastPointMs] は読んだ点のうち最後の点の時刻。いま続いている滞在の出た時刻を出さないのに使う。
 */
data class VisitsState(
  val placeId: Long,
  val month: YearMonth,
  val visits: List<PlaceVisit> = emptyList(),
  val loading: Boolean = true,
  val nowMs: Long = 0,
  val lastPointMs: Long? = null,
  /** 読み込みに失敗した。0 日と区別して、失敗したことを出す。 */
  val failed: Boolean = false,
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
  val placeNames: Map<Long, ShownOnly> = emptyMap(),
  /** [placeNames] を引き終えたか。引いている間は「読み込んでいます」と出す。 */
  val placeNamesLoaded: Boolean = false,
  val setup: Setup = Setup(),
  val importing: ImportState = ImportState(),
  val candidates: CandidatesState = CandidatesState(),
  /** 端末の表示中のカレンダー。設定の画面で、予定を出すものを選ぶ。 */
  val calendars: List<DeviceCalendar> = emptyList(),
  /** 予定を出すカレンダーとして選んだ鍵（[DeviceCalendar.key]）。null ならすべて出す。 */
  val chosenCalendars: Set<String>? = null,
  /** 開いている、場所を訪れた日の一覧。開いていなければ null。タブを移っても残し、戻ったときに同じ月を出す。 */
  val visits: VisitsState? = null,
)

/** [clock] はいまの時刻。テストでは 4 時の区切りをまたぐために差し替える。 */
class MainViewModel(
  application: Application,
  private val clock: () -> Long,
) : AndroidViewModel(application) {
  constructor(application: Application) : this(application, System::currentTimeMillis)

  private val app = application.nikki
  private val zone: ZoneId = ZoneId.systemDefault()
  private val today = DayClock.dateOf(clock(), zone)
  private val _state = MutableStateFlow(UiState(zone, today, loadingDay(today), MonthState(YearMonth.from(today))))
  val state: StateFlow<UiState> = _state
  private var dayJob: Job? = null
  private var visitsJob: Job? = null

  /** 日を移る前に見ていた日。戻るボタンで新しい順に戻る。きょうに着いたら空にする。 */
  private val history = ArrayDeque<LocalDate>()

  /** 予定を出すカレンダーの選択。チェックを変えたら保存する。 */
  private val selection = CalendarSelection { app.calendarChoices.save(it) }

  /** シートで出した候補。同じ場所でシートを開き直したときに、問い合わせ直さない。 */
  private val candidateCache = mutableMapOf<String, List<PlaceCandidate>>()

  /**
   * はじめて来た場所かを確かめた結果。過去の点は記録を続けても増えないので、アプリを開いている間は覚える。取り込むと消す。
   * 日を行き来するたびに過去の点を読み直さないためである。
   */
  private val firstVisitCache = ConcurrentHashMap<FirstVisit.Probe, Boolean>()

  /** 1 年前の今日のふり返り。日付と写真を読める範囲で引く。許可が変われば別の鍵になる。取り込みや場所の編集で消す。 */
  private val yearsAgoCache = ConcurrentHashMap<YearsAgoKey, List<YearsAgoGlance>>()

  /** 記録のいちばん古い点の時刻。取り込むと変わるので、そのときに消す。 */
  @Volatile private var firstPointMs: Long? = null

  /**
   * 覚えを消すたびに 1 つ進める。読み始めたときと違っていたら、読んだ結果を覚えない。
   * 取り込みの途中に読み始めた古い結果を、消したあとの覚えに書き戻さないためである。
   */
  @Volatile private var generation = 0
  private val cacheLock = Any()

  /** 滞在の名前を引くのは 1 つずつ。 */
  private val naming = Mutex()

  /** 名前を引いている 1 年前の今日。見ている日と、ふり返りの組で持つ。別の日へ移ったら止める。 */
  private val yearsAgoJobs = NamingJobs<Pair<LocalDate, YearsAgoGlance>, Job>()

  /**
   * 1 年前の滞在に引いた名前。引けなかったこと（null）も 5 分だけ覚える。
   * 失敗した滞在まで、行を画面に出し入れするたびに Places API や Jev へ問い直さないためである。
   */
  private val yearsAgoNameMemo = TimedMemo<DayStay, PlaceName>(YEARS_AGO_NAME_TTL_MS, System::currentTimeMillis)

  /**
   * 名前を引き終えた滞在。日付・滞在の始まりの時刻・引いたときに続いていたかで持つ。場所を書き換えたり取り込んだりしたら消す。
   * 定期の読み直し（[reloadToday]）では、まだ名前の済んでいない滞在だけを引く。Places API や Jev へ 5 分おきに問い直さないためである。
   * 続いている滞在には仮の名前しか付かないので、終わったら別の鍵になり、1 回だけ引き直す。
   */
  private val namingDone = StayNaming()

  /** 一度読んだ日。戻ってきたらすぐ出し、そのあと裏で読み直して差し替える。 */
  private val dayCache = DayCache(MAX_CACHED_DAYS)

  /**
   * 覚えた日を忘れたときに見ていた日。組み直したタイムラインが届くまでは、この日を覚えに入れない。
   * 画面にはまだ書き換える前の中身が出ていて、それを覚えに戻さないためである。
   */
  private var rebuilding: LocalDate? = null

  /**
   * 1 年前の名前引きを、その日の睡眠と予定を読み終えるまで待たせる。読み終えた日を持つ。
   * 覚えた日はふり返りの行もすぐ出るので、素通りしただけの日に Places API へ問い合わせないためである。
   */
  private var yearsAgoReady: LocalDate? = null

  /** [yearsAgoReady] になるまで待たせている、1 年前の名前引き。 */
  private val yearsAgoWaiting = mutableListOf<YearsAgoGlance>()

  /** 覚えた日をすべて忘れる。いま見ている日は、組み直すまで覚えに入れない。 */
  private fun forgetDays() {
    dayCache.clear()
    rebuilding = _state.value.day.date
  }

  /** 一言などを書くシートを開いているか。開いている間は、4 時を過ぎてもきょうへ移らない（[advanceToday]）。 */
  private var editing = false

  /**
   * シートを開いた・閉じた。開いている間に 4 時を過ぎたら、閉じたときに新しいきょうへ移る。
   * 打っている途中で日が変わって、打った文が消えたり、別の日に保存したりしないためである。
   */
  fun setEditing(editing: Boolean) {
    this.editing = editing
    if (!editing) advanceToday()
  }

  /**
   * きょうの日付をいまの時刻に合わせる。4 時を過ぎていて前のきょうを開いていたら、新しいきょうへ移って true を返す。
   * 過去の日を開いていたら、きょうの日付だけを進め、開いている日はそのままにする。シートを開いている間は何もしない。
   */
  private fun advanceToday(): Boolean {
    val state = _state.value
    if (!syncToday()) return false
    if (state.day.date != state.today) return false
    history.clear()
    loadDay(_state.value.today)
    return true
  }

  /**
   * きょうの日付だけをいまの時刻に合わせ、進めたら true を返す。開いている日は変えない。シートを開いている間は何もしない。
   * 過去の日やほかのタブを見たまま 4 時を過ぎると、定期の読み直しが回らないので、日を選ぶ前にも合わせる。
   */
  private fun syncToday(): Boolean {
    if (editing) return false
    val now = DayClock.dateOf(clock(), zone)
    if (now == _state.value.today) return false
    _state.update { it.copy(today = now) }
    return true
  }

  /** 画面に戻るたびに呼ぶ。許可の状態と、いま見ている日と月を読み直す。4 時を過ぎていたら、新しいきょうへ移る。 */
  fun refresh() {
    // 画面にいるうちに始める。Health Connect の応答を待つと、その間に裏へ回ることがある
    Tracker.start(app, StartTrigger.APP_OPENED)
    SleepWatcher.register(app)
    viewModelScope.launch {
      val setup = readSetup()
      _state.update { it.copy(setup = setup) }
    }
    if (!advanceToday()) loadDay(_state.value.day.date)
    loadMonth(_state.value.month.month)
    loadPlaces()
    loadCalendars()
    reloadVisits()
  }

  /**
   * 「きょう」のタブできょうを開いている間に、ときどき呼ぶ。きょうを読み直して、新しい点を「〜いま」に入れる。
   * 読み直さないと、いまも続いている滞在が最後に読んだ点のまま古くなり、「いまここ」が消えてしまう。
   * 4 時を過ぎていたら、新しいきょうへ移る（[advanceToday]）。新しい日なので、名前もすべて引く。
   * きょうのままなら、まだ名前の済んでいない滞在にだけ名前を付ける（[namingDone]）。
   */
  fun reloadToday() {
    if (advanceToday()) return
    val state = _state.value
    if (state.day.date == state.today) loadDay(state.today, periodic = true)
  }

  private fun loadCalendars() {
    val token = selection.startLoad()
    viewModelScope.launch {
      // 設定には表示中のものだけを並べ、選んだものが端末にあるかは非表示のものも含めて見る
      val (calendars, all, stored) =
        withContext(Dispatchers.IO) {
          Triple(app.calendar.calendars(), app.calendar.calendars(visibleOnly = false), app.calendarChoices.chosen())
        }
      val chosen = selection.loaded(token, calendars.map { it.key }, stored, existing = all.map { it.key }, ids = all.associate { it.id to it.key })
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
    // ほかの日に覚えた予定も、選び直したカレンダーと合わなくなる
    forgetDays()
    loadDay(_state.value.day.date)
  }

  /** 予定の並び [key]（滞在の始まりの時刻か [HEADER_EVENTS]）の「ほか n 件」を開け閉めする。 */
  fun toggleEvents(key: Long) {
    _state.update { it.copy(day = it.day.withEventsToggled(key)) }
  }

  fun selectDate(date: LocalDate) {
    // 選んだ日を開くので、前のきょうを見ていても新しいきょうへは移らない。きょうの日付だけを合わせ、新しいきょうを未来の日として弾かない
    syncToday()
    val state = _state.value
    if (date.isAfter(state.today)) return
    if (date != state.day.date) {
      history.addLast(state.day.date)
      if (history.size > MAX_HISTORY) history.removeFirst()
    }
    if (date == state.today) history.clear()
    loadDay(date)
  }

  /** 「きょう」のタブを押した。ほかの日を開いていても、きょうへ戻す。 */
  fun showToday() {
    if (advanceToday()) return
    val state = _state.value
    if (state.day.date != state.today) selectDate(state.today)
  }

  /**
   * 戻るボタン。直前に見ていた日へ戻る。履歴がなければきょうへ戻る。
   * きょうを開いているときは何もせず false を返す（画面はアプリを閉じる）。
   */
  fun back(): Boolean {
    val state = _state.value
    if (state.day.date == state.today) return false
    val previous = history.removeLastOrNull() ?: state.today
    if (previous == state.today) history.clear()
    loadDay(previous)
    return true
  }

  /**
   * [date] を読む。[periodic] は定期の読み直しで、まだ名前の済んでいない滞在にだけ名前を付ける。
   * 一度読んだ日なら、覚えた中身をすぐ出し、読み直した分で差し替える（[dayCache]）。
   */
  fun loadDay(
    date: LocalDate,
    periodic: Boolean = false,
  ) {
    dayJob?.cancel()
    // 別の日へ移ったら、前の日の 1 年前の名前引きを止める。止めないと、見ている日の名前がその後ろで待たされる
    if (_state.value.day.date != date) {
      yearsAgoJobs.clear().forEach { it.cancel() }
      yearsAgoReady = null
      yearsAgoWaiting.clear()
    }
    _state.update { if (it.day.date == date) it else it.copy(day = dayCache[date] ?: loadingDay(date)) }
    dayJob =
      viewModelScope.launch {
        // 1 日の一言は端末の DB だけから読むので、時間のかかるタイムラインより先に出す
        val dayNote = withContext(Dispatchers.IO) { app.repository.dayNote(date) }
        // 一言やタイムラインを書き換えた直後に読み直すときは、まだ前の中身が出ている。組み直すまでは覚えない
        updateDay(date, keep = false) { it.copy(dayNote = dayNote, dayNoteLoaded = true) }
        // 日の出と日の入りも、タイムラインと一緒に IO で求める。メインスレッドで計算しない
        val (timeline, sun) =
          try {
            withContext(Dispatchers.IO) {
              val built = buildDay(date)
              built to SunMarks.of(date, zone, built.traces.map { it.trace }, nowMs = clock())
            }
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "タイムラインを組み立てられなかった", e)
            // 前に読んだ予定や運動を残すと、消したものが出続ける
            updateDay(date, keep = false) {
              it.copy(events = DayEvents(), exercises = emptyList(), weatherLoading = false, eventsLoading = false, failed = true)
            }
            return@launch
          }
        val stays = timeline.stays.map { it.trace }
        val traces = timeline.traces.map { it.trace }
        if (rebuilding == date) rebuilding = null
        updateDay(date) {
          it.copy(timeline = timeline, sun = sun, failed = false, weatherLoading = it.weatherLoading && Weathers.spots(stays).isNotEmpty())
        }
        // 天気の問い合わせを、予定を読んだり名前を引いたりするのと並べて走らせる。どれかが遅くても、ほかを待たせない
        launch { loadWeather(date, stays, traces) }
        val sleep = withContext(Dispatchers.IO) { readSleep(date) }
        updateDay(date) { it.copy(sleep = sleep) }
        val events = withContext(Dispatchers.IO) { readEvents(date, timeline) }
        updateDay(date) { it.copy(events = events, eventsLoading = false) }
        val exercises = withContext(Dispatchers.IO) { readExercises(date, timeline) }
        updateDay(date) { it.copy(exercises = exercises) }
        yearsAgoReady = date
        yearsAgoWaiting.toList().also { yearsAgoWaiting.clear() }.forEach(::nameYearsAgo)
        // 見ている日の名前を、はじめての判定やふり返りを待たずに引き始める。
        // 判定やふり返りが失敗しても、印やふり返りを出さないだけにし、タイムラインはそのまま出す
        launch {
          extra("はじめて来た場所を確かめられなかった") { markFirstVisits(date, timeline) }
          extra("1 年前の今日を組み立てられなかった") { loadYearsAgo(date) }
        }
        // 名前引きは、睡眠と予定を読み終えてから始める。「‹」を続けて押して素通りした日には、Places API へ問い合わせないためである
        nameStays(date, timeline, periodic)
      }
  }

  /**
   * いま見ている日が [date] のときだけ、その中身を [block] で変える。[keep] なら、変えた中身を覚える（[dayCache]）。
   * 日を移ったあとに届いた前の日の結果を、新しい日の画面に入れないためである。
   */
  private fun updateDay(
    date: LocalDate,
    keep: Boolean = true,
    block: (DayState) -> DayState,
  ) {
    val updated = _state.updateAndGet { if (it.day.date != date) it else it.copy(day = block(it.day)) }
    if (keep && updated.day.date == date && rebuilding != date) dayCache.put(updated.day)
  }

  private suspend fun extra(
    message: String,
    block: suspend () -> Unit,
  ) {
    try {
      block()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, message, e)
    }
  }

  private fun firstPointTime(gen: Int): Long? = firstPointMs ?: app.repository.firstPointTime().also { keep(gen) { firstPointMs = it } }

  /** 過去の点から確かめた覚えを忘れる。取り込んだあとと、場所を編集したあと（ふり返りだけ）に呼ぶ。 */
  private fun forgetPast(points: Boolean) =
    synchronized(cacheLock) {
      generation++
      yearsAgoCache.clear()
      yearsAgoNameMemo.clear()
      if (points) {
        firstVisitCache.clear()
        firstPointMs = null
      }
    }

  /** 読み始めてから覚えを消していなければ、[block] で覚える。 */
  private fun keep(
    gen: Int,
    block: () -> Unit,
  ) = synchronized(cacheLock) { if (gen == generation) block() }

  /** はじめて来た場所の滞在に印を付ける。判定は `FirstVisit`、点を読むのは場所の索引で近くだけ。 */
  private suspend fun markFirstVisits(
    date: LocalDate,
    timeline: DayTimeline,
  ) {
    val firsts =
      withContext(Dispatchers.IO) {
        val gen = generation
        val firstMs = firstPointTime(gen)
        timeline.stays
          .filter { stay ->
            val probe = FirstVisit.probe(stay.trace, stay.place, firstMs, timeline.startMs) ?: return@filter false
            firstVisitCache[probe] ?: (!app.repository.visitedBefore(probe)).also { keep(gen) { firstVisitCache[probe] = it } }
          }.map { it.startMs }
          .toSet()
      }
    updateDay(date) { it.copy(firstVisits = firsts) }
  }

  /** 1 年前・2 年前…の同じ日のふり返りを組み立てる。名前はあとで引く。 */
  private suspend fun loadYearsAgo(date: LocalDate): List<YearsAgoGlance> {
    val glances =
      withContext(Dispatchers.IO) {
        val allPhotos = app.photos.fullAccess()
        val key = YearsAgoKey(date, app.photos.granted(), allPhotos)
        yearsAgoCache[key] ?: run {
          val gen = generation
          YearsAgo
            .dates(date, firstPointTime(gen), zone)
            .mapNotNull { (years, past) -> YearsAgo.glance(years, buildPastDay(past)) }
            .also { glances ->
              // 選んだ写真だけを許可しているときは、選び直しで写真が増えても鍵が変わらないので覚えない
              if (allPhotos || !key.photos) keep(gen) { yearsAgoCache[key] = glances }
            }
        }
      }
    updateDay(date) { it.copy(yearsAgo = glances) }
    return glances
  }

  /**
   * ふり返りに使うだけの、過去の日のタイムライン。歩数と一言は使わないので読まない。写真の位置も読まない。
   * 動きの知らせと路線網は、取り込んだ日の乗り換えの駅での短い滞在を、その日の画面と同じく前後の移動とまとめるために読む。
   * 知らせは、その日の画面と同じ範囲で読む。手段を分ける前の取り込みかどうかを、読んだ知らせ全体で見分けるためである。
   */
  private fun buildPastDay(date: LocalDate): DayTimeline {
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    val margin = 12 * 3_600_000L
    val input =
      DayInput(
        points = app.repository.points(start - margin, end + margin),
        steps = emptyList(),
        photos = app.photos.read(start, end, withLocation = false),
        notes = emptyList(),
        places = app.repository.places(),
        activities = Timeline.readRange(date, zone).let { (from, to) -> app.repository.activities(from, to) },
        railways = app.railways,
      )
    return Timeline.build(date, zone, input)
  }

  /**
   * 1 年前の今日の滞在に名前を付ける。その行が画面に出たときだけ呼ぶ。
   * 画面に出ないふり返りのために、Places API や Jev へ問い合わせないためである。
   */
  fun nameYearsAgo(glance: YearsAgoGlance) {
    val date = _state.value.day.date
    // 取り込みなどでふり返りが組み直されたら、別の鍵として引き直す
    val key = date to glance
    if (date != _state.value.day.date) return
    if (yearsAgoReady != date) {
      if (glance !in yearsAgoWaiting) yearsAgoWaiting += glance
      return
    }
    val job =
      viewModelScope.launch(start = CoroutineStart.LAZY) {
        try {
          val visits =
            withContext(Dispatchers.IO) {
              app.repository.importedVisits(DayClock.startOf(glance.date, zone), DayClock.endOf(glance.date, zone))
            }
          for (stay in glance.stays) {
            val hit = yearsAgoNameMemo.get(stay)
            val name = (if (hit != null) hit.value else yearsAgoName(stay, visits)) ?: continue
            updateDay(date) { it.copy(yearsAgoNames = it.yearsAgoNames + (stay.startMs to name)) }
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w(TAG, "1 年前の今日の名前を引けなかった", e)
        } finally {
          // 今の仕事が引き終えたときだけ、名前の引けなかった滞在の「…」を消す。
          // 取り消した古い仕事が、戻ってきた同じ日の新しい画面に印を付けないためである
          if (yearsAgoJobs.finish(key, coroutineContext.job)) {
            updateDay(date) { it.copy(yearsAgoNamed = it.yearsAgoNamed + glance) }
          }
        }
      }
    if (yearsAgoJobs.start(key, job)) job.start() else job.cancel()
  }

  private suspend fun yearsAgoName(
    stay: DayStay,
    visits: List<ImportedVisit>,
  ): PlaceName? = withContext(Dispatchers.IO) { autoName(stay, visits) }.also { yearsAgoNameMemo.put(stay, it) }

  private suspend fun buildDay(date: LocalDate): DayTimeline {
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    // 日をまたぐ滞在を切れ目なく判定し、通しの長さを出すため、前後の日の点も読む
    val (from, to) = Timeline.readRange(date, zone)
    val input =
      DayInput(
        points = app.repository.points(from, to),
        steps = app.steps.read(start, end),
        photos = app.photos.read(start, end),
        notes = app.repository.notes(start, end),
        places = app.repository.places(),
        activities = app.repository.activities(from, to),
        railways = app.railways,
      )
    return Timeline.build(date, zone, input, nowMs = clock())
  }

  /** その日の就寝と起床。眠りを日の境目で切らずにまとめるため、前後の日の記録も読む。 */
  private suspend fun readSleep(date: LocalDate): List<SleepMark> {
    val start = DayClock.startOf(date, zone)
    val end = DayClock.endOf(date, zone)
    val health = app.sleep.read(start - Sleep.MARGIN_MS, end + Sleep.MARGIN_MS)
    val device = app.repository.sleepSegments(start - Sleep.MARGIN_MS, end + Sleep.MARGIN_MS)
    return Sleep.marks(health, device, start, end)
  }

  /**
   * その日にかかる Health Connect の運動。読めなければ何も出さない（`ExerciseSource` が空を返す）。
   * Health Connect が運動を重なりで返すか、範囲に収まるものだけを返すかに左右されないよう、前後の日の分も読んでから日の窓で絞る。
   */
  private suspend fun readExercises(
    date: LocalDate,
    timeline: DayTimeline,
  ): List<Exercise> {
    val exercises = app.exercise.read(timeline.startMs - EXERCISE_MARGIN_MS, timeline.endMs + EXERCISE_MARGIN_MS)
    return Exercises.forDay(date, zone, exercises)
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
      CalendarEvents.arrange(date, zone, events, timeline.traces)
    } catch (e: Exception) {
      Log.w(TAG, "カレンダーの予定を読めなかった", e)
      DayEvents()
    }
  }

  private suspend fun nameStays(
    date: LocalDate,
    timeline: DayTimeline,
    periodic: Boolean,
  ) {
    // 定期の読み直しでは、まだ名前の済んでいない滞在だけに名前を付ける。
    // 新しく始まった滞在、続いていて終わった滞在、名前を引く途中で取り消されたり日を移ったりして名前の入っていない滞在である
    val nowMs = clock()
    val keys = timeline.stays.associateWith { NamingKey(date, it.startMs, AutoPlace.isOngoing(it.endMs, nowMs)) }
    val stays =
      if (periodic) {
        val shown = _state.value.day.let { if (it.date == date) it.names.keys else emptySet() }
        val pending = namingDone.pending(keys.values.toList(), shown).toSet()
        timeline.stays.filter { keys.getValue(it) in pending }
      } else {
        timeline.stays
      }
    if (stays.isEmpty()) return
    // 取り込んだ日なら、Google の滞在の場所 ID から施設の名前を引ける
    val visits = withContext(Dispatchers.IO) { app.repository.importedVisits(timeline.startMs, timeline.endMs) }
    stays.forEach { stay ->
      // 引き終えてから覚える。途中で取り消された滞在は、次の読み直しで引き直す
      val name = withContext(Dispatchers.IO) { autoName(stay, visits) }
      namingDone.finished(keys.getValue(stay), named = name != null)
      if (name == null) return@forEach
      updateDay(date) { it.copy(names = it.names + (stay.startMs to name)) }
    }
  }

  private suspend fun loadWeather(
    date: LocalDate,
    stays: List<Stay>,
    traces: List<Trace>,
  ) {
    val spots = Weathers.spots(stays)
    if (spots.isEmpty()) return
    val weathers =
      try {
        withContext(Dispatchers.IO) { app.weather.forDay(date, _state.value.today, zone, spots) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(TAG, "天気を引けなかった", e)
        updateDay(date) { it.copy(weatherLoading = false) }
        return
      }
    val rain = RainMarks.of(date, zone, traces, weathers, nowMs = clock())
    updateDay(date) { it.copy(weather = Weathers.dayOf(stays, weathers), rain = rain, weatherLoading = false) }
  }

  /**
   * 本人が付けた名前のない滞在に、自動で付ける名前。本人が付けた名前があれば null（画面は place.name を出す）。
   * 見ている日と 1 年前の今日から同時に呼ばれるので、1 つずつ順に引く。同じ場所の施設を並行して選ぶと、place_ref の保存が競合するためである。
   */
  private suspend fun autoName(
    day: DayStay,
    visits: List<ImportedVisit>,
  ): PlaceName? = naming.withLock { autoNameNow(day, visits) }

  private suspend fun autoNameNow(
    day: DayStay,
    visits: List<ImportedVisit>,
  ): PlaceName? {
    val stay = day.trace
    val place = day.place
    return when {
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
      // 開いていた場所を消したら、場所の一覧へ戻る
      _state.update { state ->
        val gone = state.visits != null && places.none { it.id == state.visits.placeId }
        state.copy(places = places, placeNamesLoaded = false, visits = if (gone) null else state.visits)
      }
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

  /** 場所を訪れた日の一覧を開く。最初はきょうの月を出す。 */
  fun openVisits(place: KnownPlace) {
    syncToday()
    loadVisits(place.id, YearMonth.from(_state.value.today))
  }

  /** 訪れた日の一覧で、ほかの月へ移る。 */
  fun visitsMonth(month: YearMonth) {
    val visits = _state.value.visits ?: return
    loadVisits(visits.placeId, month)
  }

  /** 訪れた日の一覧を閉じ、場所の一覧へ戻る。 */
  fun closeVisits() {
    visitsJob?.cancel()
    _state.update { it.copy(visits = null) }
  }

  /** 開いている訪れた日の一覧を読み直す。記録が増えたり、場所を直したりしたあとに呼ぶ。 */
  private fun reloadVisits() {
    val visits = _state.value.visits ?: return
    loadVisits(visits.placeId, visits.month, keep = true)
  }

  /**
   * [placeId] の場所を [month] に訪れた日を読む。点を読んで滞在を判定し直すので、IO で回す。
   * タイムラインを 1 日ずつ組み立てると重いので、月の点をまとめて滞在だけを判定する（`PlaceVisits`）。
   * [keep] なら、読み終えるまで前の一覧を出したままにする。同じ月を読み直すときに、一覧が一瞬消えないためである。
   */
  private fun loadVisits(
    placeId: Long,
    month: YearMonth,
    keep: Boolean = false,
  ) {
    visitsJob?.cancel()
    _state.update { state ->
      val shown = state.visits?.takeIf { keep && it.placeId == placeId && it.month == month }
      state.copy(visits = shown?.copy(loading = true) ?: VisitsState(placeId, month))
    }
    visitsJob =
      viewModelScope.launch {
        var failed = false
        val (visits, lastPointMs) =
          try {
            withContext(Dispatchers.IO) {
              val places = app.repository.places()
              val place = places.firstOrNull { it.id == placeId } ?: return@withContext emptyList<PlaceVisit>() to null
              val (from, to) = PlaceVisits.pointRange(month, zone)
              val points = app.repository.points(from, to)
              // 月を続けて移ったときに、捨てる月の滞在まで判定しない
              ensureActive()
              val stays = StayDetector.traces(points).filterIsInstance<Stay>()
              PlaceVisits.of(month, zone, place, places, stays) to points.lastOrNull()?.timeMs
            }
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "訪れた日を数えられなかった", e)
            failed = true
            emptyList<PlaceVisit>() to null
          }
        _state.update {
          val current = it.visits
          if (current == null || current.placeId != placeId || current.month != month) {
            it
          } else {
            it.copy(visits = VisitsState(placeId, month, visits, loading = false, nowMs = clock(), lastPointMs = lastPointMs, failed = failed))
          }
        }
      }
  }

  /** 一言を書く。[atMs] は指す時刻。書いたら、いま見ている日を読み直す。 */
  fun saveNote(
    id: Long?,
    atMs: Long,
    text: String,
  ) = write { app.repository.saveNote(id, atMs, text) }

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
      // 取り込むと過去の点が入れ替わるので、点から確かめた結果を忘れる
      forgetPast(points = true)
      forgetDays()
      namingDone.forget()
      _state.update { it.copy(importing = ImportState(message = message)) }
      loadDay(_state.value.day.date)
      loadMonth(_state.value.month.month)
      loadPlaces()
      reloadVisits()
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
      // 名前付きの場所が変わると、ふり返りの滞在の名前も変わる
      forgetPast(points = false)
      // 一言や場所の名前は、覚えたほかの日にも出ている
      forgetDays()
      // 滞在の名前も引き直す。消してから loadDay が前の読み直しを止めるまでに待ちを挟むと、止まる前の読み直しが古い場所で引いた結果を覚え直す
      namingDone.forget()
      loadDay(_state.value.day.date)
      loadMonth(_state.value.month.month)
      loadPlaces()
      reloadVisits()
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
      sleep = app.sleep.granted(),
      exercise = app.exercise.granted(),
      calendar = app.calendar.granted(),
    )
  }
}

private const val TAG = "MainViewModel"

/** 戻るボタンのために覚えておく日の数。 */
private const val MAX_HISTORY = 50

/** 前の日から続く運動と次の日へ続く運動を拾うため、日の窓の前後に広げて読む幅。 */
private const val EXERCISE_MARGIN_MS = 24 * 3_600_000L

/** 中身を覚えておく日の数。前後の数日を行き来する分だけ持つ。 */
private const val MAX_CACHED_DAYS = 7

/** 1 年前の滞在に引いた名前を覚える長さ。失敗した滞在を問い直すまでの間でもある。 */
private const val YEARS_AGO_NAME_TTL_MS = 5 * 60_000L

/** 1 年前の今日の覚えの鍵。写真を読める範囲が変わったら、組み立て直す。 */
private data class YearsAgoKey(
  val date: LocalDate,
  val photos: Boolean,
  val allPhotos: Boolean,
)
