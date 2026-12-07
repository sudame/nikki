package net.sudame.nikki.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.sudame.nikki.core.AutoPlace
import net.sudame.nikki.core.Format
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.PlaceVisit
import net.sudame.nikki.core.PlaceVisits
import net.sudame.nikki.core.ShownOnly
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** 訪れた日の画面で押したときの動き。 */
class VisitsActions(
  val onBack: () -> Unit,
  val onMonth: (YearMonth) -> Unit,
  val onDate: (LocalDate) -> Unit,
  /** 一覧を貼り付ける文字を、端末のクリップボードに入れる。 */
  val onCopy: (String) -> Unit,
  val onRename: (String) -> Unit,
  val onDelete: () -> Unit,
)

/**
 * 名前付きの場所を訪れた日を、月ごとに並べる。各日は日付・曜日・最初に着いた時刻と最後に出た時刻。
 * 月の見出しに訪れた日数を出し、前の月・次の月へ移れる。日付を押すと、その日のタイムラインを開く。
 * 名前の変更と削除も、この画面から行う。
 */
@Composable
fun PlaceVisitsScreen(
  place: KnownPlace,
  fetchedName: ShownOnly?,
  placeNamesLoaded: Boolean,
  state: VisitsState,
  today: LocalDate,
  zone: ZoneId,
  actions: VisitsActions,
) {
  var editing by remember { mutableStateOf(false) }
  val fetched = fetchedName?.forScreen
  val month = state.month
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          "‹ 場所の一覧",
          fontSize = 14.sp,
          color = Palette.sub,
          modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = actions.onBack).padding(vertical = 8.dp, horizontal = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
          "名前を変える",
          fontSize = 13.sp,
          color = Palette.sub,
          modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { editing = true }.padding(vertical = 8.dp, horizontal = 4.dp),
        )
      }
    }
    item {
      Column(Modifier.padding(horizontal = 4.dp)) {
        Text(placeTitle(place, fetched, placeNamesLoaded), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
        if (place.name.isBlank() && fetched != null) GoogleMapsAttribution()
      }
    }
    item { MonthBar(month, YearMonth.from(today), actions.onMonth) }
    item {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(
          if ((state.loading && state.visits.isEmpty()) ||
            state.failed
          ) {
            "　"
          } else {
            "${state.visits.size}日"
          },
          fontSize = 16.sp,
          fontWeight = FontWeight.Bold,
          color = Palette.ink,
        )
        Text("  30分以上いた日", fontSize = 12.sp, color = Palette.faint, modifier = Modifier.weight(1f))
        if (state.visits.isNotEmpty()) {
          // 本人が付けた名前だけを入れる。Places API から引いた施設の名前は、端末の外へ持ち出さない
          val text = PlaceVisits.text(month, place.name.ifBlank { null }, state.visits)
          Text(
            "コピー",
            fontSize = 13.sp,
            color = Palette.sub,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { actions.onCopy(text) }.padding(vertical = 6.dp, horizontal = 4.dp),
          )
        }
      }
    }
    item {
      when {
        state.failed -> {
          Card { Text("読み込めませんでした。開き直すと読み直します。", fontSize = 14.sp, color = Palette.sub) }
        }

        state.visits.isNotEmpty() -> {
          VisitList(state, zone, actions.onDate)
        }

        state.loading -> {
          Card { Text("読み込んでいます…", fontSize = 14.sp, color = Palette.sub) }
        }

        else -> {
          Card { Text("この月に訪れた日はありません。", fontSize = 14.sp, color = Palette.sub) }
        }
      }
    }
  }
  if (editing) {
    PlaceDialog(
      place,
      // 引いた名前を欄に入れるが、変えずに保存しても名前は保存しない（PlaceEdits.rename）
      place.name.ifBlank { fetched.orEmpty() },
      onDismiss = { editing = false },
      onRename = actions.onRename,
      onDelete = actions.onDelete,
    )
  }
}

/** 「‹ 2026年12月 ›」。次の月は今月で止める。 */
@Composable
private fun MonthBar(
  month: YearMonth,
  thisMonth: YearMonth,
  onMonth: (YearMonth) -> Unit,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(
      "‹",
      fontSize = 28.sp,
      color = Palette.ink,
      modifier = Modifier.clip(CircleShape).clickable { onMonth(month.minusMonths(1)) }.padding(horizontal = 16.dp),
    )
    Text(
      "${month.year}年${month.monthValue}月",
      fontSize = 17.sp,
      color = Palette.ink,
      textAlign = TextAlign.Center,
      modifier = Modifier.weight(1f),
    )
    val canNext = month.isBefore(thisMonth)
    Text(
      "›",
      fontSize = 28.sp,
      color = if (canNext) Palette.ink else Palette.line,
      modifier = Modifier.clip(CircleShape).clickable(enabled = canNext) { onMonth(month.plusMonths(1)) }.padding(horizontal = 16.dp),
    )
  }
}

@Composable
private fun VisitList(
  state: VisitsState,
  zone: ZoneId,
  onDate: (LocalDate) -> Unit,
) {
  Card {
    state.visits.forEachIndexed { i, visit ->
      if (i > 0) HorizontalDivider(color = Palette.line)
      // いま続いている滞在は、最後の点の時刻を出た時刻にしない。日付では決めない（4 時を過ぎた残業中は、前の日の行が続いている）。
      // 最後の点がその場所のものでなければ、もう出ている
      val ongoing = visit.leaveMs == state.lastPointMs && AutoPlace.isOngoing(visit.leaveMs, state.nowMs)
      val leave = if (ongoing) "" else Format.clock(visit.leaveMs, visit.date, zone)
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onDate(visit.date) }.padding(vertical = 10.dp),
      ) {
        Text(
          "${visit.date.dayOfMonth}日（${PlaceVisits.weekday(visit.date)}）",
          fontSize = 15.sp,
          color = Palette.ink,
          modifier = Modifier.weight(1f),
        )
        Text("${Format.clock(visit.arriveMs, visit.date, zone)}〜$leave", fontSize = 14.sp, color = Palette.sub)
      }
    }
  }
}
