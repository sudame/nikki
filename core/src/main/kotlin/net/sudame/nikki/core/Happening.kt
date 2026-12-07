package net.sudame.nikki.core

/**
 * できごと。足どり（[Trace]）の上に重なり、いくつあってもよい。
 * 予定（[CalendarEvent]）、運動（[Exercise]）、就寝・起床（[SleepMark]）、日の出・日の入り（[SunMark]）、雨の降り始めとやみ（[RainMark]）、写真（[Photo]）、一言（[Note]）がある。
 * 点のできごとは [startMs] と [endMs] が同じ。
 * できごとは足どりを指さない。どの足どりに添えるか、どの行の上下に並べるかは画面の側で決める（[TimelineRows]）。
 */
sealed interface Happening {
  val startMs: Long
  val endMs: Long
}

/**
 * 時刻だけを持つ点のできごと。就寝・起床（[SleepMark]）、日の出・日の入り（[SunMark]）、雨の降り始めとやみ（[RainMark]）。
 * 画面では行の中に入れず、時刻と短い言葉だけの細い行として 1 つずつ、時刻の順にタイムラインに並べる（[TimelineRows]・[Format.markLines]）。行を割らない。
 */
sealed interface TimeMark : Happening {
  val timeMs: Long
  override val startMs: Long get() = timeMs
  override val endMs: Long get() = timeMs
}

/** 端末の写真 1 枚。撮った時刻の点のできごと。位置は写真に残っているときだけ入る。 */
data class Photo(
  val id: Long,
  val takenMs: Long,
  val latitude: Double? = null,
  val longitude: Double? = null,
) : Happening {
  override val startMs: Long get() = takenMs
  override val endMs: Long get() = takenMs
}

/**
 * 一言。点のできごとで、時刻を 2 つ持つ。
 * [atMs] は指す時刻で、タイムラインのこの時刻に置く。滞在のシートから書いたら、その滞在の始まりの時刻になる。
 * 足どりの区切り方が変わっても、指す時刻を含む足どりに添えて見せる。
 * [writtenMs] は書いた時刻で、記録として残す。書いた時刻を残し始める前の一言では分からないので null。
 */
data class Note(
  val id: Long,
  val atMs: Long,
  val writtenMs: Long?,
  val text: String,
) : Happening {
  override val startMs: Long get() = atMs
  override val endMs: Long get() = atMs
}
