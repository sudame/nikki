package net.sudame.nikki.tracking

import com.google.android.gms.location.SleepSegmentEvent
import net.sudame.nikki.core.SleepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepWatcherTest {
  @Test
  fun `Sleep API の判定を保存する形に直し、知らない判定は捨てる`() {
    assertEquals(SleepStatus.SUCCESSFUL, SleepWatcher.statusOf(SleepSegmentEvent.STATUS_SUCCESSFUL))
    assertEquals(SleepStatus.MISSING_DATA, SleepWatcher.statusOf(SleepSegmentEvent.STATUS_MISSING_DATA))
    assertEquals(SleepStatus.NOT_DETECTED, SleepWatcher.statusOf(SleepSegmentEvent.STATUS_NOT_DETECTED))
    assertNull(SleepWatcher.statusOf(99))
  }
}
