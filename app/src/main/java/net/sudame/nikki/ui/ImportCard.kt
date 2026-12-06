package net.sudame.nikki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** Google マップのタイムラインを取り込むカード。過去の日にも、場所と移動のタイムラインが並ぶようになる。 */
@Composable
fun ImportCard(
  state: ImportState,
  onPick: () -> Unit,
) {
  Card(Modifier.padding(top = 12.dp)) {
    Text("Google マップのタイムラインを取り込む", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
    Text(
      "端末の「設定」→「位置情報」→「位置情報サービス」→「タイムライン」→「タイムライン データをエクスポート」で書き出した JSON を選んでください。" +
        "nikki が記録を始める前の日にも、場所と移動が並びます。取り込み直すと、前に取り込んだ分と入れ替わります。",
      fontSize = 12.sp,
      color = Palette.sub,
      lineHeight = 18.sp,
      modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
    )
    when {
      state.running -> {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.stay, trackColor = Palette.line)
        Text(
          String.format(Locale.US, "取り込んでいます（%,d 区間）", state.segments),
          fontSize = 12.sp,
          color = Palette.sub,
          modifier = Modifier.padding(top = 6.dp),
        )
      }

      else -> {
        Text(
          "ファイルを選ぶ",
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
          color = Palette.card,
          modifier =
            Modifier
              .clip(RoundedCornerShape(20.dp))
              .background(Palette.stay)
              .clickable(onClick = onPick)
              .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        state.message?.let { Text(it, fontSize = 13.sp, color = Palette.ink, modifier = Modifier.padding(top = 10.dp)) }
      }
    }
  }
}
