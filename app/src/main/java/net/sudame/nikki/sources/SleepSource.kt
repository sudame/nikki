package net.sudame.nikki.sources

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CancellationException
import net.sudame.nikki.core.SleepSpan
import java.time.Instant

/**
 * Health Connect から睡眠の記録を読む。Health Connect がないか、許可がないか、読めなかったときは空を返す。
 * 同じ夜を複数のアプリが書くことがあるが、睡眠には集計の API がないので、重なりは `:core` の `Sleep` でまとめる。
 */
class SleepSource(
  private val context: Context,
) {
  /** 睡眠を読む許可。これがあれば就寝と起床を出せる。 */
  val permissions = setOf(HealthPermission.getReadPermission(SleepSessionRecord::class))

  /** 求める許可。取り込んだ過去の日にも出せるよう、使える端末では過去のデータを読む許可も求める（歩数と同じ）。 */
  fun requested(): Set<String> = if (historyAvailable()) permissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY else permissions

  fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

  private fun client(): HealthConnectClient? = if (available()) HealthConnectClient.getOrCreate(context) else null

  private fun historyAvailable(): Boolean =
    runCatching {
      client()?.features?.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
        HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    }.getOrDefault(false)

  private suspend fun granted(): Boolean = safely(false) { client()?.permissionController?.getGrantedPermissions()?.containsAll(permissions) == true }

  /** 求める許可がすべてそろっているか。 */
  suspend fun grantedAll(): Boolean = safely(false) { client()?.permissionController?.getGrantedPermissions()?.containsAll(requested()) == true }

  /** [fromMs] から [toMs] までに重なる睡眠の記録。眠りの段階（stages）は使わない。 */
  suspend fun read(
    fromMs: Long,
    toMs: Long,
  ): List<SleepSpan> =
    safely(emptyList()) {
      val client = client() ?: return@safely emptyList()
      if (!granted()) return@safely emptyList()
      val spans = mutableListOf<SleepSpan>()
      var token: String? = null
      do {
        val response =
          client.readRecords(
            ReadRecordsRequest(
              SleepSessionRecord::class,
              TimeRangeFilter.between(Instant.ofEpochMilli(fromMs), Instant.ofEpochMilli(toMs)),
              pageToken = token,
            ),
          )
        response.records.mapTo(spans) { SleepSpan(it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) }
        token = response.pageToken?.takeIf { it.isNotEmpty() }
      } while (token != null)
      spans
    }

  /** Health Connect は一時的に使えないときに例外を投げる。画面を落とさないよう、既定の値に置き換える。 */
  private suspend fun <T> safely(
    fallback: T,
    block: suspend () -> T,
  ): T =
    try {
      block()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w("SleepSource", "睡眠を読めなかった", e)
      fallback
    }
}
