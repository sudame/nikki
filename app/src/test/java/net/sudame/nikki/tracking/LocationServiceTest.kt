package net.sudame.nikki.tracking

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.app.Service
import androidx.core.app.ServiceCompat
import androidx.test.core.app.ApplicationProvider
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
  }

  private fun grantLocation() = shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

  private fun stoppedNoticeShown() = notifications.getNotification(StoppedNotice.NOTIFICATION_ID) != null

  @Test
  fun `裏から foreground に上げられなければ、落ちずに自分を止めて知らせる`() {
    grantLocation()
    LocationService.promoter = { _, _, _, _ -> throw ForegroundServiceStartNotAllowedException("裏からは上げられない") }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    // START_STICKY で立ち上げ直されたときは、intent が null で届く
    val result = controller.get().onStartCommand(null, Service.START_FLAG_RETRY, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    assertFalse(LocationService.running)
    assertTrue(stoppedNoticeShown())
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
  fun `位置の許可がなければ foreground に上げずに止める`() {
    var called = false
    LocationService.promoter = { _, _, _, _ -> called = true }
    val controller = Robolectric.buildService(LocationService::class.java).create()
    val result = controller.get().onStartCommand(null, 0, 1)

    assertEquals(Service.START_NOT_STICKY, result)
    assertFalse(called)
    assertTrue(shadowOf(controller.get()).isStoppedBySelf)
  }

  @Test
  fun `上げられたら記録を続け、止まっていた知らせを消す`() {
    grantLocation()
    StoppedNotice.show(app)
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
    StoppedNotice.show(app)
    Tracker.start(app, StartTrigger.APP_OPENED)

    assertEquals(LocationService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    assertFalse(stoppedNoticeShown())
  }

  @Test
  fun `通知の許可がなければ知らせを出さない`() {
    notifications.setNotificationsEnabled(false)
    StoppedNotice.show(app)

    assertFalse(stoppedNoticeShown())
  }
}
