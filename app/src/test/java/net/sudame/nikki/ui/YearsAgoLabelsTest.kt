package net.sudame.nikki.ui

import net.sudame.nikki.core.DayStay
import net.sudame.nikki.core.KnownPlace
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.core.Stay
import net.sudame.nikki.core.YearsAgoGlance
import net.sudame.nikki.sources.PlaceName
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class YearsAgoLabelsTest {
  private fun entry(
    startMs: Long,
    place: KnownPlace? = null,
  ): DayStay {
    val p = LocationPoint(startMs, 35.0, 139.0, 10f)
    return DayStay(Stay(startMs, startMs + 3_600_000L, 35.0, 139.0, listOf(p)), place, 0)
  }

  private val glance =
    YearsAgoGlance(
      1,
      LocalDate.of(2025, 12, 6),
      listOf(entry(100, KnownPlace(1, "見本の図書館", 35.0, 139.0)), entry(200), entry(300)),
      emptyList(),
    )

  @Test
  fun `名前を引き終えるまでは、名前のまだない滞在を「…」で示す`() {
    val names = mapOf(200L to PlaceName(ShownOnly("見本の公園"), fromGoogle = true))
    assertEquals(listOf("見本の図書館", "見本の公園", "…"), yearsAgoLabels(glance, names, named = false))
  }

  @Test
  fun `引き終えても名前のない滞在は出さない`() {
    val names = mapOf(200L to PlaceName(ShownOnly("見本の公園"), fromGoogle = true))
    assertEquals(listOf("見本の図書館", "見本の公園"), yearsAgoLabels(glance, names, named = true))
  }

  @Test
  fun `同じ名前の滞在は 1 回だけ出す`() {
    val names = mapOf(200L to PlaceName(ShownOnly("見本の図書館"), fromGoogle = true), 300L to PlaceName(ShownOnly("見本の公園"), fromGoogle = true))
    assertEquals(listOf("見本の図書館", "見本の公園"), yearsAgoLabels(glance, names, named = true))
  }

  @Test
  fun `本人が付けた名前は、引く前から出す`() {
    assertEquals(listOf("見本の図書館", "…", "…"), yearsAgoLabels(glance, emptyMap(), named = false))
  }
}
