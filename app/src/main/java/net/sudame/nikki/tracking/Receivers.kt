package net.sudame.nikki.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.util.Log
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import net.sudame.nikki.core.ActivityEvent
import net.sudame.nikki.core.StartTrigger
import net.sudame.nikki.nikki

/** Activity Recognition の知らせを保存し、記録のサービスに伝える。 */
class ActivityReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    val result = ActivityTransitionResult.extractResult(intent) ?: return
    // 動きの知らせは裏から foreground service を始めてよい契機なので、記録が止まっていたらここで始め直す
    Tracker.start(context, StartTrigger.ACTIVITY)
    val pending = goAsync()
    Thread {
      try {
        result.transitionEvents
          .filter { it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER }
          .forEach { event ->
            val kind = Tracker.kindOf(event.activityType) ?: return@forEach
            // 知らせの時刻は起動からの経過時間なので、いまの時刻からさかのぼって Unix 時刻に直す
            val ageMs = (android.os.SystemClock.elapsedRealtimeNanos() - event.elapsedRealTimeNanos) / 1_000_000
            context.nikki.repository.addActivity(ActivityEvent(System.currentTimeMillis() - ageMs, kind))
            Tracker.activity.value = kind
          }
      } catch (e: SQLiteException) {
        // 書けなければ、この知らせは諦める。受信のスレッドで投げるとプロセスごと落ちる
        Log.w("ActivityReceiver", "動きの知らせを保存できなかった", e)
      } finally {
        pending.finish()
      }
    }.start()
  }
}

/**
 * 端末の再起動やアプリの更新のあとに記録を再開する。裏で位置を取る許可（常に許可）があるときだけ始められる。
 * なければ、記録が止まっていると通知で知らせる。
 * Sleep API の登録も消えるので登録し直す。こちらは位置の許可が要らない。
 */
class BootReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
    Tracker.start(context, StartTrigger.BOOT)
    SleepWatcher.register(context)
  }
}
