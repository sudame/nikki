package net.sudame.nikki

import android.app.Application
import android.content.Context
import net.sudame.nikki.data.Db
import net.sudame.nikki.data.Repository
import net.sudame.nikki.sources.JevClient
import net.sudame.nikki.sources.PhotoSource
import net.sudame.nikki.sources.PlaceNamer
import net.sudame.nikki.sources.PlacesClient
import net.sudame.nikki.sources.StepSource
import net.sudame.nikki.sources.TimelineImporter
import net.sudame.nikki.tracking.Tracker

class NikkiApp : Application() {
  val repository by lazy { Repository(Db(this)) }
  val steps by lazy { StepSource(this) }
  val photos by lazy { PhotoSource(this) }
  val places by lazy { PlacesClient(this, BuildConfig.MAPS_API_KEY) }
  val placeNamer by lazy { PlaceNamer(this, repository, places, JevClient(BuildConfig.TYPESAFE_API_KEY)) }
  val importer by lazy { TimelineImporter(repository) }

  override fun onCreate() {
    super.onCreate()
    Tracker.ensureChannel(this)
  }
}

val Context.nikki: NikkiApp
  get() = applicationContext as NikkiApp
