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
  val sleep: () -> Unit,
  val exercise: () -> Unit,
  val calendar: () -> Unit,
)

/**
 * 記録に要る許可の一覧。そろっていない項目だけ、押すと許可を求める。
 * 「きょう」の画面では上の 3 つが欠けているときだけ出し、設定の画面ではいつも出す。
 */
@Composable
fun SetupCard(
  setup: Setup,
  actions: SetupActions,
) {
  Card {
    Text("記録の許可", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
    Text(
      "上の 3 つがそろうと、あとは放っておくだけで 1 日が記録されます。断った許可は、押すとアプリの設定が開きます。",
      fontSize = 12.sp,
      color = Palette.sub,
      modifier = Modifier.padding(bottom = 8.dp),
    )
    Item("位置", "どこにいたかを記録します", setup.location, enabled = true, actions.location)
    Item("位置（常に許可）", "画面を閉じていても記録します。設定で「常に許可」を選んでください", setup.background, setup.location, actions.background)
    Item("通知", "記録中であることを通知欄に出します", setup.notifications, enabled = true, actions.notifications)
    Item("身体活動", "止まっている間は記録を休み、電池を抑えます。眠った時刻も記録します", setup.activity, enabled = true, actions.activity)
    if (setup.photosPartial) {
      Item("写真", "選んだ写真だけを許可しています。押すと選び直せます", granted = false, enabled = true, actions.photos, label = "選び直す")
    } else {
      Item("写真", "撮った写真をタイムラインに並べます", setup.photos, enabled = true, actions.photos)
    }
    if (setup.stepsAvailable) {
      Item("歩数", "Health Connect の歩数を区間ごとに出します。取り込んだ過去の日の歩数も読みます", setup.steps, enabled = true, actions.steps)
      Item("睡眠", "Health Connect の睡眠から、就寝と起床の時刻をタイムラインに出します", setup.sleep, enabled = true, actions.sleep)
      Item("運動", "Health Connect の運動の種類と時刻をタイムラインに出します。経路は読みません", setup.exercise, enabled = true, actions.exercise)
    }
    Item("カレンダー", "端末のカレンダーの予定を、その時刻にいた場所に添えます。読むだけで、書き換えも保存もしません", setup.calendar, enabled = true, actions.calendar)
  }
}

@Composable
private fun Item(
  title: String,
  detail: String,
  granted: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
  label: String = "許可する",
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
        label,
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
