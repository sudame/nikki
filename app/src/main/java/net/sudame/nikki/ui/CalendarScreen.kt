package net.sudame.nikki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

private val WEEKDAYS = listOf("日", "月", "火", "水", "木", "金", "土")

/** 月のカレンダー。日ごとの歩数を色の濃さで、写真と一言を印で見せる。 */
@Composable
fun CalendarScreen(
  state: UiState,
  onMonth: (YearMonth) -> Unit,
  onDate: (LocalDate) -> Unit,
) {
  val month = state.month
  val thisMonth = YearMonth.from(state.today)
  Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "‹",
        fontSize = 28.sp,
        color = Palette.ink,
        modifier =
          Modifier
            .clip(CircleShape)
            .clickable {
              onMonth(month.month.minusMonths(1))
            }.padding(horizontal = 16.dp),
      )
      Text(
        "${month.month.year}年${month.month.monthValue}月",
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.ink,
        textAlign = TextAlign.Center,
        modifier = Modifier.weight(1f),
      )
      val canNext = month.month.isBefore(thisMonth)
      Text(
        "›",
        fontSize = 28.sp,
        color = if (canNext) Palette.ink else Palette.line,
        modifier = Modifier.clip(CircleShape).clickable(enabled = canNext) { onMonth(month.month.plusMonths(1)) }.padding(horizontal = 16.dp),
      )
    }
    val total = month.days.values.sumOf { it.steps }
    val walked = month.days.values.count { it.steps > 0 }
    Text(
      if (walked > 0) "この月 %,d 歩 · 1 日平均 %,d 歩".format(Locale.US, total, total / walked) else "　",
      fontSize = 13.sp,
      color = Palette.sub,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )

    Card {
      Row {
        WEEKDAYS.forEachIndexed { i, label ->
          Text(
            label,
            fontSize = 11.sp,
            color = if (i == 0) Palette.accent else Palette.sub,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
          )
        }
      }
      Spacer(Modifier.height(6.dp))
      val offset =
        month.month
          .atDay(1)
          .dayOfWeek
          .let { if (it == DayOfWeek.SUNDAY) 0 else it.value }
      val cells = List(offset) { null } + (1..month.month.lengthOfMonth()).map { month.month.atDay(it) }
      val max = (month.days.values.maxOfOrNull { it.steps } ?: 0L).coerceAtLeast(1L)
      cells.chunked(7).forEach { week ->
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 2.dp)) {
          (0 until 7).forEach { i ->
            val date = week.getOrNull(i)
            Box(Modifier.weight(1f).aspectRatio(0.8f)) {
              if (date != null) {
                DayCell(date, state, max, onDate)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DayCell(
  date: LocalDate,
  state: UiState,
  maxSteps: Long,
  onDate: (LocalDate) -> Unit,
) {
  val summary = state.month.days[date]
  val future = date.isAfter(state.today)
  val steps = summary?.steps ?: 0L
  val ratio = steps.toFloat() / maxSteps
  val selected = date == state.day.date
  Column(
    Modifier
      .fillMaxSize()
      .clip(RoundedCornerShape(10.dp))
      .background(if (steps > 0) Palette.accent.copy(alpha = 0.08f + 0.5f * ratio) else Palette.paper)
      .clickable(enabled = !future) { onDate(date) }
      .padding(4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      date.dayOfMonth.toString(),
      fontSize = 13.sp,
      fontWeight = if (selected || date == state.today) FontWeight.Bold else FontWeight.Normal,
      color = if (future) Palette.line else Palette.ink,
    )
    if (steps > 0) {
      Text(
        if (steps >= 1000) "%.1fk".format(Locale.US, steps / 1000.0) else steps.toString(),
        fontSize = 10.sp,
        color = Palette.ink,
      )
    }
    Spacer(Modifier.weight(1f))
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
      if ((summary?.photos ?: 0) > 0) Box(Modifier.size(5.dp).clip(CircleShape).background(Palette.stay))
      if (date in state.month.notedDays) Box(Modifier.size(5.dp).clip(CircleShape).background(Palette.ink))
    }
  }
}
