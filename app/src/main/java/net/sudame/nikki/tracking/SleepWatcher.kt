package net.sudame.nikki.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.SleepSegmentEvent
import com.google.android.gms.location.SleepSegmentRequest
import net.sudame.nikki.core.SleepSegment
import net.sudame.nikki.core.SleepStatus
import net.sudame.nikki.nikki

/**
 * Google Play services の Sleep API に、眠りの区間の知らせを頼む。
 * 登録は再起動やアプリの更新で消えるので、アプリを開いたとき・再起動のあと・更新のあとに登録し直す。
 * 知らせは登録した後の分しか届かない。
 */
object SleepWatcher {
  private const val TAG = "SleepWatcher"

  private val statuses =
    mapOf(
      SleepSegmentEvent.STATUS_SUCCESSFUL to SleepStatus.SUCCESSFUL,
      SleepSegmentEvent.STATUS_MISSING_DATA to SleepStatus.MISSING_DATA,
      SleepSegmentEvent.STATUS_NOT_DETECTED to SleepStatus.NOT_DETECTED,
    )

  fun statusOf(status: Int): SleepStatus? = statuses[status]

  @SuppressLint("MissingPermission")
  fun register(context: Context) {
    val app = context.applicationContext
    if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return
    // 知らせの中身はシステムが書き込むので、変更できる PendingIntent にする
    val intent =
      PendingIntent.getBroadcast(
        app,
        0,
        Intent(app, SleepReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
      )
    try {
      ActivityRecognition
        .getClient(app)
        .requestSleepSegmentUpdates(intent, SleepSegmentRequest(SleepSegmentRequest.SEGMENT_EVENTS_ONLY))
        .addOnFailureListener { Log.w(TAG, "Sleep API に登録できなかった", it) }
    } catch (e: SecurityException) {
      Log.w(TAG, "Sleep API に登録できなかった", e)
    }
  }
}

/** Sleep API が知らせた眠りの区間を保存する。 */
class SleepReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    if (!SleepSegmentEvent.hasEvents(intent)) return
    val events = SleepSegmentEvent.extractEvents(intent)
    val pending = goAsync()
    Thread {
      try {
        events.forEach { event ->
          val status = SleepWatcher.statusOf(event.status) ?: return@forEach
          context.nikki.repository.addSleepSegment(SleepSegment(event.startTimeMillis, event.endTimeMillis, status))
        }
      } catch (e: SQLiteException) {
        // 書けなければ、この知らせは諦める。受信のスレッドで投げるとプロセスごと落ちる
        Log.w("SleepReceiver", "眠りの区間を保存できなかった", e)
      } finally {
        pending.finish()
      }
    }.start()
  }
}
