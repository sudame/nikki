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
  fun `選んだ ID を保存し、作り直しても読める`() {
    CalendarChoices(app).save(setOf(1, 42))
    assertEquals(setOf(1L, 42L), CalendarChoices(app).chosen())
  }

  @Test
  fun `何も選ばなかったことと、選んでいないことを分ける`() {
    val choices = CalendarChoices(app)
    choices.save(emptySet())
    assertEquals(emptySet<Long>(), choices.chosen())
    choices.save(null)
    assertEquals(null, choices.chosen())
  }
}
