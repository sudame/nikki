package net.sudame.nikki.ui

import net.sudame.nikki.core.CalendarEvent
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.DayEvents
import net.sudame.nikki.core.DayGap
import net.sudame.nikki.core.DayMove
import net.sudame.nikki.core.DayStay
import net.sudame.nikki.core.DayTimeline
import net.sudame.nikki.core.DayTrace
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.Exercise
import net.sudame.nikki.core.ExerciseKind
import net.sudame.nikki.core.Exercises
import net.sudame.nikki.core.Gap
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.Leg
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.core.Move
import net.sudame.nikki.core.MoveMode
import net.sudame.nikki.core.Note
import net.sudame.nikki.core.Photo
import net.sudame.nikki.core.RailRoute
import net.sudame.nikki.core.RainMark
import net.sudame.nikki.core.RainMarkKind
import net.sudame.nikki.core.RainMarks
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.SleepMark
import net.sudame.nikki.core.SleepMarkKind
import net.sudame.nikki.core.SpotWeather
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.SunMarks
import net.sudame.nikki.core.WeatherSpot
import net.sudame.nikki.core.Weathers
import net.sudame.nikki.core.YearsAgoGlance
import net.sudame.nikki.sources.PlaceName
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 画面のテストに渡す、架空の 1 日。ViewModel や DB を通さずに UiState を組み立てる。
 * 場所・時刻・予定名はどれも作りもので、実在の誰かの記録ではない。
 */
object FakeDays {
  val zone: ZoneId = ZoneId.of("Asia/Tokyo")
  val date: LocalDate = LocalDate.of(2030, 4, 6)

  /** 時刻をその日の「時:分」で書く。4 時より前は翌日の夜中として 24 を足して書く。 */
  fun at(
    hour: Int,
    minute: Int = 0,
  ): Long = DayClock.startOf(date, zone) + ((hour - 4) * 60L + minute) * 60_000L

  /** 架空の座標。どこか 1 か所に寄らないよう、北緯 35 度・東経 139 度の格子から少しずらすだけにする。 */
  private fun point(
    timeMs: Long,
    dLat: Double,
    dLon: Double,
  ) = LocationPoint(timeMs, 35.0 + dLat, 139.0 + dLon, 10f)

  fun stay(
    from: Long,
    to: Long,
    dLat: Double = 0.0,
    dLon: Double = 0.0,
    place: KnownPlace? = null,
    steps: Long = 0,
  ) = DayStay(Stay(from, to, 35.0 + dLat, 139.0 + dLon, emptyList()), place, steps)

  /** 記録なし。 */
  fun gap(
    from: Long,
    to: Long,
  ) = DayGap(Gap(from, to))

  fun move(
    from: Long,
    to: Long,
    mode: MoveMode,
    distanceDeg: Double,
    steps: Long = 0,
    rail: RailRoute? = null,
  ): DayMove {
    val path = listOf(point(from, 0.0, 0.0), point(to, distanceDeg, distanceDeg))
    return DayMove(Move(from, to, path), listOf(Leg(from, to, mode, path, steps, rail)), steps)
  }

  /** 移動の 1 区切りの見本。[minutes] 分と [seconds] 秒で、北東へ [distanceDeg] 度だけ進む。 */
  data class LegSpec(
    val minutes: Int,
    val mode: MoveMode,
    val distanceDeg: Double,
    val steps: Long = 0,
    val rail: RailRoute? = null,
    val seconds: Int = 0,
  )

  /** [from] から、[specs] の区切りを順につないだ移動。 */
  fun trip(
    from: Long,
    vararg specs: LegSpec,
  ): DayMove {
    var t = from
    var d = 0.0
    val legs =
      specs.map { spec ->
        val start = point(t, d, d)
        t += spec.minutes * 60_000L + spec.seconds * 1_000L
        d += spec.distanceDeg
        Leg(start.timeMs, t, spec.mode, listOf(start, point(t, d, d)), spec.steps, spec.rail)
      }
    val path = listOf(legs.first().path.first()) + legs.map { it.path.last() }
    return DayMove(Move(from, t, path), legs, legs.sumOf { it.steps })
  }

  /** 名前を付けた場所。名前ごとに ID を変え、別の場所が同じ場所と数えられないようにする（見出しの「何か所」）。 */
  fun known(name: String) = KnownPlace(id = name.hashCode().toLong(), name = name, latitude = 35.0, longitude = 139.0)

  /**
   * 足どりを時刻順に並べた 1 日。前後とすき間は記録なしで埋める（足どりは 1 日をすき間なく埋めるため）。
   * 見出しの歩数の合計は [hourly] の和から出る。足どりの歩数とは別に数えるので、
   * 足どりに歩数を書いたら、その時刻の [hourly] にも同じだけ入れて合計をそろえる。
   */
  fun timeline(
    traces: List<DayTrace>,
    hourly: List<Long> = List(24) { 0L },
    notes: List<Note> = emptyList(),
    photos: List<Photo> = emptyList(),
    day: LocalDate = date,
  ): DayTimeline {
    val start = DayClock.startOf(day, zone)
    val end = DayClock.endOf(day, zone)
    val filled = mutableListOf<DayTrace>()
    var cursor = start
    for (trace in traces) {
      if (trace.startMs > cursor) filled += gap(cursor, trace.startMs)
      filled += trace
      cursor = trace.endMs
    }
    if (cursor < end) filled += gap(cursor, end)
    return DayTimeline(day, start, end, hourly.sum(), hourly, filled, photos, notes)
  }

  /**
   * 画面に渡す状態。[today] を表示する日の翌日にしておく。
   * 表示する日がきょうだと「いまここ」の判定が実際の時計に左右され、毎回同じ画像にならない。
   */
  fun state(day: DayState) =
    UiState(
      zone = zone,
      today = date.plusDays(1),
      day = day,
      month = MonthState(YearMonth.from(date)),
    )

  /** 滞在・移動・一言があり、写真はない、ふつうの日。 */
  val home = stay(at(4), at(8, 10), place = known("自宅"))
  val cafe = stay(at(9, 5), at(11, 40), dLat = 0.03, dLon = 0.02, steps = 320)
  val cafeNote = Note(1, at(9, 5), at(10), "窓ぎわの席で本を読んだ")
  val normalDay: DayState by lazy {
    val walk = move(at(8, 10), at(8, 25), MoveMode.WALK, 0.008, steps = 1_480)
    val station = stay(at(8, 25), at(8, 40), dLat = 0.008, dLon = 0.008, steps = 60)
    val train = move(at(8, 40), at(9, 5), MoveMode.TRAIN, 0.02, steps = 210, rail = RailRoute(listOf("さくら線", "かえで線")))
    val back = move(at(11, 40), at(12, 10), MoveMode.BICYCLE, 0.01)
    val park = stay(at(12, 10), at(13, 0), dLat = 0.04, dLon = 0.03, steps = 900)
    val hourly = List(24) { h -> listOf(0L, 0L, 0L, 0L, 1_600L, 220L, 100L, 150L, 900L).getOrElse(h) { 0L } }
    DayState(
      date = date,
      timeline = timeline(listOf(home, walk, station, train, cafe, back, park), hourly, notes = listOf(cafeNote)),
      names =
        mapOf(
          station.startMs to PlaceName(ShownOnly("みなみ台駅"), fromGoogle = true),
          cafe.startMs to PlaceName(ShownOnly("喫茶こもれび"), fromGoogle = true),
        ),
      firstVisits = setOf(park.startMs),
      dayNote = "よく晴れて、歩くのが気持ちよかった。",
      dayNoteLoaded = true,
      events =
        DayEvents(
          allDay = listOf(CalendarEvent(ShownOnly("資源ごみの日"), 0, 0, allDay = true)),
          byStay = mapOf(cafe.startMs to listOf(CalendarEvent(ShownOnly("読書会"), at(10), at(11)))),
        ),
    )
  }

  /** 1 つの滞在に予定が 12 件重なる日。予定の行が縦に伸びても崩れないかを見る。 */
  val busyDay: DayState by lazy {
    val office = stay(at(8, 50), at(20, 30), place = known("仕事場"), steps = 2_100)
    val hourly = List(24) { h -> mapOf(4 to 300L, 8 to 600L, 13 to 400L, 16 to 800L)[h] ?: 0L }
    val events = (0 until 12).map { i -> CalendarEvent(ShownOnly("打ち合わせ ${i + 1}"), at(9 + i), at(9 + i, 45)) }
    DayState(
      date = date,
      timeline = timeline(listOf(home.copy(trace = home.trace.copy(endMs = at(8, 30))), office), hourly),
      dayNoteLoaded = true,
      events = DayEvents(byStay = mapOf(office.startMs to events)),
    )
  }

  /** 予定の多い日の、予定が 6 件重なる滞在。 */
  val library = stay(at(12, 20), at(17), dLat = 0.01, dLon = 0.01, place = known("市立図書館"))

  /**
   * 予定が 3 件の滞在と 6 件の滞在があり、見出しの下にも予定が 5 件ある日。「ほか n 件」の畳み方を見る。
   * 開いた状態を見るときは、[DayState.openEvents] に滞在の始まりの時刻か [HEADER_EVENTS] を入れる。
   */
  val eventsDay: DayState by lazy {
    val office = stay(at(9), at(12), place = known("仕事場"))
    val walk = move(at(12), at(12, 20), MoveMode.WALK, 0.005)
    val office3 =
      listOf(
        CalendarEvent(ShownOnly("朝会"), at(9), at(9, 30)),
        CalendarEvent(ShownOnly("資料づくり"), at(10), at(10, 30)),
        CalendarEvent(ShownOnly("昼前の確認"), at(11, 30), at(11, 45)),
      )
    val library6 = (1..6).map { CalendarEvent(ShownOnly("勉強会 $it"), at(12, 30) + (it - 1) * 40 * 60_000L, at(13) + (it - 1) * 40 * 60_000L) }
    DayState(
      date = date,
      timeline = timeline(listOf(office, walk, library)),
      dayNoteLoaded = true,
      events =
        DayEvents(
          allDay = listOf(CalendarEvent(ShownOnly("資源ごみの日"), 0, 0, allDay = true), CalendarEvent(ShownOnly("町内の清掃"), 0, 0, allDay = true)),
          byStay = mapOf(office.startMs to office3, library.startMs to library6),
          unmatched =
            listOf(
              CalendarEvent(ShownOnly("夕方の電話"), at(18), at(18, 15)),
              CalendarEvent(ShownOnly("夜の連絡"), at(19), at(19, 10)),
              CalendarEvent(ShownOnly("日記を書く"), at(20, 30), at(20, 45)),
            ),
        ),
    )
  }

  /** 場所や路線の名前がとても長い日。折り返しと省略を見る。 */
  val longNamesDay: DayState by lazy {
    val own = stay(at(7), at(9), place = known("とても長い名前を付けてしまった、川沿いの公園の東側にある大きなけやきの木の下のベンチ"))
    val train = move(at(9), at(10), MoveMode.TRAIN, 0.05, rail = RailRoute(listOf("ひがしやまなみ高原鉄道本線", "にしかわらまち臨海線", "きたのはら環状線")))
    val auto = stay(at(10), at(12), dLat = 0.05, dLon = 0.05)
    DayState(
      date = date,
      timeline = timeline(listOf(own, train, auto)),
      names = mapOf(auto.startMs to PlaceName(ShownOnly("架空の総合文化センター 大ホール棟 2 階 北側ロビー 臨時受付カウンター"), fromGoogle = true)),
      // 長い名前でも「はじめて」が押し出されて消えないかを見る
      firstVisits = setOf(own.startMs, auto.startMs),
      dayNote = "",
      dayNoteLoaded = true,
      events =
        DayEvents(
          byStay = mapOf(auto.startMs to listOf(CalendarEvent(ShownOnly("とても長い題名の予定で、1 行に収まらないときは末尾が省略される"), at(10, 30), at(11, 30)))),
        ),
    )
  }

  /** 位置の記録がない日。1 年前の同じ日の記録はあるので、ふり返りだけが出る。 */
  val emptyDay: DayState by lazy {
    val yearAgo = date.minusYears(1)
    val shift = DayClock.startOf(yearAgo, zone) - DayClock.startOf(date, zone)
    val stays = listOf(home, cafe).map { it.copy(trace = it.trace.copy(startMs = it.startMs + shift, endMs = it.endMs + shift)) }
    val glance = YearsAgoGlance(years = 1, date = yearAgo, stays = stays, photos = emptyList())
    DayState(
      date = date,
      timeline = timeline(emptyList()),
      dayNoteLoaded = true,
      yearsAgo = listOf(glance),
      yearsAgoNames = mapOf(stays[1].startMs to PlaceName(ShownOnly("喫茶こもれび"), fromGoogle = true)),
      yearsAgoNamed = setOf(glance),
    )
  }

  /**
   * 徒歩・電車・徒歩の通勤と、種類の分からない乗り物の移動がある日。
   * 区切りの境目は 8:22:50 と 8:43:10 で、秒の端数がある。画面の時刻と区切りの時間が合うかを見る。
   */
  val commute =
    trip(
      at(8, 10),
      LegSpec(12, MoveMode.WALK, 0.006, steps = 1_300, seconds = 50),
      LegSpec(20, MoveMode.TRAIN, 0.06, rail = RailRoute(listOf("さくら線"), listOf(listOf("みなみ台"), listOf("きた浜"))), seconds = 20),
      LegSpec(9, MoveMode.WALK, 0.004, steps = 900),
    )
  val ride = move(at(17, 30), at(17, 55), MoveMode.VEHICLE, 0.08)
  val legsDay: DayState by lazy {
    val office = stay(commute.endMs, ride.startMs, dLat = 0.07, dLon = 0.07, place = known("仕事場"), steps = 400)
    val back = stay(ride.endMs, at(23), dLat = 0.15, dLon = 0.15, place = known("自宅"))
    val hourly = List(24) { h -> mapOf(4 to 2_200L, 13 to 400L)[h] ?: 0L }
    DayState(
      date = date,
      timeline = timeline(listOf(home, commute, office, ride, back), hourly),
      dayNoteLoaded = true,
    )
  }

  /** 区切りが多く、駅や路線の名前が長い移動の日。 */
  val longTrip =
    trip(
      at(9),
      LegSpec(8, MoveMode.WALK, 0.004, steps = 800),
      LegSpec(
        34,
        MoveMode.TRAIN,
        0.2,
        rail =
          RailRoute(
            listOf("ひがしやまなみ高原鉄道本線", "にしかわらまち臨海線"),
            listOf(listOf("ひがしやまなみ高原中央公園前"), listOf("みなとみらいかわら", "かわらまち海浜公園"), listOf("にしかわらまち臨海総合運動場前")),
          ),
      ),
      LegSpec(6, MoveMode.WALK, 0.003, steps = 600),
      LegSpec(18, MoveMode.BUS, 0.05),
      LegSpec(4, MoveMode.WALK, 0.002, steps = 400),
      LegSpec(25, MoveMode.BICYCLE, 0.04),
    )
  val manyLegsDay: DayState by lazy {
    val start = home.copy(trace = home.trace.copy(endMs = longTrip.startMs))
    val goal = stay(longTrip.endMs, at(15), dLat = 0.3, dLon = 0.3)
    val hourly = List(24) { h -> mapOf(5 to 1_800L)[h] ?: 0L }
    DayState(
      date = date,
      timeline = timeline(listOf(start, longTrip, goal), hourly),
      names = mapOf(goal.startMs to PlaceName(ShownOnly("みなと公園"), fromGoogle = true)),
      dayNoteLoaded = true,
    )
  }

  /** 自宅で起きて出かけ、帰って寝た日。起床は朝の自宅の滞在の下に、就寝は夜の自宅の滞在の下に、細い行で出る。 */
  val wake = SleepMark(at(7, 10), SleepMarkKind.WAKE, sleptMs = 390 * 60_000L)
  val bed = SleepMark(at(24, 40), SleepMarkKind.BED)
  val sleepDay: DayState by lazy {
    val out = move(at(8, 10), at(8, 30), MoveMode.WALK, 0.008)
    val park = stay(at(8, 30), at(18, 0), dLat = 0.008, dLon = 0.008)
    val back = move(at(18, 0), at(18, 20), MoveMode.WALK, 0.008)
    val night = stay(at(18, 20), at(28, 0), place = known("自宅"))
    DayState(
      date = date,
      timeline = timeline(listOf(home, out, park, back, night)),
      dayNoteLoaded = true,
      sleep = listOf(wake, bed),
    )
  }

  /** 位置の記録はないが、眠りの記録だけある日。並べる先の行がないので、細い行だけが並ぶ。 */
  val sleepOnlyDay: DayState by lazy {
    DayState(date = date, timeline = timeline(emptyList()), dayNoteLoaded = true, sleep = listOf(wake, bed))
  }

  /**
   * 昼に何時間も記録が抜けた日。抜けた間に別の場所へ移っていたので、移動ではなく記録なしとして出る。
   * 記録なしの間を指す一言は、記録なしの行に添える。夜の終わりの記録なしは行にしない。
   */
  val gapDay: DayState by lazy {
    val walk = move(at(8, 10), at(8, 25), MoveMode.WALK, 0.008, steps = 1_480)
    val office = stay(at(8, 25), at(10, 40), dLat = 0.008, dLon = 0.008, place = known("仕事場"), steps = 120)
    val lost = gap(at(10, 40), at(13, 5))
    val park = stay(at(13, 5), at(14, 30), dLat = 0.05, dLon = 0.04, steps = 300)
    val back = move(at(14, 30), at(15, 10), MoveMode.TRAIN, 0.05, rail = RailRoute(listOf("さくら線")))
    val night = stay(at(15, 10), at(22), place = known("自宅"))
    val hourly = List(24) { h -> mapOf(4 to 1_480L, 6 to 120L, 9 to 300L)[h] ?: 0L }
    DayState(
      date = date,
      timeline = timeline(listOf(home, walk, office, lost, park, back, night), hourly, notes = listOf(Note(2, at(10, 40), at(13, 20), "電池が切れていた"))),
      names = mapOf(park.startMs to PlaceName(ShownOnly("みどり公園"), fromGoogle = true)),
      dayNoteLoaded = true,
    )
  }

  /**
   * 全部入りの日。日の出・日の入り・雨の降り始めとやみ・天気・起床・就寝・予定・写真・一言・電車の移動・記録なしがある。
   * 日の出は朝の自宅の滞在の途中に、日の入りは公園の滞在の途中に入る。どちらも滞在を割らずに、滞在の行のすぐ下に、起床や就寝と同じ細い行で並ぶ。
   * 雨は朝の 6 時に降り出し、8 時の 1 時間だけの晴れ間をまたいで 10 時にやむ。夕方は 17 時の 1 時間だけ降る。
   * 日の出と日の入り、雨の降り始めとやみは、足どりの地点と毎時の天気から実際に求める（[SunMarks]・[RainMarks]）。
   * 天気と気温は作りもので、どこかの実際の観測値ではない。
   */
  val fullDay: DayState by lazy {
    val morning = stay(at(4), at(8, 10), place = known("自宅"))
    val go =
      trip(
        at(8, 10),
        LegSpec(10, MoveMode.WALK, 0.006, steps = 1_100),
        LegSpec(22, MoveMode.TRAIN, 0.06, rail = RailRoute(listOf("さくら線"), listOf(listOf("みなみ台"), listOf("きた浜")))),
        LegSpec(8, MoveMode.WALK, 0.004, steps = 800),
      )
    val office = stay(go.endMs, at(12, 30), dLat = 0.07, dLon = 0.07, place = known("仕事場"), steps = 300)
    val lost = gap(at(12, 30), at(14, 30))
    val park = stay(at(14, 30), at(18, 40), dLat = 0.06, dLon = 0.05, steps = 1_200)
    val back = move(at(18, 40), at(19, 10), MoveMode.VEHICLE, 0.06)
    val night = stay(at(19, 10), at(28), place = known("自宅"))
    val hourly = List(24) { h -> mapOf(4 to 1_900L, 5 to 300L, 10 to 1_200L)[h] ?: 0L }
    val day =
      timeline(
        listOf(morning, go, office, lost, park, back, night),
        hourly,
        notes = listOf(Note(3, at(12, 30), at(15), "スマホを家に忘れていた")),
        photos = listOf(Photo(11, at(8, 30)), Photo(12, at(17, 50)), Photo(13, at(17, 55))),
      )
    // 番号はその時刻までの 1 時間の天気。7 時と 8 時の番号は 6〜8 時の雨
    val wet = setOf(7, 8, 10, 18)
    val hours =
      (4 until 28).map { h ->
        HourWeather(
          at(h),
          8.0 + h / 3,
          if (h in wet) {
            61
          } else if (h in 10..14) {
            3
          } else {
            1
          },
        )
      }
    val weathers =
      listOf(morning, office, park)
        .map { WeatherSpot.of(it.trace.latitude, it.trace.longitude) }
        .associate { it.key to SpotWeather(it, DayWeather(61, 16.0, 8.0), hours) }
    DayState(
      date = date,
      timeline = day,
      names = mapOf(park.startMs to PlaceName(ShownOnly("みどり公園"), fromGoogle = true)),
      dayNoteLoaded = true,
      sleep = listOf(wake, bed),
      sun = SunMarks.of(date, zone, day.traces.map { it.trace }),
      weather = Weathers.dayOf(day.stays.map { it.trace }, weathers),
      rain = RainMarks.of(date, zone, day.traces.map { it.trace }, weathers),
      events =
        DayEvents(
          allDay = listOf(CalendarEvent(ShownOnly("資源ごみの日"), 0, 0, allDay = true)),
          byStay = mapOf(office.startMs to listOf(CalendarEvent(ShownOnly("朝会"), at(9), at(9, 30)))),
        ),
    )
  }

  /**
   * 運動もある全部入りの日。日の出・日の入り・起床・就寝・予定・運動・写真・ランの移動がある。
   * - 朝のランは、ウォッチとスマホが数秒ずれて同じランを書いたものを 1 つにまとめる。ランの移動で言い尽くされるので、題名だけを添える。
   * - 駅までの徒歩に重なる自動記録のウォーキングは、徒歩の移動で言い尽くされ、題名もないので何も出さない。
   * - 体育館では、筋トレと予定を時刻の順に混ぜて並べる。
   * - 夜の水泳は、行にした記録なしに添える。
   * 運動の添え方は画面と同じ決まり（`Exercises.forDay`・`TimelineRows`）で決める。
   */
  val exerciseDay: DayState by lazy {
    val morning = stay(at(4), at(7, 20), place = known("自宅"))
    val run = move(at(7, 20), at(8), MoveMode.RUN, 0.01, steps = 5_200)
    val back = stay(at(8), at(9), place = known("自宅"))
    val walk = move(at(9), at(9, 15), MoveMode.WALK, 0.005, steps = 1_300)
    val gym = stay(at(9, 15), at(12, 30), dLat = 0.005, dLon = 0.005, place = known("体育館"), steps = 400)
    val bus = move(at(12, 30), at(13), MoveMode.VEHICLE, 0.03)
    val park = stay(at(13), at(18, 40), dLat = 0.03, dLon = 0.02, steps = 900)
    val home = move(at(18, 40), at(19, 5), MoveMode.VEHICLE, 0.03)
    val lost = gap(at(19, 5), at(21))
    val night = stay(at(21), at(28), place = known("自宅"))
    val hourly = List(24) { h -> mapOf(3 to 5_200L, 5 to 1_300L, 6 to 400L, 10 to 900L)[h] ?: 0L }
    val day =
      timeline(
        listOf(morning, run, back, walk, gym, bus, park, home, lost, night),
        hourly,
        photos = listOf(Photo(21, at(10, 20)), Photo(22, at(17, 30))),
      )
    val exercises =
      listOf(
        Exercise(ExerciseKind.RUNNING, null, at(7, 22), at(7, 58)),
        Exercise(ExerciseKind.RUNNING, "朝の一周", at(7, 22) + 4_000, at(7, 58) + 3_000),
        Exercise(ExerciseKind.WALKING, null, at(9, 1), at(9, 14)),
        Exercise(ExerciseKind.STRENGTH, null, at(9, 30), at(10, 15)),
        Exercise(ExerciseKind.SWIMMING, null, at(20), at(20, 45)),
      )
    DayState(
      date = date,
      timeline = day,
      dayNoteLoaded = true,
      sleep = listOf(SleepMark(at(6, 50), SleepMarkKind.WAKE, sleptMs = 420 * 60_000L), bed),
      sun = SunMarks.of(date, zone, day.traces.map { it.trace }),
      events =
        DayEvents(
          allDay = listOf(CalendarEvent(ShownOnly("資源ごみの日"), 0, 0, allDay = true)),
          byStay =
            mapOf(
              gym.startMs to
                listOf(
                  CalendarEvent(ShownOnly("受付で会員証を受け取る"), at(9, 20), at(9, 30)),
                  CalendarEvent(ShownOnly("体験レッスン"), at(10, 30), at(11, 30)),
                ),
            ),
        ),
      exercises = Exercises.forDay(date, zone, exercises),
    )
  }

  /** 1 日じゅう家にいた日。日の出・起床・日の入り・就寝の 4 つが、1 つの滞在の行の下に並ぶ。 */
  val homeDay: DayState by lazy {
    val day = timeline(listOf(stay(at(4), at(28), place = known("自宅"))))
    DayState(
      date = date,
      timeline = day,
      dayNoteLoaded = true,
      sleep = listOf(wake, bed),
      sun = SunMarks.of(date, zone, day.traces.map { it.trace }),
    )
  }

  /**
   * 記録が朝の 7 時から始まる日。それより前の日の出は最初の行の上に、起床はその行の下に並ぶ。
   * 雨の降り出しは移動の行の下に並び、縦線は移動の破線のまま続く。
   */
  val lateStartDay: DayState by lazy {
    val late = stay(at(7), at(12), place = known("自宅"))
    val out = move(at(12), at(12, 20), MoveMode.WALK, 0.008)
    val park = stay(at(12, 20), at(15), dLat = 0.008, dLon = 0.008)
    val day = timeline(listOf(gap(at(4), at(7)), late, out, park, gap(at(15), at(28))))
    DayState(
      date = date,
      timeline = day,
      dayNoteLoaded = true,
      sleep = listOf(wake),
      sun = SunMarks.of(date, zone, day.traces.map { it.trace }),
      rain = listOf(RainMark(at(12), RainMarkKind.START)),
    )
  }

  /**
   * 乗り換えのある移動の途中に雨が降り出した日。雨の細い行は、移動の下でなく、降り出した時刻に進んでいた区切りの後ろに挟まる。
   * 1 桁の時（4時ごろ）・2 桁の時（13時ごろ）・夜中（25時ごろ）の点を 1 つずつ並べ、文字を大きくしても時刻の列で折り返さないかを見る。
   */
  val legMarksDay: DayState by lazy {
    val morning = stay(at(4), at(12, 50), place = known("自宅"))
    val go =
      trip(
        at(12, 50),
        LegSpec(13, MoveMode.WALK, 0.006, steps = 1_100),
        LegSpec(7, MoveMode.TRAIN, 0.03, rail = RailRoute(listOf("さくら線"), listOf(listOf("みなみ台"), listOf("きた浜")))),
        LegSpec(20, MoveMode.WALK, 0.008, steps = 1_500),
      )
    val office = stay(go.endMs, at(28), dLat = 0.05, dLon = 0.05, place = known("仕事場"))
    DayState(
      date = date,
      timeline = timeline(listOf(morning, go, office)),
      dayNoteLoaded = true,
      rain =
        listOf(
          RainMark(at(4), RainMarkKind.SEEN),
          RainMark(at(13), RainMarkKind.START),
          RainMark(at(25), RainMarkKind.STOP),
        ),
    )
  }

  /**
   * 位置の記録がない日で、1 年前の同じ日に長い施設名の場所が 2 つの滞在に付いた。
   * 名前は語の途中で折り返さず、同じ名前は 1 回だけ出る。
   */
  val yearsAgoLongNameDay: DayState by lazy {
    val yearAgo = date.minusYears(1)
    val shift = DayClock.startOf(yearAgo, zone) - DayClock.startOf(date, zone)
    val stays =
      listOf(home, cafe, stay(at(13), at(15), dLat = 0.004))
        .map { it.copy(trace = it.trace.copy(startMs = it.startMs + shift, endMs = it.endMs + shift), place = null) }
    val glance = YearsAgoGlance(years = 1, date = yearAgo, stays = stays, photos = emptyList())
    val tower = PlaceName(ShownOnly("みなみ台セントラルパークサイドビルディング"), fromGoogle = true)
    DayState(
      date = date,
      timeline = timeline(emptyList()),
      dayNoteLoaded = true,
      yearsAgo = listOf(glance),
      yearsAgoNames =
        mapOf(
          stays[0].startMs to PlaceName(ShownOnly("喫茶こもれび"), fromGoogle = true),
          stays[1].startMs to tower,
          stays[2].startMs to tower,
        ),
      yearsAgoNamed = setOf(glance),
    )
  }
}
