package net.sudame.nikki.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 地図の代わりに描くもの。null（アプリではいつも null）なら Google マップを描く。
 * Maps SDK は Robolectric の上で描けないので、画面のテストで差し替える。
 * 受け取る Modifier には、地図の大きさと角の丸めが入っている。
 */
val LocalMapStandIn = staticCompositionLocalOf<(@Composable (Modifier) -> Unit)?> { null }
