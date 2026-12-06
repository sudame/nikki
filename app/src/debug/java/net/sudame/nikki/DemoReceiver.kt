package net.sudame.nikki

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.sudame.nikki.core.ActivityEvent
import net.sudame.nikki.core.ActivityKind
import net.sudame.nikki.core.DayClock
import net.sudame.nikki.core.LocationPoint
import java.time.ZoneId

/**
 * デバッグ版だけにある、見本の 1 日を入れる仕掛け。東京駅のあたりを歩いて回る。
 * `adb shell am broadcast -n net.sudame.nikki/.DemoReceiver` で呼ぶ。
 */
class DemoReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    val repository = context.nikki.repository
    val zone = ZoneId.systemDefault()
    val start = DayClock.startOf(DayClock.dateOf(System.currentTimeMillis(), zone), zone)
    val minute = 60_000L

    fun at(
      hour: Int,
      min: Int = 0,
    ) = start + ((hour - DayClock.BOUNDARY_HOUR) * 60 + min) * minute

    val home = 35.6905 to 139.7000
    val station = 35.6812 to 139.7671
    val cafe = 35.6840 to 139.7745

    fun stay(
      from: Long,
      to: Long,
      spot: Pair<Double, Double>,
    ) {
      var t = from
      while (t <= to) {
        repository.addPoint(LocationPoint(t, spot.first, spot.second, 12f))
        t += 10 * minute
      }
    }

    fun move(
      from: Long,
      to: Long,
      a: Pair<Double, Double>,
      b: Pair<Double, Double>,
    ) {
      val steps = ((to - from) / minute).toInt()
      for (i in 1 until steps) {
        val r = i.toDouble() / steps
        repository.addPoint(LocationPoint(from + i * minute, a.first + (b.first - a.first) * r, a.second + (b.second - a.second) * r, 8f))
      }
    }

    stay(at(7), at(9), home)
    repository.addActivity(ActivityEvent(at(9), ActivityKind.IN_VEHICLE))
    move(at(9), at(9, 30), home, station)
    repository.addActivity(ActivityEvent(at(9, 30), ActivityKind.STILL))
    stay(at(9, 30), at(12), station)
    repository.addActivity(ActivityEvent(at(12), ActivityKind.WALKING))
    move(at(12), at(12, 15), station, cafe)
    repository.addActivity(ActivityEvent(at(12, 15), ActivityKind.STILL))
    stay(at(12, 15), at(13, 10), cafe)
    repository.saveNote(null, at(12, 15), "窓際の席が空いていた。ナポリタンがおいしい")
    repository.saveDayNote(DayClock.dateOf(System.currentTimeMillis(), zone), "よく歩いた日。")

    // 1 年前の同じ日に、自宅と駅にいた記録。きょうの喫茶店だけが「はじめて」になり、日の下に「1年前」が出る
    val yearAgo = DayClock.startOf(DayClock.dateOf(start, zone).minusYears(1), zone)
    val offset = start - yearAgo
    stay(at(7) - offset, at(9) - offset, home)
    move(at(9) - offset, at(9, 30) - offset, home, station)
    stay(at(9, 30) - offset, at(11) - offset, station)
  }
}
