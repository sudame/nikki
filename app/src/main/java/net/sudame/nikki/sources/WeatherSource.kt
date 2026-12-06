package net.sudame.nikki.sources

import net.sudame.nikki.core.SpotWeather
import net.sudame.nikki.core.WeatherApi
import net.sudame.nikki.core.WeatherSpot
import net.sudame.nikki.core.Weathers
import net.sudame.nikki.data.Repository
import java.time.LocalDate
import java.time.ZoneId

/**
 * 1 日の天気を、保存したものから、なければ Open-Meteo から引く。
 * 過去の天気の API から取ったそろった天気は保存して二度と問わない。予報の API から取った最近の日の天気は値が変わりうるので保存せず、アプリを開いている間だけしばらく覚える。
 */
class WeatherSource(
  private val repository: Repository,
  private val lookup: WeatherLookup,
  private val now: () -> Long = System::currentTimeMillis,
) {
  private class Remembered(
    val atMs: Long,
    val weather: SpotWeather,
  )

  private val memory = mutableMapOf<String, Remembered>()

  /** [date] の [spots] の天気。鍵は [WeatherSpot.key]。引けなかった地点は入らない。 */
  @Synchronized
  fun forDay(
    date: LocalDate,
    today: LocalDate,
    zone: ZoneId,
    spots: List<WeatherSpot>,
  ): Map<String, SpotWeather> {
    val api = Weathers.apiFor(date, today) ?: return emptyMap()
    val found = repository.weather(date, spots).associateBy { it.spot.key }.toMutableMap()
    val nowMs = now()
    memory.entries.removeAll { nowMs - it.value.atMs >= REMEMBER_MS }
    for (spot in spots) {
      if (spot.key in found) continue
      memory[memoryKey(date, api, spot)]?.let { found[spot.key] = it.weather }
    }
    val missing = spots.filter { it.key !in found }
    if (missing.isEmpty()) return found
    val fetched = lookup.fetch(date, zone, missing, api) ?: return found
    for (weather in fetched) {
      if (Weathers.storable(date, today, zone, weather, api)) {
        repository.saveWeather(date, weather)
      } else {
        memory[memoryKey(date, api, weather.spot)] = Remembered(nowMs, weather)
      }
      // 1 日の値も時刻の値もなければ、出すものがない
      if (weather.day != null || weather.hours.isNotEmpty()) found[weather.spot.key] = weather
    }
    return found
  }

  /** 覚えの鍵。日付が変わって問い先の API が移ったら、前の API の値を使わないよう、API も入れる。 */
  private fun memoryKey(
    date: LocalDate,
    api: WeatherApi,
    spot: WeatherSpot,
  ) = "$date|$api|${spot.key}"

  companion object {
    /** 保存しない天気を覚えておく時間。開き直すたびに問い合わせないためで、きょうの天気の移り変わりは追える長さにする。 */
    const val REMEMBER_MS = 30 * 60_000L
  }
}
