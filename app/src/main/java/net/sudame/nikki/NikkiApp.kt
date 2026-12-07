package net.sudame.nikki

import android.app.Application
import android.content.Context
import android.util.Log
import net.sudame.nikki.core.RailNetwork
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import net.sudame.nikki.sources.CalendarChoices
import net.sudame.nikki.sources.CalendarSource
import net.sudame.nikki.sources.ExerciseSource
import net.sudame.nikki.sources.JevClient
import net.sudame.nikki.sources.PhotoSource
import net.sudame.nikki.sources.PlaceNamer
import net.sudame.nikki.sources.PlacesClient
import net.sudame.nikki.sources.SleepSource
import net.sudame.nikki.sources.StepSource
import net.sudame.nikki.sources.TimelineImporter
import net.sudame.nikki.sources.WeatherClient
import net.sudame.nikki.sources.WeatherSource
import net.sudame.nikki.tracking.Tracker
import java.io.IOException

class NikkiApp : Application() {
  val repository by lazy { Repository(Db(this)) }
  val steps by lazy { StepSource(this) }
  val sleep by lazy { SleepSource(this) }
  val exercise by lazy { ExerciseSource(this) }
  val photos by lazy { PhotoSource(this) }
  val calendar by lazy { CalendarSource(this) }
  val calendarChoices by lazy { CalendarChoices(this) }
  val places by lazy { PlacesClient(this, BuildConfig.MAPS_API_KEY) }
  val placeNamer by lazy { PlaceNamer(this, repository, places, JevClient(BuildConfig.TYPESAFE_API_KEY)) }
  val importer by lazy { TimelineImporter(repository) }
  val weather by lazy { WeatherSource(repository, WeatherClient()) }

  /** 電車の路線を推測するための、同梱した鉄道データ。読めなければ null で、路線を推測しない。 */
  val railways: RailNetwork? by lazy {
    try {
      assets.open(RAIL_ASSET).use(RailNetwork::read)
    } catch (e: IOException) {
      Log.w("NikkiApp", "鉄道データを読めなかった", e)
      null
    }
  }

  override fun onCreate() {
    super.onCreate()
    Tracker.ensureChannel(this)
  }
}

/** `scripts/rail_data.py` が書き出す鉄道データ。 */
private const val RAIL_ASSET = "rail.bin"

val Context.nikki: NikkiApp
  get() = applicationContext as NikkiApp
