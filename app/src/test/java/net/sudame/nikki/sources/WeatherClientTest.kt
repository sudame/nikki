package net.sudame.nikki.sources

import net.sudame.nikki.core.WeatherApi
import net.sudame.nikki.core.WeatherSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WeatherClientTest {
  private val zone = ZoneId.of("Asia/Tokyo")
  private val date = LocalDate.of(2026, 12, 6)
  private val home = WeatherSpot.of(35.0, 139.0)
  private val office = WeatherSpot.of(35.2, 139.2)

  /** [date] の [hour] 時（東京）の Unix 時刻の秒。 */
  private fun sec(
    hour: Int,
    on: LocalDate = date,
  ): Long = on.atStartOfDay(zone).toEpochSecond() + hour * 3600L

  /** 0 時から翌日の 23 時までの 48 時刻分の応答。[temperatures] の先頭から順に入れる。 */
  private fun item(
    temperatures: List<String> = (0 until 48).map { "$it.5" },
    dailyMax: String = "15.2",
  ): String {
    val times = (0 until 48).map { sec(it) }
    val codes = (0 until 48).map { 3 }
    return """
      {"latitude":35.0,"longitude":139.0,
       "hourly":{"time":$times,"temperature_2m":$temperatures,"weather_code":$codes},
       "daily":{"time":[${sec(0)},${sec(0, date.plusDays(1))}],"weather_code":[61,3],"temperature_2m_max":[$dailyMax,10.0],"temperature_2m_min":[2.1,1.0]}}
      """.trimIndent()
  }

  @Test
  fun `丸めた座標と、翌日までの日付を送る`() {
    val url = WeatherClient.url(date, zone, listOf(home, office), WeatherApi.ARCHIVE)
    assertTrue(url, url.startsWith("https://archive-api.open-meteo.com/v1/archive?"))
    assertTrue(url, url.contains("latitude=35.00%2C35.20&longitude=139.00%2C139.20"))
    assertTrue(url, url.contains("start_date=2026-12-06&end_date=2026-12-07"))
    assertTrue(url, url.contains("timezone=Asia%2FTokyo"))
    assertTrue(url, url.contains("timeformat=unixtime"))
    assertTrue(WeatherClient.url(date, zone, listOf(home), WeatherApi.FORECAST).startsWith("https://api.open-meteo.com/v1/forecast?"))
  }

  @Test
  fun `地点が 1 つなら応答はオブジェクトで、4 時から翌 4 時までの時刻を取る`() {
    val weather = WeatherClient.parse(item(), date, zone, listOf(home))!!.single()
    assertEquals(home, weather.spot)
    assertEquals(61, weather.day!!.code)
    assertEquals(15.2, weather.day!!.maxC, 0.0)
    assertEquals(2.1, weather.day!!.minC, 0.0)
    assertEquals(24, weather.hours.size)
    assertEquals(sec(4) * 1000, weather.hours.first().timeMs)
    assertEquals(4.5, weather.hours.first().temperatureC, 0.0)
    assertEquals(sec(27) * 1000, weather.hours.last().timeMs)
  }

  @Test
  fun `地点が 2 つ以上なら応答は地点の順の配列`() {
    val result = WeatherClient.parse("[${item()},${item(dailyMax = "9.9")}]", date, zone, listOf(home, office))!!
    assertEquals(listOf(home, office), result.map { it.spot })
    assertEquals(9.9, result[1].day!!.maxC, 0.0)
  }

  @Test
  fun `欠けた値は飛ばし、1 日の値が欠けていれば出さない`() {
    val temperatures = (0 until 48).map { if (it == 5) "null" else "1.0" }
    val weather = WeatherClient.parse(item(temperatures, dailyMax = "null"), date, zone, listOf(home))!!.single()
    assertNull(weather.day)
    assertEquals(23, weather.hours.size)
  }

  @Test
  fun `問い合わせた時点と対象の日で時差が違っても、対象の日の値を取る`() {
    // 冬に夏の日を問うと、Open-Meteo は問い合わせた時点の時差（+1 時間）で 0 時を数える
    val berlin = ZoneId.of("Europe/Berlin")
    val summer = LocalDate.of(2026, 7, 1)
    val offset = 3600L
    val midnight = summer.atStartOfDay(java.time.ZoneOffset.ofTotalSeconds(offset.toInt())).toEpochSecond()
    val times = (0 until 48).map { midnight + it * 3600L }
    val body =
      """
      {"utc_offset_seconds":$offset,
       "hourly":{"time":$times,"temperature_2m":${times.map { 20.0 }},"weather_code":${times.map { 1 }}},
       "daily":{"time":[$midnight,${midnight + 86_400}],"weather_code":[1,2],"temperature_2m_max":[28.0,25.0],"temperature_2m_min":[15.0,14.0]}}
      """.trimIndent()
    val weather = WeatherClient.parse(body, summer, berlin, listOf(home))!!.single()
    assertEquals(28.0, weather.day!!.maxC, 0.0)
    // 4 時から翌 4 時までの 24 時刻がそろう
    assertEquals(24, weather.hours.size)
  }

  @Test
  fun `形が崩れていたら null`() {
    assertNull(WeatherClient.parse("not json", date, zone, listOf(home)))
    // 地点の数が合わない
    assertNull(WeatherClient.parse("[${item()}]", date, zone, listOf(home, office)))
    // 欄がなければ、何もない天気
    val empty = WeatherClient.parse("{}", date, zone, listOf(home))!!.single()
    assertNull(empty.day)
    assertTrue(empty.hours.isEmpty())
  }
}
