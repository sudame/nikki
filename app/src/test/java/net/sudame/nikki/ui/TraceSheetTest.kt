package net.sudame.nikki.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.sudame.nikki.core.PlaceCandidate
import net.sudame.nikki.core.PlaceEdit
import net.sudame.nikki.core.RankedCandidate
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.TraceRow
import net.sudame.nikki.sources.PlaceName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 滞在のシートで候補を押したときの保存のしかた。
 * Places API の規約で、施設の名前は本人の名前として保存しない。保存するのは場所 ID だけにする。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)
class TraceSheetTest {
  @get:Rule
  val compose = createComposeRule()

  private val shop = PlaceCandidate(ShownOnly("喫茶みほん"), 35.71, 139.79, placeId = "p1", type = "カフェ")
  private val park = PlaceCandidate(ShownOnly("みほん公園"), 35.711, 139.791, placeId = "p2", type = "公園")
  private val candidates = CandidatesState(list = listOf(RankedCandidate(shop, 40.0), RankedCandidate(park, 120.0)))
  private val row = TraceRow(FakeDays.cafe)

  /** 開いた時点の名前は、Google の施設名（自動で付いた名前）とする。 */
  private val autoName = PlaceName(ShownOnly("見本の店"), fromGoogle = true)

  /** 保存を押したときに渡された内容。保存していなければ空。 */
  private val saved = mutableListOf<PlaceEdit?>()

  private fun open() {
    compose.setScreen { Sheet() }
  }

  @Composable
  private fun Sheet() {
    TraceSheet(row, autoName, candidates, FakeDays.date, FakeDays.zone, onDismiss = {}) { place, _ -> saved += place }
  }

  private fun nameField() = compose.onNode(hasSetTextAction() and hasText("この場所の名前"))

  private fun save() {
    compose.onNodeWithText("保存").performClick()
  }

  @Test
  fun pickingCandidateSavesOnlyPlaceId() {
    open()

    compose.onNodeWithText("喫茶みほん").performClick()
    save()

    assertEquals(listOf(PlaceEdit("", "p1", separate = false)), saved)
  }

  /** 1 文字変えてから候補の名前に戻しても、施設の名前を本人の名前として保存しない。 */
  @Test
  fun editingBackToCandidateNameSavesOnlyPlaceId() {
    open()

    compose.onNodeWithText("喫茶みほん").performClick()
    nameField().performTextReplacement("喫茶みほ")
    nameField().performTextReplacement("喫茶みほん")
    save()

    assertEquals(listOf(PlaceEdit("", "p1", separate = false)), saved)
  }

  @Test
  fun typingOwnNameAfterPickingSavesThatName() {
    open()

    compose.onNodeWithText("喫茶みほん").performClick()
    nameField().performTextReplacement("いつもの喫茶店")
    save()

    assertEquals(listOf(PlaceEdit("いつもの喫茶店", null, separate = false)), saved)
  }

  /** 開いた時点の名前は Google の施設名のこともある。候補を押してから戻しても、何も保存しない。 */
  @Test
  fun editingBackToOpenedNameSavesNothing() {
    open()

    compose.onNodeWithText("みほん公園").performClick()
    nameField().performTextReplacement("見本の店")
    save()

    assertEquals(listOf<PlaceEdit?>(null), saved)
  }

  /** 前に押した候補とは別の候補を押したあと、前の候補の名前に打ち直しても、施設の名前を本人の名前として保存しない。 */
  @Test
  fun typingAnotherCandidateNameSavesItsPlaceId() {
    open()

    compose.onNodeWithText("喫茶みほん").performClick()
    compose.onNodeWithText("みほん公園").performClick()
    nameField().performTextReplacement("喫茶みほん")
    save()

    assertEquals(listOf(PlaceEdit("", "p1", separate = false)), saved)
  }

  /**
   * アプリと同じく、押した行のシートを開く（MainActivity の openRow）。
   * 画面を作り直すとシートは閉じる。そのあと別の滞在のシートを開いても、前の滞在で押した候補や欄の文字を持ち込まない。
   */
  @Test
  fun recreationDoesNotCarrySheetToAnotherStay() {
    val state = FakeDays.state(FakeDays.normalDay)
    val restoration = StateRestorationTester(compose)
    restoration.setContent {
      ScreenContent {
        var openRow by remember { mutableStateOf<TraceRow?>(null) }
        TodayScreen(state, noTodayActions.copy(onRow = { openRow = it }))
        openRow?.let { open ->
          TraceSheet(open, state.day.names[open.startMs], candidates, state.day.date, state.zone, onDismiss = { openRow = null }) { place, _ ->
            saved += place
            openRow = null
          }
        }
      }
    }

    compose.onNodeWithText("喫茶こもれび").performClick()
    compose.onNodeWithText("喫茶みほん").performClick()
    restoration.emulateSavedInstanceStateRestore()
    compose.onNodeWithText("みなみ台駅").performClick()

    nameField().assert(hasText("みなみ台駅"))
    save()
    assertEquals(listOf<PlaceEdit?>(null), saved)
  }

  /**
   * 画面を作り直したあと、同じ滞在のシートを開き直すと、押した候補が欄と一緒に戻る。
   * 候補が読み込めなくても、欄に残った施設の名前を本人の名前として保存しない。
   */
  @Test
  fun recreationRestoresPickedCandidateForSameStay() {
    val state = FakeDays.state(FakeDays.normalDay)
    var shown by mutableStateOf(candidates)
    val restoration = StateRestorationTester(compose)
    restoration.setContent {
      ScreenContent {
        var openRow by remember { mutableStateOf<TraceRow?>(null) }
        TodayScreen(state, noTodayActions.copy(onRow = { openRow = it }))
        openRow?.let { open ->
          TraceSheet(open, state.day.names[open.startMs], shown, state.day.date, state.zone, onDismiss = { openRow = null }) { place, _ ->
            saved += place
            openRow = null
          }
        }
      }
    }

    compose.onNodeWithText("喫茶こもれび").performClick()
    compose.onNodeWithText("喫茶みほん").performClick()
    restoration.emulateSavedInstanceStateRestore()
    shown = CandidatesState(failed = true)
    compose.onNodeWithText("喫茶こもれび").performClick()

    nameField().assert(hasText("喫茶みほん"))
    save()
    assertEquals(listOf(PlaceEdit("", "p1", separate = false)), saved)
  }

  @Test
  fun emptyNameSavesNoPlace() {
    open()

    nameField().performTextReplacement("")
    save()

    assertNull(saved.single())
  }

  /** 候補を押すと欄に名前が入り、その候補に印が付く。シートは別の窓に出るので、画面全体を撮る。 */
  @OptIn(ExperimentalRoborazziApi::class)
  @Test
  fun pickedCandidateIsMarked() {
    open()

    compose.onNodeWithText("喫茶みほん").performClick()

    nameField().assert(hasText("喫茶みほん"))
    compose.onNodeWithText("✓").assertExists()
    compose.waitForIdle()
    captureScreenRoboImage("today/today_stay_sheet_picked.png")
  }
}
