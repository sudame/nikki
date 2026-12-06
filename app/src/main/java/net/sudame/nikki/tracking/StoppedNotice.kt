package net.sudame.nikki.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import net.sudame.nikki.MainActivity
import net.sudame.nikki.R

/**
 * 記録を裏で始め直せなかったときに出す通知。押すとアプリが開き、開いた画面から記録を始め直す。
 * 記録が黙って止まり続けないためのもので、日記を書くよう促す通知ではない。
 */
object StoppedNotice {
  private const val CHANNEL_ID = "stopped"
  const val NOTIFICATION_ID = 2

  fun ensureChannel(context: Context) {
    val channel = NotificationChannel(CHANNEL_ID, "記録の停止", NotificationManager.IMPORTANCE_LOW)
    channel.description = "裏で記録を再開できなかったときに出します。開くと再開します"
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
  }

  fun show(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    // 通知の許可がなければ出せない。記録は次にアプリを開いたときに再開する
    if (!manager.areNotificationsEnabled()) return
    val open =
      PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
      )
    val notification =
      Notification
        .Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("記録が止まっています")
        .setContentText("アプリを開くと記録を再開します")
        .setContentIntent(open)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .build()
    try {
      manager.notify(NOTIFICATION_ID, notification)
    } catch (e: SecurityException) {
      Log.w(TAG, "記録の停止を知らせられなかった", e)
    }
  }

  fun clear(context: Context) {
    context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
  }

  private const val TAG = "StoppedNotice"
}
