package net.sudame.nikki.sources

import androidx.test.core.app.ApplicationProvider
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.SpotWeather
import net.sudame.nikki.core.WeatherApi
import net.sudame.nikki.core.WeatherSpot
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WeatherSourceTest {
  private val zone = ZoneId.of("Asia/Tokyo")
  private val today = LocalDate.of(2026, 12, 6)
  private val repository = Repository(Db(ApplicationProvider.getApplicationContext(), name = null))
  private val home = WeatherSpot.of(35.0, 139.0)
  private val office = WeatherSpot.of(35.2, 139.2)

  /** 問われた地点と API を覚え、[answer] を返す偽物。 */
  private class FakeLookup(
    var answer: (List<WeatherSpot>) -> List<SpotWeather>?,
  ) : WeatherLookup {
    val calls = mutableListOf<Pair<List<String>, WeatherApi>>()

    override fun fetch(
      date: LocalDate,
      zone: ZoneId,
      spots: List<WeatherSpot>,
      api: WeatherApi,
    ): List<SpotWeather>? {
      calls += spots.map { it.key } to api
      return answer(spots)
    }
  }

  private fun full(
    spot: WeatherSpot,
    date: LocalDate,
  ): SpotWeather {
    val start =
      date
        .atTime(4, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    return SpotWeather(spot, DayWeather(3, 12.0, 4.0), (0 until 24).map { HourWeather(start + it * 3_600_000L, 8.0, 3) })
  }

  @Test
  fun `過ぎた日の天気は保存し、二度目は問わない`() {
    val date = today.minusDays(30)
    val lookup = FakeLookup { spots -> spots.map { full(it, date) } }
    val source = WeatherSource(repository, lookup)

    val first = source.forDay(date, today, zone, listOf(home, office))
    assertEquals(setOf(home.key, office.key), first.keys)
    assertEquals(listOf(listOf(home.key, office.key) to WeatherApi.ARCHIVE), lookup.calls)

    // アプリを開き直しても（新しい WeatherSource でも）、保存した天気を使う
    val again = WeatherSource(repository, lookup).forDay(date, today, zone, listOf(home, office))
    assertEquals(1, lookup.calls.size)
    assertEquals(24, again.getValue(home.key).hours.size)
    assertEquals(12.0, again.getValue(office.key).day!!.maxC, 0.0)
  }

  @Test
  fun `保存していない地点だけを問う`() {
    val date = today.minusDays(30)
    repository.saveWeather(date, full(home, date))
    val lookup = FakeLookup { spots -> spots.map { full(it, date) } }

    WeatherSource(repository, lookup).forDay(date, today, zone, listOf(home, office))
    assertEquals(listOf(listOf(office.key) to WeatherApi.ARCHIVE), lookup.calls)
  }

  @Test
  fun `きょうの天気は保存せず、しばらくだけ覚える`() {
    var now = 0L
    val lookup = FakeLookup { spots -> spots.map { full(it, today) } }
    val source = WeatherSource(repository, lookup) { now }

    source.forDay(today, today, zone, listOf(home))
    source.forDay(today, today, zone, listOf(home))
    assertEquals(1, lookup.calls.size)
    assertEquals(WeatherApi.FORECAST, lookup.calls.single().second)
    assertTrue(repository.weather(today, listOf(home)).isEmpty())

    now += WeatherSource.REMEMBER_MS
    source.forDay(today, today, zone, listOf(home))
    assertEquals(2, lookup.calls.size)
  }

  @Test
  fun `予報の API から取った 2 日から 7 日前の天気は保存せず、しばらくだけ覚える`() {
    for (daysAgo in 2L..7L) {
      val date = today.minusDays(daysAgo)
      var now = 0L
      val lookup = FakeLookup { spots -> spots.map { full(it, date) } }
      val source = WeatherSource(repository, lookup) { now }

      source.forDay(date, today, zone, listOf(home))
      source.forDay(date, today, zone, listOf(home))
      assertEquals(listOf(listOf(home.key) to WeatherApi.FORECAST), lookup.calls)
      assertTrue(repository.weather(date, listOf(home)).isEmpty())

      // 覚えた分が切れたら問い直す。のちに過去の天気の API に移ったら、その値を保存する
      now += WeatherSource.REMEMBER_MS
      source.forDay(date, today, zone, listOf(home))
      assertEquals(2, lookup.calls.size)
    }
  }

  @Test
  fun `予報の API の日だったものも、8 日前になれば過去の天気の API から取って保存する`() {
    val date = today.minusDays(7)
    val lookup = FakeLookup { spots -> spots.map { full(it, date) } }
    WeatherSource(repository, lookup).forDay(date, today, zone, listOf(home))
    assertTrue(repository.weather(date, listOf(home)).isEmpty())

    val later = today.plusDays(1)
    WeatherSource(repository, lookup).forDay(date, later, zone, listOf(home))
    assertEquals(WeatherApi.ARCHIVE, lookup.calls.last().second)
    assertEquals(1, repository.weather(date, listOf(home)).size)
    // 保存したので、もう問わない
    WeatherSource(repository, lookup).forDay(date, later, zone, listOf(home))
    assertEquals(2, lookup.calls.size)
  }

  @Test
  fun `日付が変わって問い先が過去の天気の API に移ったら、覚えた予報の値を使わずに問い直して保存する`() {
    val date = today.minusDays(7)
    val lookup = FakeLookup { spots -> spots.map { full(it, date) } }
    // 同じ WeatherSource で、覚えた分が切れないうちに日付が変わる
    val source = WeatherSource(repository, lookup) { 0L }

    source.forDay(date, today, zone, listOf(home))
    source.forDay(date, today.plusDays(1), zone, listOf(home))
    assertEquals(listOf(WeatherApi.FORECAST, WeatherApi.ARCHIVE), lookup.calls.map { it.second })
    assertEquals(1, repository.weather(date, listOf(home)).size)
  }

  @Test
  fun `欠けた天気は保存しない`() {
    val date = today.minusDays(30)
    val lookup = FakeLookup { spots -> spots.map { full(it, date).copy(day = null) } }
    val result = WeatherSource(repository, lookup).forDay(date, today, zone, listOf(home))
    // 時刻の天気は出す
    assertEquals(24, result.getValue(home.key).hours.size)
    assertTrue(repository.weather(date, listOf(home)).isEmpty())
  }

  @Test
  fun `値が何もない地点は出さない`() {
    val lookup = FakeLookup { spots -> spots.map { SpotWeather(it, null, emptyList()) } }
    assertTrue(WeatherSource(repository, lookup).forDay(today, today, zone, listOf(home)).isEmpty())
  }

  @Test
  fun `問い合わせに失敗したら、保存した分だけを返す`() {
    val date = today.minusDays(30)
    repository.saveWeather(date, full(home, date))
    val lookup = FakeLookup { null }
    val result = WeatherSource(repository, lookup).forDay(date, today, zone, listOf(home, office))
    assertEquals(setOf(home.key), result.keys)
  }

  @Test
  fun `まだ来ていない日は問わない`() {
    val lookup = FakeLookup { error("問わないはず") }
    assertTrue(WeatherSource(repository, lookup).forDay(today.plusDays(1), today, zone, listOf(home)).isEmpty())
    assertTrue(lookup.calls.isEmpty())
  }

  @Test
  fun `保存し直すと時刻の天気を入れ替える`() {
    val date = today.minusDays(30)
    repository.saveWeather(date, full(home, date))
    repository.saveWeather(date, full(home, date).let { it.copy(hours = it.hours.take(3)) })
    assertEquals(
      3,
      repository
        .weather(date, listOf(home))
        .single()
        .hours.size,
    )
    // 1 日の値がなければ保存しない
    repository.saveWeather(date.minusDays(1), full(home, date).copy(day = null))
    assertTrue(repository.weather(date.minusDays(1), listOf(home)).isEmpty())
  }
}
