package net.sudame.nikki.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sudame.nikki.NikkiApp
import net.sudame.nikki.core.CalendarEvent
import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.core.DayDigest
import net.sudame.nikki.core.DayDigests
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.DayGap
import net.sudame.nikki.core.DayMove
import net.sudame.nikki.core.DayStay
import net.sudame.nikki.core.DayTrace
import net.sudame.nikki.core.ExerciseLine
import net.sudame.nikki.core.Exercises
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.Holidays
import net.sudame.nikki.core.MoveMode
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.Photo
import net.sudame.nikki.core.PlacedExercise
import net.sudame.nikki.core.RailRoute
import net.sudame.nikki.core.TimeMark
import net.sudame.nikki.core.TimelineRows
import net.sudame.nikki.core.TraceRow
import net.sudame.nikki.core.Weathers
import net.sudame.nikki.core.YearsAgo
import net.sudame.nikki.core.YearsAgoGlance
import net.sudame.nikki.sources.PhotoSource
import net.sudame.nikki.sources.PlaceName
import java.time.LocalDate
import java.time.ZoneId

/** 最後の滞在がこの時間内に続いていれば「いま」とみなす。止まっている間の記録の間隔より少し長くする。 */
private const val NOW_WINDOW_MS = 20 * 60_000L

private const val MINUTE_MS = 60_000L

/** いまの時刻。テストでは決まった時刻に差し替える。 */
val LocalClock = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

/**
 * 画面に出す「いま」の時刻。[ticking] の間は分が変わるたびに進める。[key] が変わったら（日を読み直したときなど）読み直す。
 * 画面を開いたまま時間がたっても、「〜いま」の長さが止まらないようにするためである。
 */
@Composable
private fun rememberNow(
  ticking: Boolean,
  key: Any?,
): Long {
  val clock = LocalClock.current
  val now by produceState(clock(), ticking, key, clock) {
    value = clock()
    while (ticking) {
      delay(MINUTE_MS - Math.floorMod(value, MINUTE_MS))
      value = clock()
    }
  }
  return now
}

private val ROW_GAP = 12.dp

/** 日を移って読み終えるまで、前の日の中身を残す薄さ。 */
private const val STALE_ALPHA = 0.4f

private const val OPEN_METEO_URL = "https://open-meteo.com/"

data class TodayActions(
  val onPrev: () -> Unit,
  val onNext: () -> Unit,
  /** タイムラインの行を押した。滞在・移動・記録なしのシートを開く。 */
  val onRow: (TraceRow) -> Unit,
  val onDayNote: () -> Unit,
  /** 予定の並び（滞在の始まりの時刻か [HEADER_EVENTS]）の「ほか n 件」を開け閉めする。 */
  val onToggleEvents: (Long) -> Unit,
  /** 1 年前の今日から、その日へ移る。 */
  val onDate: (LocalDate) -> Unit,
  /** 1 年前の今日の行が画面に出た。名前を引き始める。 */
  val onYearsAgoShown: (YearsAgoGlance) -> Unit,
  val setup: SetupActions,
  /** 添えた一言を押した。その一言だけを書き換えるシートを開く。 */
  val onNote: (Note) -> Unit = {},
)

/** 添えた一言を押したときの動き。行の中の深いところで使うので、引数で渡さずにここから取る。 */
private val LocalOnNote = staticCompositionLocalOf<(Note) -> Unit> { {} }

/** 薄く残した前の日の中身か。写真を押しても開かない。 */
private val LocalInert = staticCompositionLocalOf { false }

@Composable
fun TodayScreen(
  state: UiState,
  actions: TodayActions,
) {
  val day = state.day
  // 日を移った直後は、新しい日を読み終えるまで、前に読み終えた日の中身を薄く残す。地図や一覧が消えて空の画面にならないようにする。
  // 見出しはすぐ新しい日にする。薄く残した中身は押しても何もしない（前の日のシートを新しい日の画面から開かない）
  val lastLoaded = remember { mutableStateOf<DayState?>(null) }
  // 天気まで読み終えた日。見出しの天気の行の場所を空けるかを、この日に合わせる
  val lastHeader = remember { mutableStateOf<DayState?>(null) }
  SideEffect {
    if (day.timeline != null) lastLoaded.value = day
    if (day.timeline != null && !day.weatherLoading) lastHeader.value = day
  }
  val stale = lastLoaded.value?.takeIf { day.timeline == null && !day.failed }
  val body = stale ?: day
  val fade = if (stale != null) Modifier.alpha(STALE_ALPHA) else Modifier
  val onRow: (TraceRow) -> Unit = if (stale != null) ({}) else actions.onRow
  val onToggleEvents: (Long) -> Unit = if (stale != null) ({}) else actions.onToggleEvents
  val timeline = body.timeline
  // どの足どりを行にするか、写真・一言・運動をどの行に添え、時刻の点（就寝と起床、日の出と日の入り、雨の降り始めとやみ）をどの行の上下に並べるかは、画面の側で決める
  val dayRows = timeline?.let { TimelineRows.of(it, body.sleep + body.sun + body.rain, body.exercises) }
  val rows = dayRows?.rows.orEmpty()
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()
  // 表示する日が替わったら、一覧を一番上へ戻す。前の日の中身を残すので、下まで送ったまま移ると見出しが画面の外のまま中身だけが替わる。
  // 最初に描いたときは戻さない。画面を回したときに戻したスクロールの位置を消さないためである
  val scrolledDate = remember { mutableStateOf(day.date) }
  LaunchedEffect(day.date) {
    if (scrolledDate.value != day.date) {
      scrolledDate.value = day.date
      listState.scrollToItem(0)
    }
  }
  val isToday = day.date == state.today
  val bodyIsToday = body.date == state.today
  val showSetup = isToday && !state.setup.essential
  // 時間の棒を押したときに飛ぶ先を数えるため、タイムラインより前に並ぶ行の数を持っておく
  val leading = 3 + (if (showSetup) 1 else 0)
  val now = rememberNow(ticking = bodyIsToday, key = timeline)
  // 見出しが一覧の外へ流れても（1 年前の行から日を移るときなど）、前に読み終えた見出しの高さを覚えておく
  val headerHeight = remember { mutableStateOf(0.dp) }
  val density = LocalDensity.current

  CompositionLocalProvider(LocalOnNote provides if (stale != null) ({}) else actions.onNote, LocalInert provides (stale != null)) {
    LazyColumn(
      state = listState,
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
      verticalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
      item(key = "header") {
        // 日を移った直後は、まとめも天気も予定もまだない。読み終えるまでは前に読み終えた見出しの高さを保ち、見出しが縮んでから伸びてちらつかないようにする
        Column(Modifier.keepHeight(day.headerLoading, headerHeight, density)) {
          DayHeader(day, isToday, lastHeader.value, actions.onPrev, actions.onNext)
          HeaderEvents(day.events, HEADER_EVENTS in day.openEvents, day.date, state.zone) { actions.onToggleEvents(HEADER_EVENTS) }
        }
      }
      item(key = "bars") {
        HourlyBars(timeline?.hourlySteps.orEmpty(), fade) { hour ->
          val t = timeline?.takeIf { stale == null } ?: return@HourlyBars
          val at = t.startMs + hour * 3_600_000L
          val index = rows.indexOfFirst { it.endMs > at }
          if (index >= 0) scope.launch { listState.animateScrollToItem(leading + index) }
        }
      }
      item(key = "map") { Box(fade) { DayMap(timeline) } }
      if (showSetup) item(key = "setup") { SetupCard(state.setup, actions.setup) }

      if (dayRows != null) {
        itemsIndexed(rows, key = { _, it -> "${it.trace::class.simpleName}-${it.startMs}" }) { index, row ->
          // 時刻の点は行の中に入れず、行のすぐ上と下に細い行で並べる。時間の棒から飛ぶ先の数がずれないよう、同じ item に入れる
          Column(fade) {
            val line = railLine(row.trace)
            val ongoing = row.trace is DayStay && bodyIsToday && index == rows.lastIndex && now - row.endMs < NOW_WINDOW_MS
            // いまも続いている滞在は、最後の点ではなくいまの時刻まで伸ばす
            val endMs = if (ongoing) now.coerceIn(row.endMs, timeline.endMs) else row.endMs
            val inside = row.startMs..endMs
            MarkRows(row.marksAbove, line, inside, body.date, state.zone, top = false, bottom = false)
            when (val trace = row.trace) {
              is DayStay -> {
                StayRow(
                  trace,
                  row,
                  endMs,
                  body.names[row.startMs],
                  body.events.byStay[row.startMs].orEmpty(),
                  row.startMs in body.openEvents,
                  row.startMs in body.firstVisits,
                  ongoing,
                  body.date,
                  state.zone,
                  onToggleEvents = { onToggleEvents(row.startMs) },
                ) { onRow(row) }
              }

              is DayMove -> {
                MoveRow(trace, row, body.date, state.zone) { onRow(row) }
              }

              is DayGap -> {
                GapRow(row, body.date, state.zone) { onRow(row) }
              }
            }
            MarkRows(row.marksBelow, line, inside, body.date, state.zone, top = false, bottom = true)
          }
        }
        if (rows.isEmpty()) {
          // 行のない日も、1 日まるごとの記録なしを押せば一言を書ける
          val whole = TraceRow(timeline.traces.first(), notes = dayRows.looseNotes)
          item(key = "empty") { Column(fade) { EmptyDay(bodyIsToday) { onRow(whole) } } }
        }
        if (dayRows.looseMarks.isNotEmpty()) {
          item(key = "marks") { Column(fade) { MarkRows(dayRows.looseMarks, null, null, body.date, state.zone, top = false, bottom = false) } }
        }
        if (dayRows.loosePhotos.isNotEmpty() || dayRows.looseNotes.isNotEmpty()) {
          item(key = "loose") { Column(fade) { LooseCard(dayRows.loosePhotos, dayRows.looseNotes) } }
        }
      }
      item(key = "dayNote") { DayNoteCard(day.dayNote, day.dayNoteLoaded, actions.onDayNote) }
      items(day.yearsAgo, key = { "yearsAgo-${it.date}" }) { glance ->
        // 名前は、この行が画面に出たときに初めて引く
        LaunchedEffect(glance) { actions.onYearsAgoShown(glance) }
        YearsAgoRow(glance, yearsAgoLabels(glance, day.yearsAgoNames, glance in day.yearsAgoNamed), day.yearsAgoNames) {
          scope.launch { listState.scrollToItem(0) }
          actions.onDate(glance.date)
        }
      }
    }
  }
}

/** [loading] の間は [kept] の高さより縮めない。読み終えたら、そのときの高さを [kept] に覚える。 */
private fun Modifier.keepHeight(
  loading: Boolean,
  kept: MutableState<Dp>,
  density: Density,
): Modifier =
  if (loading) {
    heightIn(min = kept.value)
  } else {
    onSizeChanged { kept.value = with(density) { it.height.toDp() } }
  }

@Composable
private fun DayHeader(
  day: DayState,
  isToday: Boolean,
  kept: DayState?,
  onPrev: () -> Unit,
  onNext: () -> Unit,
) {
  val date = day.date
  val timeline = day.timeline
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    NavButton("‹", enabled = true, onPrev)
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(if (isToday) "きょう" else "${date.year}年", fontSize = 12.sp, color = Palette.sub)
      Text(Format.date(date), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
      if (timeline == null) {
        Text("　", fontSize = 14.sp)
      } else {
        DigestLine(DayDigests.of(timeline))
      }
      // 祝日と天気は、取れたものだけを並べる。日の出と日の入りはタイムラインの細い行に出す
      val about =
        listOfNotNull(
          Holidays.nameOf(date),
          day.weather?.let(Weathers::dayText),
        )
      // 天気を引いている間は、前に読み終えた日に出ていた天気の行と出典の行の場所を空けておく。
      // 中身が上に詰まったり下に伸びたりして「‹」「›」が上下に跳ね、続けて押すと外れるためである
      val waiting = day.weatherLoading && day.weather == null
      when {
        about.isNotEmpty() -> DotLine(about, Modifier.padding(top = 2.dp), center = true)
        waiting && kept?.hasAboutLine == true -> Text(" ", fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
      }
      // Open-Meteo の利用条件で、天気を出すところに出典を添える
      when {
        day.hasAttribution -> OpenMeteoAttribution()
        waiting && kept?.hasAttribution == true -> Text(" ", fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
      }
    }
    NavButton("›", enabled = !isToday, onNext)
  }
}

/** 見出しに祝日か天気の行を出すか。 */
private val DayState.hasAboutLine: Boolean get() = Holidays.nameOf(date) != null || weather != null

/** 見出しに天気の出典を添えるか。 */
private val DayState.hasAttribution: Boolean get() = weather != null || rain.isNotEmpty()

/**
 * 「8,432歩 · 移動 12km · 電車 45分 · 4か所」。歩数だけを目立たせ、残りは小さく添える。
 * [DotLine] と同じく「 · 」の後ろでだけ折り返し、読み上げとテストには元の文を渡す。
 */
@Composable
private fun DigestLine(digest: DayDigest) {
  val parts = DayDigests.parts(digest)
  Text(
    buildAnnotatedString {
      withStyle(SpanStyle(color = Palette.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)) { append(Format.unbreakable(parts.first())) }
      withStyle(SpanStyle(color = Palette.sub, fontSize = 12.sp)) { parts.drop(1).forEach { append(DOT_GLUE + Format.unbreakable(it)) } }
    },
    textAlign = TextAlign.Center,
    modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(DayDigests.text(digest)) },
  )
}

/** 項目の区切り。「·」が行の頭に来ないよう、前の空白は折り返さない字にし、後ろの空白でだけ折り返す。 */
private const val DOT_GLUE = "\u00A0· "

/**
 * 「A · B · C」を小さく 1 つの文に並べる。幅が足りなければ「 · 」の後ろで次の行へ送り、「日の入り」や「小雨 12℃」の途中では折り返さない。
 * 項目の中の字は、折り返しを禁じる字でつなぐ（[Format.unbreakable]）。FlowRow は行の縦線を合わせる高さの測り方に対応せず、中身が切れるので使わない。
 * 読み上げとテストには、つなぐ字を入れない元の文を渡す。
 */
@Composable
private fun DotLine(
  parts: List<String>,
  modifier: Modifier = Modifier,
  center: Boolean = false,
) {
  val plain = parts.joinToString(" · ")
  Text(
    parts.joinToString(DOT_GLUE, transform = Format::unbreakable),
    fontSize = 12.sp,
    color = Palette.sub,
    textAlign = if (center) TextAlign.Center else TextAlign.Start,
    modifier = modifier.clearAndSetSemantics { text = AnnotatedString(plain) },
  )
}

/** Open-Meteo の天気の出典。押すと Open-Meteo のページを開く。 */
@Composable
private fun OpenMeteoAttribution() {
  val uriHandler = LocalUriHandler.current
  Text(
    "天気 Open-Meteo.com",
    fontSize = 10.sp,
    color = Palette.faint,
    modifier =
      Modifier
        .clickable { runCatching { uriHandler.openUri(OPEN_METEO_URL) } }
        .padding(top = 2.dp),
  )
}

/** 終日の予定と、時刻の重なる滞在がない予定。見出しの下に小さく並べる。 */
@Composable
private fun HeaderEvents(
  events: DayEvents,
  open: Boolean,
  date: LocalDate,
  zone: ZoneId,
  onToggle: () -> Unit,
) {
  val shown = events.allDay + events.unmatched
  if (shown.isEmpty()) return
  Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    EventLines(shown, open, date, zone, onToggle, TextAlign.Center)
  }
}

/** 滞在の行に添える予定と運動を、時刻の順に混ぜた並び。中身は [CalendarEvent] か [ExerciseLine]。出さない運動は入れない。 */
private fun stayLines(
  events: List<CalendarEvent>,
  exercises: List<PlacedExercise>,
  date: LocalDate,
  zone: ZoneId,
): List<Any> =
  (events.map { it.startMs to it } + exercises.mapNotNull { p -> Exercises.line(p, date, zone)?.let { p.exercise.startMs to it } })
    .sortedBy { it.first }
    .map { it.second }

/**
 * 予定と運動（[CalendarEvent] か [ExerciseLine]）を渡した順に [CalendarEvents.MAX_SHOWN] 件まで並べ、残りは「ほか n 件」と畳む。
 * 押すと残りも出し、もう一度押すと畳む。開いたかどうかは ViewModel が日ごとに持つので、一覧の外へ流れても畳まれない。
 */
@Composable
private fun EventLines(
  lines: List<Any>,
  open: Boolean,
  date: LocalDate,
  zone: ZoneId,
  onToggle: () -> Unit,
  align: TextAlign = TextAlign.Start,
) {
  val folded = CalendarEvents.fold(lines, open)
  folded.shown.forEach {
    when (it) {
      is CalendarEvent -> EventLine(it, date, zone, align)
      is ExerciseLine -> ExerciseText(it, align)
    }
  }
  val toggle = folded.toggle ?: return
  Text(
    toggle,
    fontSize = 12.sp,
    color = Palette.faint,
    textAlign = align,
    modifier =
      Modifier
        .clickable(onClick = onToggle)
        .heightIn(min = TOGGLE_TOUCH_HEIGHT)
        .wrapContentHeight(),
  )
}

/** 「ほか n 件」を押せる高さ。文字は小さいまま、指で押せる高さを行として取る。 */
private val TOGGLE_TOUCH_HEIGHT = 48.dp

/** 予定 1 件を「10:00〜11:00 定例会議」のように小さく 1 行で出す。 */
@Composable
private fun EventLine(
  event: CalendarEvent,
  date: LocalDate,
  zone: ZoneId,
  align: TextAlign = TextAlign.Start,
) {
  Text(
    "${CalendarEvents.span(event, date, zone)} ${event.title.forScreen}",
    fontSize = 12.sp,
    color = Palette.sub,
    textAlign = align,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
  )
}

@Composable
private fun NavButton(
  label: String,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Text(
    label,
    fontSize = 28.sp,
    color = if (enabled) Palette.ink else Palette.line,
    modifier =
      Modifier
        .clip(CircleShape)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 4.dp),
  )
}

/** 1 時間ごとの歩数。4 時から並べ、棒を押すとその時刻の行へ移る。 */
@Composable
private fun HourlyBars(
  hourly: List<Long>,
  modifier: Modifier = Modifier,
  onHour: (Int) -> Unit,
) {
  Card(modifier) {
    val max = (hourly.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val count = hourly.size.coerceAtLeast(24)
    Canvas(
      Modifier
        .fillMaxWidth()
        .height(56.dp)
        .pointerInput(count) {
          detectTapGestures { offset -> onHour((offset.x / size.width * count).toInt().coerceIn(0, count - 1)) }
        },
    ) {
      val slot = size.width / count
      val barWidth = slot * 0.62f
      for (i in 0 until count) {
        val value = hourly.getOrElse(i) { 0L }
        val h = if (value == 0L) 2.dp.toPx() else (value.toFloat() / max * size.height).coerceAtLeast(3.dp.toPx())
        drawRoundRect(
          color = if (value == 0L) Palette.line else Palette.accent,
          topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - h),
          size = Size(barWidth, h),
          cornerRadius = CornerRadius(barWidth / 3),
        )
      }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
      listOf("4時", "10時", "16時", "22時").forEach {
        Text(it, fontSize = 10.sp, color = Palette.faint, modifier = Modifier.weight(1f))
      }
    }
  }
}

/**
 * 左に時刻、真ん中に点と縦線、右に中身。
 * [time] が null なら、時刻も点も出さずに縦線だけを続ける（乗り換えのある移動の、途中の点の細い行より後ろ）。
 * [top]・[bottom] なら、縦線を行と行のすき間（[ROW_GAP]）の半分だけ上・下へ伸ばし、隣の item の線とつなげる。
 */
@Composable
private fun Rail(
  time: String?,
  dotColor: Color,
  line: RailLine,
  top: Boolean,
  bottom: Boolean,
  onClick: () -> Unit,
  content: @Composable () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .height(IntrinsicSize.Min)
      .heightIn(min = if (time == null) 0.dp else 56.dp),
  ) {
    if (time == null) {
      Spacer(Modifier.width(timeColumn()))
    } else {
      Text(
        time,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.ink,
        textAlign = TextAlign.End,
        modifier = Modifier.width(timeColumn()).padding(top = 14.dp),
      )
    }
    Canvas(Modifier.width(28.dp).fillMaxHeight()) {
      // 上下に点の細い行が並ぶときは、すき間がないので線を伸ばさない。伸ばすと細い行の線と重なり、破線の刻みが崩れる
      drawRail(line, top = top, bottom = bottom)
      if (time != null && line.dash == null) {
        drawCircle(Palette.paper, radius = 10.dp.toPx(), center = Offset(size.width / 2, 22.dp.toPx()))
        drawCircle(dotColor, radius = 6.dp.toPx(), center = Offset(size.width / 2, 22.dp.toPx()))
      }
    }
    Box(
      Modifier
        .weight(1f)
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onClick),
    ) { content() }
  }
}

@Composable
private fun StayRow(
  stay: DayStay,
  row: TraceRow,
  endMs: Long,
  autoName: PlaceName?,
  events: List<CalendarEvent>,
  eventsOpen: Boolean,
  first: Boolean,
  ongoing: Boolean,
  date: LocalDate,
  zone: ZoneId,
  onToggleEvents: () -> Unit,
  onClick: () -> Unit,
) {
  // 本人が付けた名前があればそれを、なければ自動で付けた名前を出す
  val own = stay.place?.name?.ifBlank { null }
  val name = own ?: autoName?.text?.forScreen ?: "名前のない場所"
  val end = if (ongoing) "いま" else Format.clock(stay.endMs, date, zone)
  Rail(
    Format.clock(stay.startMs, date, zone),
    Palette.stay,
    railLine(stay),
    top = row.marksAbove.isEmpty(),
    bottom = row.marksBelow.isEmpty(),
    onClick = onClick,
  ) {
    Card {
      Row(verticalAlignment = Alignment.CenterVertically) {
        StayName(name, first, Modifier.weight(1f))
        if (ongoing) Text("いまここ", fontSize = 11.sp, color = Palette.accent, fontWeight = FontWeight.Bold)
      }
      // Places API から引いた名前には、規約どおり帰属を添える
      if (own == null && autoName?.fromGoogle == true) GoogleMapsAttribution()
      // 時刻は窓で切ったままにし、長さだけ前後の日からの通しで出す。前の晩から家にいるのに 4 時からの長さに見えないようにする
      val parts =
        listOfNotNull(
          "〜$end",
          Format.duration(stay.lengthMs(endMs)),
          stay.steps.takeIf { it > 0 }?.let(Format::steps),
        )
      DotLine(parts, Modifier.padding(top = 2.dp))
      // その時刻にあったカレンダーの予定と運動を、時刻の順に混ぜて並べる
      EventLines(stayLines(events, row.exercises, date, zone), eventsOpen, date, zone, onToggleEvents)
      Extras(row.photos, row.notes)
    }
  }
}

/**
 * 滞在の名前。「はじめて」は同じ文の中に小さく続け、名前が折り返しても最後の行のすぐ後ろに出す。
 * 「はじめて」の途中では折り返さない。名前の最後の行に入らなければ、名前の語を割らずに「はじめて」だけを次の行へ送る。
 * 名前は語の切れ目で折り返し、漢字の語の途中で割れにくくする（[gluedWords]）。
 */
@Composable
private fun StayName(
  name: String,
  first: Boolean,
  modifier: Modifier = Modifier,
) {
  val plain = if (first) "$name $FIRST_VISIT" else name
  val glued = remember(name) { gluedWords(name) }
  Text(
    buildAnnotatedString {
      append(glued)
      if (first) {
        withStyle(SpanStyle(fontSize = 11.sp, fontWeight = FontWeight.Normal, color = Palette.sub)) {
          append("\u00A0 " + Format.unbreakable(FIRST_VISIT))
        }
      }
    },
    fontSize = 16.sp,
    fontWeight = FontWeight.Bold,
    color = Palette.ink,
    modifier = modifier.clearAndSetSemantics { text = AnnotatedString(plain) },
  )
}

private const val FIRST_VISIT = "はじめて"

@Composable
private fun MoveRow(
  move: DayMove,
  row: TraceRow,
  date: LocalDate,
  zone: ZoneId,
  onClick: () -> Unit,
) {
  val total = moveParts(Format.span(move.startMs, move.endMs), move.distanceM, move.steps)
  val line = railLine(move)
  val color = move.mode.color()
  val top = row.marksAbove.isEmpty()
  val bottom = row.marksBelow.isEmpty()
  val single = move.legs.singleOrNull()
  if (single != null) {
    Rail(Format.clock(move.startMs, date, zone), color, line, top, bottom, onClick) {
      Column(Modifier.padding(start = 4.dp, top = 10.dp, bottom = 10.dp)) {
        LegLine(single.mode, single.rail, total, clock = null)
        ExerciseLines(row.exercises, date, zone)
        Extras(row.photos, row.notes)
      }
    }
    return
  }
  // 徒歩・電車・徒歩のように手段が変わる移動は、Google マップのタイムラインのように区切りごとに 1 行ずつ並べる
  // 途中の点は、その時刻に進んでいた区切りの後ろに細い行で挟む。移動の下にまとめると、区切りの時刻より前の点が後ろに来て、時刻が逆戻りして読める
  val durations = move.legDurationsMs
  val chunks = legChunks(move.legs.size, row.marksBetweenLegs)
  chunks.forEachIndexed { k, (legs, marks) ->
    val first = k == 0
    val last = k == chunks.lastIndex
    Rail(if (first) Format.clock(move.startMs, date, zone) else null, color, line, top = first && top, bottom = last && bottom, onClick) {
      Column(Modifier.padding(start = 4.dp, top = if (first) 10.dp else 0.dp, bottom = if (last) 10.dp else 6.dp)) {
        if (first) Text(total.joinToString(" · "), fontSize = 12.sp, color = Palette.sub)
        legs.forEach { i ->
          val leg = move.legs[i]
          Spacer(Modifier.height(6.dp))
          LegLine(leg.mode, leg.rail, moveParts(durations[i], leg.distanceM, leg.steps), Format.clock(leg.startMs, date, zone))
        }
        if (last) {
          ExerciseLines(row.exercises, date, zone)
          Extras(row.photos, row.notes)
        }
      }
    }
    MarkRows(marks, line, move.startMs..move.endMs, date, zone, top = false, bottom = false)
  }
}

/**
 * 区切りを、途中の点の細い行で分けたまとまりにする。まとまりごとに、区切りの番号と、その後ろに挟む点を返す。
 * [between] の i 番目は、i 番目の区切りの後ろに挟む点（[TraceRow.marksBetweenLegs]）。
 */
private fun legChunks(
  count: Int,
  between: List<List<TimeMark>>,
): List<Pair<List<Int>, List<TimeMark>>> {
  val chunks = mutableListOf<Pair<List<Int>, List<TimeMark>>>()
  var legs = mutableListOf<Int>()
  for (i in 0 until count) {
    legs += i
    val marks = between.getOrNull(i).orEmpty()
    if (marks.isNotEmpty() || i == count - 1) {
      chunks += legs to marks
      legs = mutableListOf()
    }
  }
  return chunks
}

/**
 * 記録なし。位置が分からなかった時間を控えめに出す。時刻と文字は薄く小さくし、縦線は細かい点線にして、点は打たない。
 * 添えるできごと（写真・一言・運動）があれば、ほかの行と同じく下に並べる。
 */
@Composable
private fun GapRow(
  row: TraceRow,
  date: LocalDate,
  zone: ZoneId,
  onClick: () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .height(IntrinsicSize.Min)
      .heightIn(min = 32.dp),
  ) {
    Text(
      Format.clock(row.startMs, date, zone),
      fontSize = 12.sp,
      color = Palette.faint,
      textAlign = TextAlign.End,
      modifier = Modifier.width(timeColumn()).padding(top = 8.dp),
    )
    Canvas(Modifier.width(28.dp).fillMaxHeight()) { drawRail(railLine(row.trace), top = row.marksAbove.isEmpty(), bottom = row.marksBelow.isEmpty()) }
    Column(
      Modifier
        .weight(1f)
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onClick)
        .padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
    ) {
      Text("記録なし · ${Format.duration(Format.span(row.startMs, row.endMs))}", fontSize = 12.sp, color = Palette.faint)
      ExerciseLines(row.exercises, date, zone)
      Extras(row.photos, row.notes)
    }
  }
}

/** 縦線の描き方。滞在は細い実線、移動は手段の色の破線、記録なしは細かい点線。 */
private class RailLine(
  val color: Color,
  val width: Dp,
  /** 破線の線と間の長さ。実線なら null。 */
  val dash: Pair<Dp, Dp>?,
)

private fun railLine(trace: DayTrace): RailLine =
  when (trace) {
    is DayStay -> RailLine(Palette.line, 2.dp, null)
    is DayMove -> RailLine(trace.mode.color().copy(alpha = 0.6f), 3.dp, 6.dp to 5.dp)
    is DayGap -> GAP_LINE
  }

private val GAP_LINE = RailLine(Palette.line, 2.dp, 2.dp to 4.dp)

/** 真ん中に縦線を引く。[top]・[bottom] なら、行と行のすき間（[ROW_GAP]）の半分だけ上・下へ伸ばし、隣の行の線とつなげる。 */
private fun DrawScope.drawRail(
  line: RailLine,
  top: Boolean,
  bottom: Boolean,
) {
  val reach = (ROW_GAP / 2).toPx()
  drawLine(
    color = line.color,
    start = Offset(size.width / 2, if (top) -reach else 0f),
    end = Offset(size.width / 2, size.height + if (bottom) reach else 0f),
    strokeWidth = line.width.toPx(),
    pathEffect = line.dash?.let { (on, off) -> PathEffect.dashPathEffect(floatArrayOf(on.toPx(), off.toPx())) },
  )
}

/**
 * 時刻の点（就寝と起床、日の出と日の入り、雨の降り始めとやみ）を、1 つずつ細い行で並べる。
 * 左の時刻の列と縦線にそろえ、時刻も言葉も小さく薄くして、滞在などの行より一段控えめにする。点は小さな灰色の丸にする。
 * [line] はこの点が並ぶ行の縦線で、点の間もその線を続ける。null なら線を引かない（行のない日）。
 * [inside] はその行の時間。外にある点（日の頭の記録より前や、行にしない記録なしに落ちたもの）は、記録なしと同じ点線にする。
 * 滞在の実線を続けると、記録のない時間もその場所にいたように見えるためである。
 * [top]・[bottom] なら、最初の点の上・最後の点の下へ線を伸ばし、隣の item の線とつなげる。
 */
@Composable
private fun MarkRows(
  marks: List<TimeMark>,
  line: RailLine?,
  inside: LongRange?,
  date: LocalDate,
  zone: ZoneId,
  top: Boolean,
  bottom: Boolean,
) {
  if (marks.isEmpty()) return
  val lines = Format.markLines(marks, date, zone)
  lines.forEachIndexed { i, mark ->
    Row(
      Modifier
        .fillMaxWidth()
        .height(IntrinsicSize.Min)
        .clearAndSetSemantics { text = AnnotatedString(mark.text) },
    ) {
      Text(
        markTime(mark.time),
        fontSize = MARK_TIME_SIZE,
        color = Palette.sub,
        textAlign = TextAlign.End,
        modifier = Modifier.width(timeColumn()).padding(vertical = 3.dp),
      )
      Canvas(Modifier.width(28.dp).fillMaxHeight()) {
        val own = if (inside == null || mark.atMs in inside) line else line?.let { GAP_LINE }
        if (own != null) drawRail(own, top = top && i == 0, bottom = bottom && i == lines.lastIndex)
        val center = Offset(size.width / 2, 3.dp.toPx() + 8.sp.toPx())
        drawCircle(Palette.paper, radius = 4.dp.toPx(), center = center)
        drawCircle(Palette.faint, radius = 2.5.dp.toPx(), center = center)
      }
      Text(
        Format.unbreakable(mark.label),
        fontSize = 12.sp,
        color = Palette.sub,
        modifier = Modifier.weight(1f).padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
      )
    }
  }
}

/** 移動と記録なしの行に添える運動。移動で言い尽くされた運動は、題名があれば題名だけを出す（[Exercises.line]）。 */
@Composable
private fun ExerciseLines(
  exercises: List<PlacedExercise>,
  date: LocalDate,
  zone: ZoneId,
) {
  exercises.forEach { placed -> Exercises.line(placed, date, zone)?.let { ExerciseText(it) } }
}

/**
 * 運動 1 件を、予定と同じ小さな 1 行で出す。「7:00〜7:40 ランニング · 朝の一周」。
 * 予定と見分けられるよう、種類の名前だけを歩数と同じ色にする。太字や印は付けない。
 */
@Composable
private fun ExerciseText(
  line: ExerciseLine,
  align: TextAlign = TextAlign.Start,
) {
  Text(
    buildAnnotatedString {
      line.span?.let { append("$it ") }
      line.kind?.let { withStyle(SpanStyle(color = Palette.accent)) { append(it) } }
      line.title?.let { append(if (line.kind == null) it else " · $it") }
    },
    fontSize = 12.sp,
    color = Palette.sub,
    textAlign = align,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
  )
}

/**
 * 左の時刻の列の幅。ふだんは 52dp で、文字を大きくしたら、点の時刻（11sp）の大きさに合わせて広げる。
 * 幅を変えないと、文字 1.3 倍で「4時ごろ」も「4時 / ごろ」と折り返す。
 */
@Composable
private fun timeColumn(): Dp = with(LocalDensity.current) { maxOf(TIME_COLUMN, MARK_TIME_SIZE.toDp() * (TIME_COLUMN.value / MARK_TIME_SIZE.value)) }

private val TIME_COLUMN = 52.dp
private val LEG_CLOCK = 40.dp
private val LEG_CLOCK_SIZE = 12.sp
private val MARK_TIME_SIZE = 11.sp

/** 点の時刻の文字。時刻の列は文字の大きさに合わせて広げるが、それでも「17時ごろ」が入らなければ、「ごろ」の前でだけ折り返す。 */
private fun markTime(time: String): String {
  val head = time.removeSuffix(ABOUT)
  return if (head == time) Format.unbreakable(time) else Format.unbreakable(head) + "\u200B" + Format.unbreakable(ABOUT)
}

private const val ABOUT = "ごろ"

private fun moveParts(
  durationMs: Long,
  distanceM: Double,
  steps: Long,
): List<String> =
  listOfNotNull(
    Format.duration(durationMs),
    distanceM.takeIf { it >= 50 }?.let(Format::distance),
    steps.takeIf { it > 0 }?.let(Format::steps),
  )

/** 移動の 1 区切り。手段の札、時間と道のり、電車なら乗った駅と路線を出す。[clock] は区切りの始まりの時刻。 */
@Composable
private fun LegLine(
  mode: MoveMode,
  rail: RailRoute?,
  parts: List<String>,
  clock: String?,
) {
  val color = mode.color()
  // 文字を大きくしても「12:50」が「12:5 / 0」と割れないよう、時刻の幅は文字の大きさに合わせて広げる
  val indent = with(LocalDensity.current) { maxOf(LEG_CLOCK, LEG_CLOCK_SIZE.toDp() * (LEG_CLOCK.value / LEG_CLOCK_SIZE.value)) }
  Row(verticalAlignment = Alignment.CenterVertically) {
    if (clock != null) Text(clock, fontSize = LEG_CLOCK_SIZE, color = Palette.sub, modifier = Modifier.width(indent))
    Box(
      Modifier
        .clip(RoundedCornerShape(6.dp))
        .background(color.copy(alpha = 0.14f))
        .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
      Text(mode.label, fontSize = 12.sp, color = color, fontWeight = FontWeight.Bold)
    }
    Text(parts.joinToString(" · "), fontSize = 12.sp, color = Palette.sub, modifier = Modifier.padding(start = 8.dp))
  }
  // 路線と駅は同梱の鉄道データからの推測。出典は設定の画面に出す
  // 駅と路線を 1 行に 1 つずつ並べる。1 行に詰めると、長い名前の途中で折り返して読みにくい。路線は駅より薄く、少し下げて出す。
  // FlowRow は使わない。タイムラインの行は中身の高さを先に測るが、FlowRow はその測り方で高さを正しく返さず、下が切れる
  rail?.let {
    Column(Modifier.padding(top = 4.dp, start = if (clock != null) indent else 0.dp)) {
      // 駅の名前がなければ、路線名だけを太字で出す
      if (it.stations.isEmpty()) {
        Text(it.label, fontSize = 14.sp, color = Palette.ink, fontWeight = FontWeight.Bold)
        return@Column
      }
      it.parts.forEach { part ->
        if (part.isStation) {
          Text(part.text, fontSize = 14.sp, color = Palette.ink, fontWeight = FontWeight.Bold)
        } else {
          Text(part.text, fontSize = 13.sp, color = Palette.sub, modifier = Modifier.padding(start = 12.dp, top = 1.dp, bottom = 1.dp))
        }
      }
    }
  }
}

@Composable
private fun Extras(
  photos: List<Photo>,
  notes: List<Note>,
) {
  if (photos.isNotEmpty()) PhotoStrip(photos, Modifier.padding(top = 10.dp))
  val onNote = LocalOnNote.current
  notes.forEach { note ->
    // 一言を押すと、その一言だけを書き換えるシートを開く。行のシートは、その行を指す一言しか書き換えない
    Row(Modifier.padding(top = 8.dp).clickable { onNote(note) }) {
      Box(Modifier.width(3.dp).height(18.dp).background(Palette.accent.copy(alpha = 0.5f)))
      Text(note.text, fontSize = 14.sp, color = Palette.ink, fontStyle = FontStyle.Normal, modifier = Modifier.padding(start = 8.dp))
    }
  }
}

/**
 * 横に並べた写真。LazyRow は使わない。
 * タイムラインの行は縦線を中身の高さに合わせるため中身の高さを先に測るが、LazyRow はその測り方に対応しておらず落ちる。
 */
@Composable
fun PhotoStrip(
  photos: List<Photo>,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val inert = LocalInert.current
  Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    photos.forEach { photo ->
      Thumbnail(
        photo.id,
        Modifier.size(76.dp).clickable(enabled = !inert) {
          val intent =
            Intent(Intent.ACTION_VIEW)
              .setDataAndType(PhotoSource.uri(photo.id), "image/*")
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          runCatching { context.startActivity(intent) }
        },
      )
    }
  }
}

@Composable
private fun Thumbnail(
  id: Long,
  modifier: Modifier,
) {
  val context = LocalContext.current
  val px = with(LocalDensity.current) { 152.dp.roundToPx() }
  // 画面のテストでは NikkiApp がなく MediaStore も読めないので、読まずに灰色の枠のままにする
  val app = context.applicationContext as? NikkiApp
  val bitmap by produceState<ImageBitmap?>(null, id) {
    value =
      app?.let {
        withContext(Dispatchers.IO) {
          it.photos
            .thumbnail(id, px)
            ?.asImageBitmap()
        }
      }
  }
  Box(modifier.clip(RoundedCornerShape(10.dp)).background(Palette.line)) {
    bitmap?.let { Image(it, contentDescription = "写真", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().fillMaxHeight()) }
  }
}

/** 1 年前の今日。見出しと主な滞在の名前、小さな写真を控えめに並べる。押すとその日へ移る。 */
@Composable
private fun YearsAgoRow(
  glance: YearsAgoGlance,
  labels: List<String>,
  names: Map<Long, PlaceName>,
  onClick: () -> Unit,
) {
  Column(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 4.dp, vertical = 6.dp),
  ) {
    Text("${YearsAgo.label(glance.years)}　${glance.date.year}年${Format.date(glance.date)}", fontSize = 12.sp, color = Palette.sub)
    if (labels.isNotEmpty()) {
      val plain = labels.joinToString("、")
      // 名前は語の切れ目で折り返し、長い施設名が語の途中で割れないようにする。「、」は前の名前に付けて、行の頭に来ないようにする
      val glued = remember(labels) { labels.mapIndexed { i, name -> gluedWords(name) + if (i < labels.lastIndex) "\u2060、" else "" }.joinToString("") }
      Text(
        glued,
        fontSize = 14.sp,
        color = Palette.ink,
        modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics { text = AnnotatedString(plain) },
      )
    }
    // Places API から引いた名前があれば、規約どおり帰属を添える
    val fromGoogle = glance.stays.any { stay -> stay.place?.name.isNullOrBlank() && names[stay.startMs]?.fromGoogle == true }
    if (fromGoogle) GoogleMapsAttribution()
    if (glance.photos.isNotEmpty()) {
      Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        glance.photos.forEach { Thumbnail(it.id, Modifier.size(40.dp)) }
      }
    }
  }
}

/**
 * 1 年前の今日に並べる滞在の名前。本人が付けた名前があればそれを、なければ引いた名前を出す。
 * 名前を引き終えるまで（[named] が false の間）は、まだ名前のない滞在を「…」で控えめに示す。引き終えても名前のない滞在は出さない。
 * 同じ名前は 1 回だけ出す。大きな施設の中で離れた 2 か所にいると、別の滞在に同じ施設名が付く。
 */
internal fun yearsAgoLabels(
  glance: YearsAgoGlance,
  names: Map<Long, PlaceName>,
  named: Boolean,
): List<String> {
  val shown = mutableSetOf<String>()
  return glance.stays
    .mapNotNull { stay -> stay.place?.name?.ifBlank { null } ?: names[stay.startMs]?.text?.forScreen ?: if (named) null else PENDING }
    .filter { it == PENDING || shown.add(it) }
}

private const val PENDING = "…"

@Composable
private fun EmptyDay(
  isToday: Boolean,
  onClick: () -> Unit,
) {
  Card(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)) {
    Text(
      if (isToday) "まだ記録がありません。動き出すと、ここに 1 日が並びます。" else "この日の位置の記録はありません。",
      fontSize = 14.sp,
      color = Palette.sub,
    )
  }
}

@Composable
private fun LooseCard(
  photos: List<Photo>,
  notes: List<Note>,
) {
  Card {
    Text("この日の写真と一言", fontSize = 13.sp, color = Palette.sub)
    Extras(photos, notes)
  }
}

@Composable
private fun DayNoteCard(
  text: String,
  loaded: Boolean,
  onClick: () -> Unit,
) {
  Card(Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = loaded, onClick = onClick)) {
    Text("きょうの一言", fontSize = 13.sp, color = Palette.sub)
    Spacer(Modifier.height(6.dp))
    if (text.isBlank()) {
      Text("書きたくなったら、ここを押して一言どうぞ", fontSize = 14.sp, color = Palette.faint)
    } else {
      Text(text, fontSize = 15.sp, color = Palette.ink, lineHeight = 22.sp)
    }
  }
}
