package net.sudame.nikki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.sp

/** 画面のテストで使う端末の大きさ。縦に長くして、1 日の行がなるべく 1 枚に収まるようにする。 */
const val SCREEN_QUALIFIERS = "w360dp-h1320dp-xhdpi"

/** 地図の代わりの灰色の枠。テストでは Google マップを描かない。 */
@Composable
fun MapPlaceholder(modifier: Modifier) {
  Box(modifier.background(Color(0xFFD9DED8)), contentAlignment = Alignment.Center) {
    Text("地図（テストでは描かない）", fontSize = 12.sp, color = Palette.sub)
  }
}

/** アプリと同じテーマと地の色で、地図を差し替えて [content] を描く。 */
fun ComposeContentTestRule.setScreen(content: @Composable () -> Unit) {
  setContent { ScreenContent(content) }
}

/** [setScreen] の中身。`StateRestorationTester` のように、自分で描き始めるときに使う。 */
@Composable
fun ScreenContent(content: @Composable () -> Unit) {
  NikkiTheme {
    CompositionLocalProvider(LocalMapStandIn provides { MapPlaceholder(it) }) {
      Box(Modifier.fillMaxSize().background(Palette.paper)) { content() }
    }
  }
}

/** ボタンを押しても何もしない操作。押したことを確かめたいテストでは、自分で作る。 */
val noTodayActions =
  TodayActions(
    onPrev = {},
    onNext = {},
    onRow = {},
    onDayNote = {},
    onToggleEvents = {},
    onDate = {},
    onYearsAgoShown = {},
    setup = SetupActions({}, {}, {}, {}, {}, {}, {}, {}, {}),
  )
