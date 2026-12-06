package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 設定の画面の「データの出典」。Open-Meteo の帰属とライセンスを出す。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class PlacesDataSourcesTest {
  @get:Rule
  val compose = createComposeRule()

  private fun show() {
    compose.setScreen {
      PlacesScreen(
        places = listOf(FakeDays.known("自宅")),
        placeNames = emptyMap(),
        placeNamesLoaded = true,
        onRename = { _, _ -> },
        onDelete = {},
        header = {},
      )
    }
    compose.onNode(hasScrollAction()).performScrollToNode(hasText("データの出典"))
  }

  @Test
  fun dataSourcesNameOpenMeteoAndItsLicence() {
    show()

    compose.onNodeWithText("Open-Meteo.com（https://open-meteo.com/）", substring = true).assertIsDisplayed()
    compose.onNodeWithText("CC BY 4.0", substring = true).assertIsDisplayed()
    compose.onNodeWithText("小数 2 桁（約 1km）に丸めた座標", substring = true).assertIsDisplayed()
  }

  @Test
  fun dataSourcesScreenshot() {
    show()

    compose.onRoot().captureRoboImage("places/places_data_sources.png")
  }
}
