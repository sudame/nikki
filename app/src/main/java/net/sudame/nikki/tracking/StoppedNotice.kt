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
 * 記録を始められなかったときに出す通知。押すとアプリが開く。
 * 裏から始められなかっただけなら、開いた画面から記録を始め直す。位置の許可が足りないときは、許可の一覧を開く。
 * 記録が黙って止まり続けないためのもので、日記を書くよう促す通知ではない。
 */
object StoppedNotice {
  private const val CHANNEL_ID = "stopped"
  const val NOTIFICATION_ID = 2

  /** これが付いた起動では、許可の一覧（設定のタブ）を開く。 */
  const val EXTRA_OPEN_SETUP = "net.sudame.nikki.OPEN_SETUP"

  /** 題はどの理由でも同じにする。折り畳んだ表示で切れても「止まっています」が読めるように短く保つ。 */
  const val TITLE = "記録が止まっています"

  /** 止まった理由。理由によって、通知の本文と押したときに開く画面を変える。 */
  enum class Reason(
    val text: String,
  ) {
    /** 裏から foreground service を始めてよい場面でなかった。アプリを開けば再開する。 */
    NOT_ALLOWED("アプリを開くと記録を再開します"),

    /** 位置の許可がない、または「おおよそ」に下げられた。許可し直すまで再開しない。 */
    NO_PERMISSION("位置の許可がありません。押すと許可の一覧を開きます"),
  }

  fun ensureChannel(context: Context) {
    val channel = NotificationChannel(CHANNEL_ID, "記録の停止", NotificationManager.IMPORTANCE_LOW)
    channel.description = "記録を始められなかったときに出します"
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
  }

  fun show(
    context: Context,
    reason: Reason,
  ) {
    val manager = context.getSystemService(NotificationManager::class.java)
    // 通知の許可がなければ出せない。記録は次にアプリを開いたときに再開する
    if (!manager.areNotificationsEnabled()) return
    // 開いている画面があれば、その上に重ねず、その画面に知らせを渡す
    val intent =
      Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(EXTRA_OPEN_SETUP, reason == Reason.NO_PERMISSION)
    // 理由ごとに別の PendingIntent にする。同じ番号だと、先に作った方の中身が使い回される
    val open = PendingIntent.getActivity(context, reason.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notification =
      Notification
        .Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(TITLE)
        .setContentText(reason.text)
        // 本文が 1 行に収まらなくても、広げれば全部読めるようにする
        .setStyle(Notification.BigTextStyle().bigText(reason.text))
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
