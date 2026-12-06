package net.sudame.nikki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class SetupActions(
  val location: () -> Unit,
  val background: () -> Unit,
  val notifications: () -> Unit,
  val activity: () -> Unit,
  val photos: () -> Unit,
  val steps: () -> Unit,
)

/** 記録に要る許可の一覧。そろっていない項目だけ、押すと許可を求める。 */
@Composable
fun SetupCard(
  setup: Setup,
  actions: SetupActions,
) {
  Card {
    Text("記録を始める準備", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
    Text("そろうと、あとは放っておくだけで 1 日が記録されます。", fontSize = 12.sp, color = Palette.sub, modifier = Modifier.padding(bottom = 8.dp))
    Item("位置", "どこにいたかを記録します", setup.location, enabled = true, actions.location)
    Item("位置（常に許可）", "画面を閉じていても記録します。設定で「常に許可」を選んでください", setup.background, setup.location, actions.background)
    Item("通知", "記録中であることを通知欄に出します", setup.notifications, enabled = true, actions.notifications)
    Item("身体活動", "止まっている間は記録を休み、電池を抑えます", setup.activity, enabled = true, actions.activity)
    Item("写真", "撮った写真をタイムラインに並べます", setup.photos, enabled = true, actions.photos)
    if (setup.stepsAvailable) Item("歩数", "Health Connect の歩数を区間ごとに出します", setup.steps, enabled = true, actions.steps)
  }
}

@Composable
private fun Item(
  title: String,
  detail: String,
  granted: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, fontSize = 14.sp, color = Palette.ink, fontWeight = FontWeight.Bold)
      Text(detail, fontSize = 12.sp, color = Palette.sub)
    }
    if (granted) {
      Text("✓", fontSize = 18.sp, color = Palette.stay, modifier = Modifier.padding(horizontal = 12.dp))
    } else {
      Text(
        "許可する",
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = if (enabled) Palette.card else Palette.faint,
        modifier =
          Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (enabled) Palette.stay else Palette.line)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
      )
    }
  }
}
