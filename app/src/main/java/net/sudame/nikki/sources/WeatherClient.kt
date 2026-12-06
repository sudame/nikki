package net.sudame.nikki.sources

import android.util.Log
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.DayWeather
import net.sudame.nikki.core.HourWeather
import net.sudame.nikki.core.SpotWeather
import net.sudame.nikki.core.WeatherApi
import net.sudame.nikki.core.WeatherSpot
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 天気を引くもの。テストでは偽物に差し替える。 */
fun interface WeatherLookup {
  /** [date] の [spots] の天気を、地点の順に返す。引けなければ null。 */
  fun fetch(
    date: LocalDate,
    zone: ZoneId,
    spots: List<WeatherSpot>,
    api: WeatherApi,
  ): List<SpotWeather>?
}

/**
 * Open-Meteo で天気を引く。キーは要らない。非商用なら無料で使え、データは CC BY 4.0 で、表示する場所に出典を添える。
 * 送るのは小数 2 桁（約 1km）に丸めた座標と日付と時刻帯だけで、細かい位置や名前は送らない。
 */
class WeatherClient : WeatherLookup {
  override fun fetch(
    date: LocalDate,
    zone: ZoneId,
    spots: List<WeatherSpot>,
    api: WeatherApi,
  ): List<SpotWeather>? {
    if (spots.isEmpty()) return emptyList()
    val body = request(url(date, zone, spots, api)) ?: return null
    return parse(body, date, zone, spots)
  }

  private fun request(url: String): String? {
    val connection = URL(url).openConnection() as HttpURLConnection
    return try {
      connection.connectTimeout = CONNECT_TIMEOUT_MS
      connection.readTimeout = READ_TIMEOUT_MS
      val code = connection.responseCode
      if (code != HttpURLConnection.HTTP_OK) {
        Log.w(TAG, "Open-Meteo が $code を返した")
        return null
      }
      connection.inputStream.bufferedReader().use { it.readText() }
    } catch (e: IOException) {
      Log.w(TAG, "Open-Meteo に問い合わせられなかった", e)
      null
    } finally {
      connection.disconnect()
    }
  }

  companion object {
    private const val TAG = "WeatherClient"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    private const val ARCHIVE = "https://archive-api.open-meteo.com/v1/archive"

    /**
     * 問い合わせの URL。4 時区切りの日は翌日の夜中にかかるので、翌日の分も頼む。
     * 時刻は夏時間でもずれないよう Unix 時刻で受け取る。
     */
    fun url(
      date: LocalDate,
      zone: ZoneId,
      spots: List<WeatherSpot>,
      api: WeatherApi,
    ): String {
      val base = if (api == WeatherApi.ARCHIVE) ARCHIVE else FORECAST
      val params =
        listOf(
          "latitude" to spots.joinToString(",") { it.key.substringBefore(',') },
          "longitude" to spots.joinToString(",") { it.key.substringAfter(',') },
          "start_date" to date.toString(),
          "end_date" to date.plusDays(1).toString(),
          "hourly" to "temperature_2m,weather_code",
          "daily" to "weather_code,temperature_2m_max,temperature_2m_min",
          "timezone" to zone.id,
          "timeformat" to "unixtime",
        )
      return base + "?" + params.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
    }

    /**
     * 応答を地点ごとの天気にする。地点が 1 つなら応答はオブジェクト、2 つ以上なら地点の順の配列で返る。
     * 値の欠けた時刻は飛ばし、1 日の値が欠けていれば [SpotWeather.day] を null にする。形が崩れていれば null。
     */
    fun parse(
      body: String,
      date: LocalDate,
      zone: ZoneId,
      spots: List<WeatherSpot>,
    ): List<SpotWeather>? =
      runCatching {
        val trimmed = body.trimStart()
        val items =
          if (trimmed.startsWith("[")) {
            val array = JSONArray(trimmed)
            (0 until array.length()).map { array.getJSONObject(it) }
          } else {
            listOf(JSONObject(trimmed))
          }
        if (items.size != spots.size) return null
        val from = DayClock.startOf(date, zone)
        val to = DayClock.endOf(date, zone)
        spots.zip(items) { spot, item -> SpotWeather(spot, dayOf(item, date, zone), hoursOf(item, from, to)) }
      }.getOrNull()

    private fun hoursOf(
      item: JSONObject,
      fromMs: Long,
      toMs: Long,
    ): List<HourWeather> {
      val hourly = item.optJSONObject("hourly") ?: return emptyList()
      val times = hourly.optJSONArray("time") ?: return emptyList()
      val temperatures = hourly.optJSONArray("temperature_2m") ?: return emptyList()
      val codes = hourly.optJSONArray("weather_code") ?: return emptyList()
      return (0 until times.length()).mapNotNull { i ->
        val timeMs = times.optLong(i, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.times(1000) ?: return@mapNotNull null
        if (timeMs !in fromMs until toMs) return@mapNotNull null
        val temperature = numberAt(temperatures, i) ?: return@mapNotNull null
        val code = numberAt(codes, i)?.toInt() ?: return@mapNotNull null
        HourWeather(timeMs, temperature, code)
      }
    }

    private fun dayOf(
      item: JSONObject,
      date: LocalDate,
      zone: ZoneId,
    ): DayWeather? {
      val daily = item.optJSONObject("daily") ?: return null
      val times = daily.optJSONArray("time") ?: return null
      // Open-Meteo は 1 日の値の 0 時を、問い合わせた時点の時差で数える。夏時間の前後で対象の日と時差が違っても合うよう、応答の時差を使う
      val offset = item.optInt("utc_offset_seconds", Int.MIN_VALUE)
      val midnight =
        if (offset == Int.MIN_VALUE) {
          date.atStartOfDay(zone).toEpochSecond()
        } else {
          date.atStartOfDay(ZoneOffset.ofTotalSeconds(offset)).toEpochSecond()
        }
      val index = (0 until times.length()).firstOrNull { times.optLong(it) == midnight } ?: return null
      val code = daily.optJSONArray("weather_code")?.let { numberAt(it, index) } ?: return null
      val max = daily.optJSONArray("temperature_2m_max")?.let { numberAt(it, index) } ?: return null
      val min = daily.optJSONArray("temperature_2m_min")?.let { numberAt(it, index) } ?: return null
      return DayWeather(code.toInt(), max, min)
    }

    /** 配列の [index] の数。null や数でない値なら null。 */
    private fun numberAt(
      array: JSONArray,
      index: Int,
    ): Double? {
      if (index >= array.length() || array.isNull(index)) return null
      return (array.opt(index) as? Number)?.toDouble()?.takeIf { it.isFinite() }
    }
  }
}
