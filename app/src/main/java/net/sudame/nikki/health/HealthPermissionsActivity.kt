package net.sudame.nikki.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.sudame.nikki.ui.NikkiTheme
import net.sudame.nikki.ui.Palette

/** Health Connect の権限の画面から開く、歩数・睡眠・運動を何に使うかの説明。 */
class HealthPermissionsActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      NikkiTheme {
        Column(
          Modifier
            .fillMaxSize()
            .background(Palette.paper)
            .safeDrawingPadding()
            .padding(24.dp),
        ) {
          Text("歩数・睡眠・運動の使いみち", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.ink)
          Text(
            "nikki は、Health Connect の歩数を読んで、1 日のタイムラインの区間ごとに何歩歩いたかを出します。" +
              "睡眠の記録からは、就寝と起床の時刻をタイムラインに出します。" +
              "運動の記録からは、種類と時刻と題名だけを読んでタイムラインに出します。経路は読みません。" +
              "どれも端末の外には送らず、書き込みもしません。",
            fontSize = 15.sp,
            color = Palette.ink,
            lineHeight = 22.sp,
            modifier = Modifier.padding(top = 12.dp),
          )
        }
      }
    }
  }
}
