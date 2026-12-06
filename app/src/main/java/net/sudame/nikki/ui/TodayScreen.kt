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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sudame.nikki.core.CalendarEvent
import net.sudame.nikki.core.CalendarEvents
import net.sudame.nikki.core.DayDigest
import net.sudame.nikki.core.DayDigests
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.Entry
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.Holidays
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.MoveEntry
import net.sudame.nikki.core.MoveMode
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.Photo
import net.sudame.nikki.core.RailRoute
import net.sudame.nikki.core.Sleep
import net.sudame.nikki.core.SleepMark
import net.sudame.nikki.core.StayEntry
import net.sudame.nikki.core.SunTimes
import net.sudame.nikki.core.Weathers
import net.sudame.nikki.core.YearsAgo
import net.sudame.nikki.core.YearsAgoGlance
import net.sudame.nikki.nikki
import net.sudame.nikki.sources.PhotoSource
import net.sudame.nikki.sources.PlaceName
import java.time.LocalDate
import java.time.ZoneId

/** 最後の滞在がこの時間内に続いていれば「いま」とみなす。止まっている間の記録の間隔より少し長くする。 */
private const val NOW_WINDOW_MS = 20 * 60_000L

private val ROW_GAP = 12.dp

private const val OPEN_METEO_URL = "https://open-meteo.com/"

data class TodayActions(
  val onPrev: () -> Unit,
  val onNext: () -> Unit,
  val onEntry: (Entry) -> Unit,
  val onDayNote: () -> Unit,
  /** 予定の並び（滞在の始まりの時刻か [HEADER_EVENTS]）の「ほか n 件」を開け閉めする。 */
  val onToggleEvents: (Long) -> Unit,
  /** 1 年前の今日から、その日へ移る。 */
  val onDate: (LocalDate) -> Unit,
  /** 1 年前の今日の行が画面に出た。名前を引き始める。 */
  val onYearsAgoShown: (YearsAgoGlance) -> Unit,
  val setup: SetupActions,
)

@Composable
fun TodayScreen(
  state: UiState,
  actions: TodayActions,
) {
  val day = state.day
  val timeline = day.timeline
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()
  val isToday = day.date == state.today
  val showSetup = isToday && !state.setup.essential
  // 時間の棒を押したときに飛ぶ先を数えるため、タイムラインより前に並ぶ行の数を持っておく
  val leading = 3 + (if (showSetup) 1 else 0)

  LazyColumn(
    state = listState,
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
    verticalArrangement = Arrangement.spacedBy(ROW_GAP),
  ) {
    item(key = "header") {
      Column {
        DayHeader(day, isToday, state.zone, actions.onPrev, actions.onNext)
        HeaderEvents(day.events, HEADER_EVENTS in day.openEvents, day.date, state.zone) { actions.onToggleEvents(HEADER_EVENTS) }
      }
    }
    item(key = "bars") {
      HourlyBars(timeline?.hourlySteps.orEmpty()) { hour ->
        val t = timeline ?: return@HourlyBars
        val at = t.startMs + hour * 3_600_000L
        val index = t.entries.indexOfFirst { it.endMs > at }
        if (index >= 0) scope.launch { listState.animateScrollToItem(leading + index) }
      }
    }
    item(key = "map") { DayMap(timeline) }
    if (showSetup) item(key = "setup") { SetupCard(state.setup, actions.setup) }

    if (timeline != null) {
      val now = System.currentTimeMillis()
      // 就寝と起床の点は、時刻を含む区間の中に小さく添える
      val sleep = Sleep.assign(timeline.entries, day.sleep)
      itemsIndexed(timeline.entries, key = { _, it -> "${it::class.simpleName}-${it.startMs}" }) { index, entry ->
        val ongoing = isToday && entry == timeline.entries.last() && entry is StayEntry && now - entry.endMs < NOW_WINDOW_MS
        val marks = sleep.placed.getOrElse(index) { emptyList() }
        when (entry) {
          is StayEntry -> {
            StayRow(
              entry,
              day.names[entry.startMs],
              day.stayWeather[entry.startMs],
              day.events.byStay[entry.startMs].orEmpty(),
              entry.startMs in day.openEvents,
              entry.startMs in day.firstVisits,
              ongoing,
              marks,
              day.date,
              state.zone,
              onToggleEvents = { actions.onToggleEvents(entry.startMs) },
            ) { actions.onEntry(entry) }
          }

          is MoveEntry -> {
            MoveRow(entry, marks, day.date, state.zone) { actions.onEntry(entry) }
          }
        }
      }
      if (timeline.entries.isEmpty()) item(key = "empty") { EmptyDay(isToday) }
      if (sleep.loose.isNotEmpty()) item(key = "sleep") { SleepLine(sleep.loose, day.date, state.zone, Modifier.padding(start = 16.dp)) }
      if (timeline.loosePhotos.isNotEmpty() || timeline.looseNotes.isNotEmpty()) {
        item(key = "loose") { LooseCard(timeline.loosePhotos, timeline.looseNotes) }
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

@Composable
private fun DayHeader(
  day: DayState,
  isToday: Boolean,
  zone: ZoneId,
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
      // 祝日・天気・日の出と日の入りは、取れたものだけを並べる
      val about =
        listOfNotNull(
          Holidays.nameOf(date),
          day.weather?.let(Weathers::dayText),
          day.sun?.let { SunTimes.text(it, date, zone) },
        )
      if (about.isNotEmpty()) DotLine(about, Modifier.padding(top = 2.dp), center = true)
      // Open-Meteo の利用条件で、天気を出すところに出典を添える
      if (day.weather != null || day.stayWeather.isNotEmpty()) OpenMeteoAttribution()
    }
    NavButton("›", enabled = !isToday, onNext)
  }
}

/** 「8,432歩 · 移動 12km · 電車 45分 · 4か所」。歩数だけを目立たせ、残りは小さく添える。 */
@Composable
private fun DigestLine(digest: DayDigest) {
  val steps = Format.steps(digest.steps)
  val rest = DayDigests.text(digest).removePrefix(steps)
  Text(
    buildAnnotatedString {
      withStyle(SpanStyle(color = Palette.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)) { append(steps) }
      withStyle(SpanStyle(color = Palette.sub, fontSize = 12.sp)) { append(rest) }
    },
    textAlign = TextAlign.Center,
  )
}

/**
 * 「A · B · C」を小さく 1 つの文に並べる。幅が足りなければ「 · 」の後ろで次の行へ送り、「日の入り」や「小雨 12℃」の途中では折り返さない。
 * 項目の中の字は、折り返しを禁じる字（WORD JOINER と NO-BREAK SPACE）でつなぐ。FlowRow は行の縦線を合わせる高さの測り方に対応せず、中身が切れるので使わない。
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
    parts.joinToString(" · ") { part -> part.replace(' ', '\u00A0').toList().joinToString("\u2060") },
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

/**
 * 予定を [CalendarEvents.MAX_SHOWN] 件まで並べ、残りは「ほか n 件」と畳む。押すと残りも出し、もう一度押すと畳む。
 * 開いたかどうかは ViewModel が日ごとに持つので、一覧の外へ流れても畳まれない。
 */
@Composable
private fun EventLines(
  events: List<CalendarEvent>,
  open: Boolean,
  date: LocalDate,
  zone: ZoneId,
  onToggle: () -> Unit,
  align: TextAlign = TextAlign.Start,
) {
  val folded = CalendarEvents.fold(events, open)
  folded.shown.forEach { EventLine(it, date, zone, align) }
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
    "${CalendarEvents.span(event, date, zone)} ${event.title}",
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

/** 1 時間ごとの歩数。4 時から並べ、棒を押すとその時刻の区間へ移る。 */
@Composable
private fun HourlyBars(
  hourly: List<Long>,
  onHour: (Int) -> Unit,
) {
  Card {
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
 * 縦線は行と行のすき間（[ROW_GAP]）の半分ずつ上下へ伸ばし、隣の行の線とつなげる。
 */
@Composable
private fun Rail(
  time: String,
  dotColor: Color,
  dashed: Boolean,
  onClick: () -> Unit,
  content: @Composable () -> Unit,
) {
  Row(
    Modifier
      .fillMaxWidth()
      .height(IntrinsicSize.Min)
      .heightIn(min = 56.dp),
  ) {
    Text(
      time,
      fontSize = 13.sp,
      fontWeight = FontWeight.Bold,
      color = Palette.ink,
      textAlign = TextAlign.End,
      modifier = Modifier.width(52.dp).padding(top = 14.dp),
    )
    Canvas(Modifier.width(28.dp).fillMaxHeight()) {
      val reach = (ROW_GAP / 2).toPx()
      drawLine(
        color = if (dashed) dotColor.copy(alpha = 0.6f) else Palette.line,
        start = Offset(size.width / 2, -reach),
        end = Offset(size.width / 2, size.height + reach),
        strokeWidth = if (dashed) 3.dp.toPx() else 2.dp.toPx(),
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null,
      )
      if (!dashed) {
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
  entry: StayEntry,
  autoName: PlaceName?,
  weather: HourWeather?,
  events: List<CalendarEvent>,
  eventsOpen: Boolean,
  first: Boolean,
  ongoing: Boolean,
  sleep: List<SleepMark>,
  date: LocalDate,
  zone: ZoneId,
  onToggleEvents: () -> Unit,
  onClick: () -> Unit,
) {
  // 本人が付けた名前があればそれを、なければ自動で付けた名前を出す
  val own = entry.place?.name?.ifBlank { null }
  val name = own ?: autoName?.text ?: "名前のない場所"
  val end = if (ongoing) "いま" else Format.clock(entry.endMs, date, zone)
  Rail(Format.clock(entry.startMs, date, zone), Palette.stay, dashed = false, onClick = onClick) {
    Card {
      Row(verticalAlignment = Alignment.CenterVertically) {
        // 名前は残りの幅いっぱいまで使い、「はじめて」は名前のすぐ後ろに添える。
        // 重みを持つのは名前だけにして、「はじめて」を先に測る。長い名前でも押し出されて消えない
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
          Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.ink, modifier = Modifier.weight(1f, fill = false))
          if (first) Text("はじめて", fontSize = 11.sp, color = Palette.sub, modifier = Modifier.padding(start = 6.dp))
        }
        if (ongoing) Text("いまここ", fontSize = 11.sp, color = Palette.accent, fontWeight = FontWeight.Bold)
      }
      // Places API から引いた名前には、規約どおり帰属を添える
      if (own == null && autoName?.fromGoogle == true) GoogleMapsAttribution()
      val parts =
        listOfNotNull(
          "〜$end",
          Format.duration(Format.span(entry.startMs, entry.endMs)),
          entry.steps.takeIf { it > 0 }?.let(Format::steps),
          weather?.let(Weathers::hourText),
        )
      DotLine(parts, Modifier.padding(top = 2.dp))
      SleepLine(sleep, date, zone, Modifier.padding(top = 2.dp))
      // その時刻にあったカレンダーの予定
      EventLines(events, eventsOpen, date, zone, onToggleEvents)
      Extras(entry.photos, entry.notes)
    }
  }
}

@Composable
private fun MoveRow(
  entry: MoveEntry,
  sleep: List<SleepMark>,
  date: LocalDate,
  zone: ZoneId,
  onClick: () -> Unit,
) {
  val total = moveParts(Format.span(entry.startMs, entry.endMs), entry.distanceM, entry.steps)
  Rail(Format.clock(entry.startMs, date, zone), entry.mode.color(), dashed = true, onClick = onClick) {
    Column(Modifier.padding(start = 4.dp, top = 10.dp, bottom = 10.dp)) {
      val single = entry.legs.singleOrNull()
      if (single != null) {
        LegLine(single.mode, single.rail, total, clock = null)
      } else {
        // 徒歩・電車・徒歩のように手段が変わる移動は、Google マップのタイムラインのように区切りごとに 1 行ずつ並べる
        Text(total.joinToString(" · "), fontSize = 12.sp, color = Palette.sub)
        val durations = entry.legDurationsMs
        entry.legs.forEachIndexed { i, leg ->
          Spacer(Modifier.height(6.dp))
          LegLine(leg.mode, leg.rail, moveParts(durations[i], leg.distanceM, leg.steps), Format.clock(leg.startMs, date, zone))
        }
      }
      SleepLine(sleep, date, zone, Modifier.padding(top = 4.dp))
      Extras(entry.photos, entry.notes)
    }
  }
}

/** 就寝と起床の時刻を、控えめな 1 行で出す。点がなければ何も出さない。 */
@Composable
private fun SleepLine(
  marks: List<SleepMark>,
  date: LocalDate,
  zone: ZoneId,
  modifier: Modifier = Modifier,
) {
  if (marks.isEmpty()) return
  Text(Format.sleep(marks, date, zone), fontSize = 12.sp, color = Palette.sub, modifier = modifier)
}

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
  val indent = 40.dp
  Row(verticalAlignment = Alignment.CenterVertically) {
    if (clock != null) Text(clock, fontSize = 12.sp, color = Palette.sub, modifier = Modifier.width(indent))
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
  notes.forEach { note ->
    Row(Modifier.padding(top = 8.dp)) {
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
  Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    photos.forEach { photo ->
      Thumbnail(
        photo.id,
        Modifier.size(76.dp).clickable {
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
  val bitmap by produceState<ImageBitmap?>(null, id) {
    value =
      withContext(Dispatchers.IO) {
        context.nikki.photos
          .thumbnail(id, px)
          ?.asImageBitmap()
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
    if (labels.isNotEmpty()) Text(labels.joinToString("、"), fontSize = 14.sp, color = Palette.ink, modifier = Modifier.padding(top = 2.dp))
    // Places API から引いた名前があれば、規約どおり帰属を添える
    val fromGoogle = glance.stays.any { entry -> entry.place?.name.isNullOrBlank() && names[entry.startMs]?.fromGoogle == true }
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
 */
internal fun yearsAgoLabels(
  glance: YearsAgoGlance,
  names: Map<Long, PlaceName>,
  named: Boolean,
): List<String> =
  glance.stays.mapNotNull { entry ->
    entry.place?.name?.ifBlank { null } ?: names[entry.startMs]?.text ?: if (named) null else "…"
  }

@Composable
private fun EmptyDay(isToday: Boolean) {
  Card {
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
