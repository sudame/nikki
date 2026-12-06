package net.sudame.nikki.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.ServiceCompat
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
  private var promoted = false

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
    client = LocationServices.getFusedLocationProviderClient(this)
  }

  /**
   * foreground に上げてから記録を始める。上げられなければ、落ちずに自分を止めて、止まったことを通知で知らせる。
   *
   * システムが START_STICKY で裏から立ち上げ直したときは、裏から始めてよい契機に当たらず、上げられないことがある。
   * 上げるのを onCreate でなくここで行うのは、失敗したときに戻り値で立ち上げ直しを止められるからである。
   */
  override fun onStartCommand(
    intent: Intent?,
    flags: Int,
    startId: Int,
  ): Int {
    super.onStartCommand(intent, flags, startId)
    if (promoted) return START_STICKY
    val failure = promote()
    if (failure != null) {
      StoppedNotice.show(this, failure)
      // 失敗するまでの間に届いた起動（画面を開いたときなど）は止めない。
      // startForegroundService で届いた起動を、startForeground を呼ばずに止めると落ちるためである
      stopper(this, startId)
      return START_NOT_STICKY
    }
    promoted = true
    running = true
    StoppedNotice.clear(this)
    lifecycleScope.launch {
      withContext(Dispatchers.IO) { nikki.repository.lastPoint() }?.let(recent::addLast)
      Tracker.activity.collect { apply(Tracking.modeFor(it)) }
    }
    // 裏から始めてよい場面で立ち上げ直されたら、そのまま記録を続ける
    return START_STICKY
  }

  /**
   * foreground に上げる。上げられなければ、止まった理由を返す。
   * 位置の許可がないときも、先に上げてから理由を返す。startForegroundService で始めたサービスを、
   * startForeground を呼ばずに止めると落ちるためである。
   */
  private fun promote(): StoppedNotice.Reason? {
    // 許可が足りないために上げられないこともあるので、例外の理由より許可の有無を先に見る
    val reason = if (Tracker.canTrack(this)) StoppedNotice.Reason.NOT_ALLOWED else StoppedNotice.Reason.NO_PERMISSION
    try {
      promoter(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
    } catch (e: IllegalStateException) {
      // 裏から始めてよい契機でない。ForegroundServiceStartNotAllowedException は IllegalStateException の子
      Log.w(TAG, "記録を foreground にできなかった", e)
      return reason
    } catch (e: SecurityException) {
      // 位置の許可がないか、裏にいて常に許可がないので位置の許可が効いていない
      Log.w(TAG, "記録を foreground にできなかった", e)
      return reason
    }
    // アプリがバックグラウンドで制限されているときは、例外にならず黙って foreground にならない
    if (foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION == 0) {
      Log.w(TAG, "記録が foreground にならなかった")
      return reason
    }
    return if (reason == StoppedNotice.Reason.NO_PERMISSION) reason else null
  }

  override fun onDestroy() {
    client.removeLocationUpdates(callback)
    if (promoted) running = false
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

  companion object {
    private const val NOTIFICATION_ID = 1
    private const val TAG = "LocationService"

    /** このプロセスで記録のサービスが foreground で動いているか。プロセスが落ちれば false に戻る。 */
    @Volatile
    var running = false
      @VisibleForTesting internal set

    /** foreground に上げる。テストでは、上げられない場面を作るために差し替える。 */
    @VisibleForTesting
    internal var promoter: (Service, Int, Notification, Int) -> Unit = ServiceCompat::startForeground

    /** 失敗した起動を止める。テストでは、どの起動を止めたかを見るために差し替える。 */
    @VisibleForTesting
    internal var stopper: (Service, Int) -> Unit = { service, startId -> service.stopSelfResult(startId) }
  }
}
