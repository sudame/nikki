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

  /** 「日の出 6:41 · 起床 7:10（6時間30分）」。渡した順に並べる。点がなければ空。 */
  fun marks(
    marks: List<TimeMark>,
    date: LocalDate,
    zone: ZoneId,
  ): String = marks.joinToString(" · ") { mark(it, date, zone) }

  /** 点 1 つ。「日の出 6:41」「起床 7:10（6時間30分）」。 */
  fun mark(
    mark: TimeMark,
    date: LocalDate,
    zone: ZoneId,
  ): String {
    val time = clock(mark.timeMs, date, zone)
    return when (mark) {
      is SleepMark -> {
        when (mark.kind) {
          SleepMarkKind.BED -> "就寝 $time"
          SleepMarkKind.WAKE -> "起床 $time" + (mark.sleptMs?.let { "（${duration(it)}）" } ?: "")
        }
      }

      is SunMark -> {
        when (mark.kind) {
          SunMarkKind.SUNRISE -> "日の出 $time"
          SunMarkKind.SUNSET -> "日の入り $time"
        }
      }
    }
  }

  /**
   * 途中で折り返さない文字列にする。空白を NO-BREAK SPACE に替え、字と字の間に WORD JOINER（U+2060）を挟む。
   * 挟むのは書記素（画面で 1 字に見える単位）の間だけにする。サロゲートペアや、ZWJ でつないだ絵文字・異体字セレクタ・国旗の間に挟むと、字が壊れる。
   */
  fun unbreakable(text: String): String = GRAPHEME.findAll(text.replace(' ', '\u00A0')).joinToString("\u2060") { it.value }

  /** 「12月6日（日）」。 */
  fun date(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日（${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.JAPAN)}）"
}
