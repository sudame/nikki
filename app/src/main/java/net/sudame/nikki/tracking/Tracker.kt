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
   * 記録を始める。裏から呼ばれて foreground service を始められないとき（画面を離れた直後など）は、
   * 次に画面を開いたときに始め直すので、何もしない。
   */
  fun start(context: Context) {
    if (!canTrack(context)) return
    try {
      ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))
    } catch (e: IllegalStateException) {
      // ForegroundServiceStartNotAllowedException は IllegalStateException の子
      Log.w(TAG, "記録を始められなかった", e)
      return
    } catch (e: SecurityException) {
      Log.w(TAG, "記録を始められなかった", e)
      return
    }
    watchActivity(context)
  }

  private const val TAG = "Tracker"

  fun ensureChannel(context: Context) {
    val channel = NotificationChannel(CHANNEL_ID, "記録中の表示", NotificationManager.IMPORTANCE_MIN)
    channel.description = "位置を記録している間に出る表示です"
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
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
