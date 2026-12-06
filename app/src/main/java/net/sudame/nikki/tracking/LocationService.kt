package net.sudame.nikki.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Looper
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sudame.nikki.MainActivity
import net.sudame.nikki.R
import net.sudame.nikki.core.LocationPoint
import net.sudame.nikki.core.Tracking
import net.sudame.nikki.core.TrackingMode
import net.sudame.nikki.nikki

/** 位置を記録し続けるサービス。止まっている間は間隔を粗くして電池を抑える。 */
class LocationService : LifecycleService() {
  private lateinit var client: FusedLocationProviderClient
  private var mode: TrackingMode? = null

  /** 止まったかどうかを見るための直近の点。[Tracking.REST_AFTER_MS] より前の点も 1 つ残す。 */
  private val recent = ArrayDeque<LocationPoint>()

  private val callback =
    object : LocationCallback() {
      override fun onLocationResult(result: LocationResult) {
        result.locations.forEach(::record)
      }
    }

  override fun onCreate() {
    super.onCreate()
    startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
    client = LocationServices.getFusedLocationProviderClient(this)
    lifecycleScope.launch {
      withContext(Dispatchers.IO) { nikki.repository.lastPoint() }?.let(recent::addLast)
      Tracker.activity.collect { apply(Tracking.modeFor(it)) }
    }
  }

  override fun onStartCommand(
    intent: Intent?,
    flags: Int,
    startId: Int,
  ): Int {
    super.onStartCommand(intent, flags, startId)
    return START_STICKY
  }

  override fun onDestroy() {
    client.removeLocationUpdates(callback)
    super.onDestroy()
  }

  private fun record(location: Location) {
    val point = LocationPoint(location.time, location.latitude, location.longitude, location.accuracy)
    lifecycleScope.launch(Dispatchers.IO) { nikki.repository.addPoint(point) }
    mode?.let { current -> apply(Tracking.next(current, recent.toList(), point, Tracker.activity.value)) }
    recent.addLast(point)
    // REST_AFTER_MS より前の点は、いちばん新しい 1 つだけ残す
    while (recent.size >= 2 && recent[1].timeMs <= point.timeMs - Tracking.REST_AFTER_MS) recent.removeFirst()
  }

  @SuppressLint("MissingPermission")
  private fun apply(next: TrackingMode) {
    if (next == mode) return
    if (!Tracker.canTrack(this)) {
      stopSelf()
      return
    }
    mode = next
    client.removeLocationUpdates(callback)
    val priority = if (next.highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
    val request =
      LocationRequest
        .Builder(priority, next.intervalMs)
        .setMinUpdateIntervalMillis(next.intervalMs / 2)
        .build()
    client.requestLocationUpdates(request, callback, Looper.getMainLooper())
  }

  private fun notification(): Notification {
    val open =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
      )
    return Notification
      .Builder(this, Tracker.CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle("きょうを記録しています")
      .setContentIntent(open)
      .setOngoing(true)
      .build()
  }

  private companion object {
    const val NOTIFICATION_ID = 1
  }
}
