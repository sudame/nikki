package net.sudame.nikki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.sudame.nikki.core.MoveMode

/** 日記帳のような生成りの地に、白いカードを並べる。滞在は深い青緑、写真や「いま」は琥珀色。 */
object Palette {
  val paper = Color(0xFFF6F1E7)
  val card = Color.White
  val ink = Color(0xFF2E2A25)
  val sub = Color(0xFF8A8178)
  val faint = Color(0xFFBDB4A8)
  val line = Color(0xFFE4DCCD)
  val stay = Color(0xFF2F5D62)
  val accent = Color(0xFFD9822B)
}

fun MoveMode.color(): Color =
  when (this) {
    MoveMode.WALK -> Color(0xFF5B8C5A)
    MoveMode.RUN -> Color(0xFFC8553D)
    MoveMode.BICYCLE -> Color(0xFF3F7CAC)
    MoveMode.TRAIN -> Color(0xFF7A6C9E)
    MoveMode.BUS -> Color(0xFF9E6C8A)
    MoveMode.CAR -> Color(0xFF6C7F9E)
    MoveMode.VEHICLE -> Color(0xFF7A6C9E)
    MoveMode.UNKNOWN -> Color(0xFFA39A8E)
  }

@Composable
fun NikkiTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme =
      lightColorScheme(
        primary = Palette.stay,
        onPrimary = Color.White,
        secondary = Palette.accent,
        background = Palette.paper,
        surface = Palette.card,
        onSurface = Palette.ink,
        onBackground = Palette.ink,
      ),
    content = content,
  )
}

@Composable
fun Card(
  modifier: Modifier = Modifier,
  content: @Composable ColumnScope.() -> Unit,
) {
  Column(
    modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Palette.card)
      .padding(16.dp),
    content = content,
  )
}
