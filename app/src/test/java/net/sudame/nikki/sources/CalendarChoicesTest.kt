package net.sudame.nikki.sources

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CalendarChoicesTest {
  private val app: Application = ApplicationProvider.getApplicationContext()

  @Test
  fun `まだ選んでいなければ null を返す`() {
    assertEquals(null, CalendarChoices(app).chosen())
  }

  @Test
  fun `選んだカレンダーの鍵を保存し、作り直しても読める`() {
    CalendarChoices(app).save(setOf("鍵1", "鍵2"))
    assertEquals(setOf("鍵1", "鍵2"), CalendarChoices(app).chosen())
  }

  @Test
  fun `何も選ばなかったことと、選んでいないことを分ける`() {
    val choices = CalendarChoices(app)
    choices.save(emptySet())
    assertEquals(emptySet<String>(), choices.chosen())
    choices.save(null)
    assertEquals(null, choices.chosen())
  }
}
