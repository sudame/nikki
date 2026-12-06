package net.sudame.nikki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackingStartTest {
  private fun decide(
    trigger: StartTrigger,
    running: Boolean = false,
    location: Boolean = true,
    background: Boolean = true,
  ) = TrackingStart.decide(trigger, running, location, background)

  @Test
  fun `記録が動いていれば、どの契機でも何もしない`() {
    StartTrigger.entries.forEach { assertEquals(StartAction.NONE, decide(it, running = true)) }
  }

  @Test
  fun `位置の許可がなければ、どの契機でも何もしない`() {
    StartTrigger.entries.forEach { assertEquals(StartAction.NONE, decide(it, location = false, background = false)) }
  }

  @Test
  fun `画面を開いたら、常に許可がなくても始める`() {
    assertEquals(StartAction.START, decide(StartTrigger.APP_OPENED))
    assertEquals(StartAction.START, decide(StartTrigger.APP_OPENED, background = false))
  }

  @Test
  fun `再起動のあとは、常に許可があれば始め、なければ止まっていると知らせる`() {
    assertEquals(StartAction.START, decide(StartTrigger.BOOT))
    assertEquals(StartAction.NOTIFY_STOPPED, decide(StartTrigger.BOOT, background = false))
  }

  @Test
  fun `動きの知らせでは、常に許可があるときだけ始め、なければ黙る`() {
    assertEquals(StartAction.START, decide(StartTrigger.ACTIVITY))
    assertEquals(StartAction.NONE, decide(StartTrigger.ACTIVITY, background = false))
  }
}
