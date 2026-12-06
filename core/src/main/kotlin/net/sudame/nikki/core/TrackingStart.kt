package net.sudame.nikki.core

/** 記録のサービスを始めようとする契機。 */
enum class StartTrigger {
  /** アプリの画面を開いた。画面が見えているので、foreground service を始めてよい。 */
  APP_OPENED,

  /** 端末の再起動かアプリの更新。裏から始めてよい契機だが、位置を取るには常に許可が要る。 */
  BOOT,

  /** Activity Recognition の動きの知らせ。裏から始めてよい契機だが、位置を取るには常に許可が要る。 */
  ACTIVITY,
}

enum class StartAction {
  /** 記録のサービスを始める。 */
  START,

  /** 始められないので、記録が止まっていると通知で知らせる。 */
  NOTIFY_STOPPED,

  NONE,
}

/**
 * 記録のサービスを始めるかどうか。
 *
 * Android 14 以降は、位置の foreground service を裏から始めると、常に許可（ACCESS_BACKGROUND_LOCATION）がない限り
 * SecurityException になる。裏から始めてよい契機（再起動の知らせや Activity Recognition の知らせ）でも同じである。
 * そのため、裏の契機では常に許可があるときだけ始める。
 */
object TrackingStart {
  fun decide(
    trigger: StartTrigger,
    running: Boolean,
    location: Boolean,
    background: Boolean,
  ): StartAction =
    when {
      running || !location -> StartAction.NONE

      trigger == StartTrigger.APP_OPENED || background -> StartAction.START

      // 動きの知らせは何度も来るので、常に許可を選ばなかった人にそのたび知らせない
      trigger == StartTrigger.ACTIVITY -> StartAction.NONE

      else -> StartAction.NOTIFY_STOPPED
    }
}
