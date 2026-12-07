package net.sudame.nikki.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToLong

/** 画面に出す数と時刻の書き方。 */
object Format {
  private const val MINUTE_MS = 60_000L

  /** 書記素 1 つ。 */
  private val GRAPHEME = Regex("\\X")

  /** 「9:05」。4 時区切りの日の夜中は「25:30」のように 24 を足す。 */
  fun clock(
    timeMs: Long,
    date: LocalDate,
    zone: ZoneId,
  ): String {
    val local = Instant.ofEpochMilli(timeMs).atZone(zone)
    val extra = if (local.toLocalDate().isAfter(date)) 24 else 0
    return String.format(Locale.US, "%d:%02d", local.hour + extra, local.minute)
  }

  /**
   * 画面に出す時刻どうしの差（ミリ秒、分の単位）。[clock] は分で切り捨てて出すので、時間も切り捨てた時刻の差にする。
   * 経った時間をそのまま切り捨てると、「8:09〜8:30 · 20分」のように時刻と時間が食い違うことがある。
   */
  fun span(
    startMs: Long,
    endMs: Long,
  ): Long = floorToMinute(endMs) - floorToMinute(startMs)

  private fun floorToMinute(ms: Long): Long = ms - Math.floorMod(ms, MINUTE_MS)

  /** 「45分」「2時間」「2時間5分」。1 分に満たなければ「1分未満」。 */
  fun duration(ms: Long): String {
    val minutes = ms / MINUTE_MS
    if (minutes < 1) return "1分未満"
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
      hours == 0L -> "${rest}分"
      rest == 0L -> "${hours}時間"
      else -> "${hours}時間${rest}分"
    }
  }

  /** 「1,234歩」。 */
  fun steps(count: Long): String = String.format(Locale.US, "%,d歩", count)

  /** 「350m」「1.5km」「12km」。 */
  fun distance(meters: Double): String {
    // 丸めたあとの値で書き方を選ぶ。995m を「1000m」と書かないためである
    val tens = (meters / 10).roundToLong() * 10
    if (tens < 1000) return "${tens}m"
    val tenths = (meters / 100).roundToLong()
    if (tenths < 100) return String.format(Locale.US, "%.1fkm", tenths / 10.0)
    return "${(meters / 1000).roundToLong()}km"
  }

  /**
   * 点のできごとを、タイムラインの細い行 1 つずつの時刻と言葉にする。渡した順に並べる。
   * 雨の降り始めのすぐ後にやみが続けば、「17時ごろ 雨（18時ごろまで）」と 1 行にまとめる。
   */
  fun markLines(
    marks: List<TimeMark>,
    date: LocalDate,
    zone: ZoneId,
  ): List<MarkText> {
    val lines = mutableListOf<MarkText>()
    var i = 0
    while (i < marks.size) {
      val mark = marks[i]
      val next = marks.getOrNull(i + 1)
      if (mark is RainMark && mark.kind == RainMarkKind.START && next is RainMark && next.kind == RainMarkKind.STOP) {
        lines += rainSpan(mark.timeMs, next.timeMs, mark.snow, next.snow, date, zone).at(mark.timeMs)
        i += 2
      } else {
        lines += markLine(mark, date, zone).at(mark.timeMs)
        i += 1
      }
    }
    return lines
  }

  /** 点 1 つ。「6:41 日の出」「7:10 起床（6時間30分）」「6時ごろ 雨が降り出す」。 */
  private fun markLine(
    mark: TimeMark,
    date: LocalDate,
    zone: ZoneId,
  ): Words {
    val time = clock(mark.timeMs, date, zone)
    return when (mark) {
      is SleepMark -> {
        when (mark.kind) {
          SleepMarkKind.BED -> Words(time, "就寝")
          SleepMarkKind.WAKE -> Words(time, "起床" + (mark.sleptMs?.let { "（${duration(it)}）" } ?: ""))
        }
      }

      is SunMark -> {
        when (mark.kind) {
          SunMarkKind.SUNRISE -> Words(time, "日の出")
          SunMarkKind.SUNSET -> Words(time, "日の入り")
        }
      }

      is RainMark -> {
        when (mark.kind) {
          RainMarkKind.START -> Words(about(mark.timeMs, date, zone), "${rainWord(mark.snow)}が降り出す")
          RainMarkKind.STOP -> Words(about(mark.timeMs, date, zone), "${rainWord(mark.snow)}がやむ")
          RainMarkKind.SPAN -> rainSpan(mark.timeMs, mark.untilMs, mark.snow, mark.untilSnow, date, zone)
          RainMarkKind.SEEN -> rainSeen(mark, date, zone)
          RainMarkKind.ONGOING -> Words(about(mark.timeMs, date, zone), "${rainWord(mark.snow)}が降っている")
        }
      }
    }
  }

  /**
   * 途中で折り返さない文字列にする。空白を NO-BREAK SPACE に替え、字と字の間に WORD JOINER（U+2060）を挟む。
   * 挟むのは書記素（画面で 1 字に見える単位）の間だけにする。サロゲートペアや、ZWJ でつないだ絵文字・異体字セレクタ・国旗の間に挟むと、字が壊れる。
   */
  fun unbreakable(text: String): String = GRAPHEME.findAll(text.replace(' ', '\u00A0')).joinToString("\u2060") { it.value }

  /**
   * 「17時ごろ 雨（18時ごろまで）」。始まりだけを時刻の列に出す。
   * 「17〜18時ごろ」は幅 52dp の時刻の列に入らず、途中で折り返すためである。
   */
  private fun rainSpan(
    fromMs: Long,
    untilMs: Long,
    fromSnow: Boolean,
    untilSnow: Boolean,
    date: LocalDate,
    zone: ZoneId,
  ): Words {
    val from = hour(fromMs, date, zone)
    val until = hour(untilMs, date, zone)
    // 夏時間の戻りで同じ時が 2 回来る日は、1 時間の雨の始まりと終わりが同じ時の文字列になる
    if (from == until) return Words("${until}時ごろ", rainWord(fromSnow, untilSnow))
    return Words("${from}時ごろ", "${rainWord(fromSnow, untilSnow)}（${until}時ごろまで）")
  }

  /**
   * 降り始めかやみを言い切れない雨。「13時ごろ 雨が降っていた（19時ごろまでは）」。
   * 降っていたと分かる時間だけを書き、降り出した・やんだとは書かない。
   */
  private fun rainSeen(
    mark: RainMark,
    date: LocalDate,
    zone: ZoneId,
  ): Words {
    val word = "${rainWord(mark.snow, mark.untilSnow)}が降っていた"
    val time = about(mark.timeMs, date, zone)
    // 窓の頭の 1 時間だけ分かっている雨や、夏時間の戻りで同じ時の文字列になる雨は、終わりを書かない
    if (mark.untilMs <= mark.timeMs || hour(mark.timeMs, date, zone) == hour(mark.untilMs, date, zone)) return Words(time, word)
    return Words(time, "$word（${hour(mark.untilMs, date, zone)}時ごろまでは）")
  }

  /** 「6時ごろ」。 */
  private fun about(
    timeMs: Long,
    date: LocalDate,
    zone: ZoneId,
  ): String = "${hour(timeMs, date, zone)}時ごろ"

  /** 「雨」「雪」。降り始めとやみで違えば「雨と雪」。 */
  private fun rainWord(vararg snow: Boolean): String =
    when {
      snow.all { it } -> "雪"
      snow.none { it } -> "雨"
      else -> "雨と雪"
    }

  /** 「6」「25」。天気は 1 時間ごとの値なので、分までは書かない。 */
  private fun hour(
    timeMs: Long,
    date: LocalDate,
    zone: ZoneId,
  ): String = clock(timeMs, date, zone).substringBefore(':')

  /** 「12月6日（日）」。 */
  fun date(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日（${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.JAPAN)}）"
}

/** タイムラインの点のできごとの細い行 1 つ。[time] は左の時刻の列に、[label] は縦線の右に出す。 */
data class MarkText(
  /** 点の時刻。降り始めとやみを 1 行にまとめたときは降り始め。 */
  val atMs: Long,
  val time: String,
  val label: String,
) {
  /** 「6:41 日の出」。読み上げとテストに使う。 */
  val text: String get() = "$time $label"
}

/** 点 1 つの時刻の文字と言葉。[MarkText] にする前の形。 */
private data class Words(
  val time: String,
  val label: String,
) {
  fun at(atMs: Long) = MarkText(atMs, time, label)
}
