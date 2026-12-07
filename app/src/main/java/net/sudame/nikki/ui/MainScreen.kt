package net.sudame.nikki.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val TABS = listOf("きょう", "カレンダー", "設定")

/** 「きょう」のタブ。 */
const val TODAY_TAB = 0

/** 許可の一覧（`SetupCard`）がある設定のタブ。 */
const val SETTINGS_TAB = 2

/**
 * 下のタブと、タブごとの画面。
 * 「きょう」のタブを押したら、ほかの日を開いていてもきょうへ戻す（[onToday]）。
 * 「きょう」のタブでほかの日を開いているときは、戻るボタンで直前に見ていた日へ戻る（[onBack]）。きょうを開いているときは、戻るボタンでアプリを閉じる。
 * ほかのタブ（訪れた日の一覧など）から日を開いたときは [returnTab] にそのタブを渡す。「きょう」のタブの戻るボタンで、日をさかのぼらずにそのタブへ戻る（[onReturn]）。
 */
@Composable
fun MainScreen(
  state: UiState,
  tab: Int,
  onTab: (Int) -> Unit,
  onToday: () -> Unit,
  onBack: () -> Unit,
  returnTab: Int? = null,
  onReturn: () -> Unit = {},
  content: @Composable (tab: Int) -> Unit,
) {
  BackHandler(enabled = tab == TODAY_TAB && state.day.date != state.today, onBack = onBack)
  // あとに置いた方が先に受ける
  BackHandler(enabled = tab == TODAY_TAB && returnTab != null, onBack = onReturn)
  Scaffold(
    containerColor = Palette.paper,
    topBar = { Box(Modifier.statusBarsPadding()) },
    bottomBar = {
      BottomTabs(tab) {
        if (it == TODAY_TAB) onToday()
        onTab(it)
      }
    },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) { content(tab) }
  }
}

@Composable
private fun BottomTabs(
  selected: Int,
  onSelect: (Int) -> Unit,
) {
  Column(Modifier.fillMaxWidth().background(Palette.card).navigationBarsPadding()) {
    HorizontalDivider(color = Palette.line)
    Row(Modifier.fillMaxWidth().height(56.dp)) {
      TABS.forEachIndexed { i, label ->
        Column(
          Modifier.weight(1f).height(56.dp).clickable { onSelect(i) },
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
            color = if (i == selected) Palette.stay else Palette.sub,
          )
          Box(
            Modifier
              .padding(top = 4.dp)
              .width(18.dp)
              .height(3.dp)
              .clip(RoundedCornerShape(2.dp))
              .background(if (i == selected) Palette.stay else Palette.card),
          )
        }
      }
    }
  }
}
