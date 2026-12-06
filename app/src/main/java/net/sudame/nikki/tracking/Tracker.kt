package net.sudame.nikki.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.flow.MutableStateFlow
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.StartAction
import net.sudame.nikki.core.StartTrigger
import net.sudame.nikki.core.TrackingStart

/** 位置の記録を始める。必要な許可がなければ何もしない。 */
object Tracker {
  const val CHANNEL_ID = "tracking"

  /** Activity Recognition が最後に知らせた動き。記録のサービスはこれを見て間隔を変える。 */
  val activity = MutableStateFlow<ActivityKind?>(null)

  private val types =
    mapOf(
      DetectedActivity.STILL to ActivityKind.STILL,
      DetectedActivity.WALKING to ActivityKind.WALKING,
      DetectedActivity.RUNNING to ActivityKind.RUNNING,
      DetectedActivity.ON_BICYCLE to ActivityKind.ON_BICYCLE,
      DetectedActivity.IN_VEHICLE to ActivityKind.IN_VEHICLE,
    )

  fun kindOf(type: Int): ActivityKind? = types[type]

  fun canTrack(context: Context): Boolean = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

  fun canTrackInBackground(context: Context): Boolean = canTrack(context) && granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

  /**
   * 記録を始める。始めるかどうかは契機と許可で決める（[TrackingStart]）。
   * 裏の契機で始められなかったときは、記録が止まっていると通知で知らせる。押すとアプリが開き、そこで始め直す。
   */
  fun start(
    context: Context,
    trigger: StartTrigger,
  ) {
    // 画面を開いたら、そこで始め直すので、止まっていた知らせは消す
    if (trigger == StartTrigger.APP_OPENED) StoppedNotice.clear(context)
    when (TrackingStart.decide(trigger, LocationService.running, canTrack(context), canTrackInBackground(context))) {
      StartAction.START -> if (!startService(context) && trigger != StartTrigger.APP_OPENED) StoppedNotice.show(context, StoppedNotice.Reason.NOT_ALLOWED)
      StartAction.NOTIFY_STOPPED -> StoppedNotice.show(context, StoppedNotice.Reason.NOT_ALLOWED)
      StartAction.NONE -> Unit
    }
  }

  private fun startService(context: Context): Boolean {
    try {
      ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))
    } catch (e: IllegalStateException) {
      // 裏から始めてよい契機でないとき。ForegroundServiceStartNotAllowedException は IllegalStateException の子
      Log.w(TAG, "記録を始められなかった", e)
      return false
    } catch (e: SecurityException) {
      Log.w(TAG, "記録を始められなかった", e)
      return false
    }
    watchActivity(context)
    return true
  }

  private const val TAG = "Tracker"

  fun ensureChannel(context: Context) {
    val channel = NotificationChannel(CHANNEL_ID, "記録中の表示", NotificationManager.IMPORTANCE_MIN)
    channel.description = "位置を記録している間に出る表示です"
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    StoppedNotice.ensureChannel(context)
  }

  @SuppressLint("MissingPermission")
  private fun watchActivity(context: Context) {
    if (!granted(context, Manifest.permission.ACTIVITY_RECOGNITION)) return
    val transitions =
      types.keys.map {
        ActivityTransition
          .Builder()
          .setActivityType(it)
          .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
          .build()
      }
    // 知らせの中身はシステムが書き込むので、変更できる PendingIntent にする
    val intent =
      PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ActivityReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
      )
    ActivityRecognition.getClient(context).requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), intent)
  }

  private fun granted(
    context: Context,
    permission: String,
  ) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
