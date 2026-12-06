package net.sudame.nikki.tracking

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.common.internal.safeparcel.SafeParcelableSerializer
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionEvent
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import net.sudame.nikki.core.StartTrigger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocationServiceTest {
  private val app: Application = ApplicationProvider.getApplicationContext()
  private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))

  @After
  fun restore() {
    LocationService.promoter = ServiceCompat::startForeground
    LocationService.running = false
    LocationService.stopper = { service, startId -> service.stopSelfResult(startId) }
  }

  private fun grantLocation() = shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

  private fun stoppedNotice(): Notification? = notifications.getNotification(StoppedNotice.NOTIFICATION_ID)

  private fun stoppedNoticeShown() = stoppedNotice() != null

  /** 出ている止まった知らせの本文と、押したときに許可の一覧を開くか。題はどの理由でも同じことも確かめる。 */
  private fun stoppedNoticeContent(): Pair<String?, Boolean> {
    val notice = checkNotNull(stoppedNotice())
    assertEquals("記録が止まっています", notice.extras.getString(Notification.EXTRA_TITLE))
    // 広げたときにも本文が全部出る
    assertEquals(notice.extras.getString(Notification.EXTRA_TEXT), notice.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
    val opened = shadowOf(notice.contentIntent).savedIntent
    return notice.extras.getString(Notification.EXTRA_TEXT) to opened.getBooleanExtra(StoppedNotice.EXTRA_OPEN_SETUP, false)
  }

  @Test
  fun `裏から foreground に上げられなければ、落ちずに自分を止めて知らせる`() {
    grantLocation()
    LocationService.promoter = { _, _, _, _ -> throw ForegroundServiceStartNotAllowedException("裏からは上げられない") }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    // START_STICKY で立ち上げ直されたときは、intent が null で届く
    val result = controller.get().onStartCommand(null, Service.START_FLAG_RETRY, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    // 開けば再開するので、許可の一覧ではなくアプリを開く
    assertEquals("アプリを開くと記録を再開します" to false, stoppedNoticeContent())
  }

  @Test
  fun `常に許可がなく位置の許可が効かないときも、落ちずに自分を止める`() {
    grantLocation()
    LocationService.promoter = { _, _, _, _ -> throw SecurityException("位置の許可が効いていない") }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    val result = controller.get().onStartCommand(null, 0, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
  }

  @Test
  fun `例外にならず黙って foreground にならなかったときも止めて知らせる`() {
    grantLocation()
    // バックグラウンドで制限されたアプリでは、システムが例外を投げずに無視する
    LocationService.promoter = { _, _, _, _ -> }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    val result = controller.get().onStartCommand(null, 0, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    assertTrue(stoppedNoticeShown())
  }

  @Test
  fun `位置の許可がなければ、いったん上げてから止める`() {
    // startForegroundService で届いた起動は、startForeground を呼ばずに止めると落ちる
    var called = false
    LocationService.promoter = { service, id, notification, type ->
      called = true
      ServiceCompat.startForeground(service, id, notification, type)
    }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    val result = controller.get().onStartCommand(null, 0, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertTrue(called)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    assertFalse(LocationService.running)
    // 開いても許可がなければ再開しないので、許可がないと書き、許可の一覧を開く
    assertEquals("位置の許可がありません。押すと許可の一覧を開きます" to true, stoppedNoticeContent())
  }

  @Test
  fun `位置の許可がなく上げることも拒まれたら、許可がないと知らせる`() {
    // Android 14 以降は、位置の許可がないと location の foreground service に上げられない
    LocationService.promoter = { _, _, _, _ -> throw SecurityException("位置の許可がない") }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    controller.get().onStartCommand(null, 0, 1)

    assertEquals("位置の許可がありません。押すと許可の一覧を開きます" to true, stoppedNoticeContent())
  }

  @Test
  fun `位置の許可を「おおよそ」に下げられたら、許可がないと知らせて止める`() {
    shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
    val controller = Robolectric.buildService(LocationService::class.java).create()
    val result = controller.get().onStartCommand(null, 0, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    assertEquals("位置の許可がありません。押すと許可の一覧を開きます" to true, stoppedNoticeContent())
  }

  @Test
  fun `失敗した起動だけを止め、次の起動で上がったら記録を続ける`() {
    grantLocation()
    val stopped = mutableListOf<Int>()
    LocationService.stopper = { _, startId -> stopped += startId }
    var refuse = true
    LocationService.promoter = { service, id, notification, type ->
      if (refuse) throw ForegroundServiceStartNotAllowedException("裏からは上げられない")
      ServiceCompat.startForeground(service, id, notification, type)
    }
    val service = Robolectric.buildService(LocationService::class.java).create().get()

    assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, Service.START_FLAG_RETRY, 1))
    // 止めるのは失敗した起動の番号だけ。その後に届いた起動（画面を開いたときなど）は止めない
    assertEquals(listOf(1), stopped)
    assertTrue(stoppedNoticeShown())

    refuse = false
    assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 2))
    assertEquals(listOf(1), stopped)
    assertTrue(LocationService.running)
    assertNotNull(shadowOf(service).lastForegroundNotification)
    assertFalse(stoppedNoticeShown())
  }

  @Test
  fun `上げられたら記録を続け、止まっていた知らせを消す`() {
    grantLocation()
    StoppedNotice.show(app, StoppedNotice.Reason.NOT_ALLOWED)
    val controller = Robolectric.buildService(LocationService::class.java).create()
    val service = controller.get()
    val result = service.onStartCommand(null, 0, 1)

    assertEquals(Service.START_STICKY, result)
    assertNotNull(shadowOf(service).lastForegroundNotification)
    assertFalse(shadowOf(service).isStoppedBySelf)
    assertTrue(LocationService.running)
    assertFalse(stoppedNoticeShown())

    // 動いている間にもう一度始めても、上げ直さない
    LocationService.promoter = { _, _, _, _ -> error("上げ直さない") }
    assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 2))

    controller.destroy()
    assertFalse(LocationService.running)
  }

  @Test
  fun `再起動のあと常に許可がなければ、始めずに止まっていると知らせる`() {
    grantLocation()
    Tracker.start(app, StartTrigger.BOOT)

    assertNull(shadowOf(app).nextStartedService)
    assertTrue(stoppedNoticeShown())
  }

  @Test
  fun `再起動のあと常に許可があれば始める`() {
    shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    Tracker.start(app, StartTrigger.BOOT)

    assertEquals(LocationService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    assertFalse(stoppedNoticeShown())
  }

  @Test
  fun `画面を開いたら止まっていた知らせを消して始める`() {
    grantLocation()
    StoppedNotice.show(app, StoppedNotice.Reason.NOT_ALLOWED)
    Tracker.start(app, StartTrigger.APP_OPENED)

    assertEquals(LocationService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    assertFalse(stoppedNoticeShown())
  }

  @Test
  fun `通知の許可がなければ知らせを出さない`() {
    notifications.setNotificationsEnabled(false)
    StoppedNotice.show(app, StoppedNotice.Reason.NOT_ALLOWED)

    assertFalse(stoppedNoticeShown())
  }

  /** startForegroundService が裏からの開始の制限で拒まれる Context。 */
  private val refusing =
    object : ContextWrapper(app) {
      override fun startForegroundService(service: Intent): ComponentName = throw ForegroundServiceStartNotAllowedException("裏からは始められない")

      override fun getApplicationContext(): Context = this
    }

  @Test
  fun `裏の契機で始められなければ、止まっていると知らせる`() {
    shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    Tracker.start(refusing, StartTrigger.ACTIVITY)

    assertTrue(stoppedNoticeShown())
  }

  @Test
  fun `画面を開いて始められなかったときは知らせない`() {
    grantLocation()
    Tracker.start(refusing, StartTrigger.APP_OPENED)

    assertFalse(stoppedNoticeShown())
  }

  @Test
  fun `動きの知らせを受けたら、止まっていた記録を始め直す`() {
    shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    val event = ActivityTransitionEvent(DetectedActivity.WALKING, ActivityTransition.ACTIVITY_TRANSITION_ENTER, SystemClock.elapsedRealtimeNanos())
    val intent = Intent(app, ActivityReceiver::class.java)
    SafeParcelableSerializer.serializeToIntentExtra(ActivityTransitionResult(listOf(event)), intent, EXTRA_RESULT)
    ActivityReceiver().onReceive(app, intent)

    assertEquals(LocationService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
  }

  @Test
  fun `動きの知らせでなければ何もしない`() {
    shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    ActivityReceiver().onReceive(app, Intent(app, ActivityReceiver::class.java))

    assertNull(shadowOf(app).nextStartedService)
  }

  private companion object {
    const val EXTRA_RESULT = "com.google.android.location.internal.EXTRA_ACTIVITY_TRANSITION_RESULT"
  }
}
