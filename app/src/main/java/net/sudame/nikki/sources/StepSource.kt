package net.sudame.nikki.sources

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CancellationException
import net.sudame.nikki.core.StepSample
import java.time.Duration
import java.time.Instant

/**
 * Health Connect から歩数を読む。Health Connect がないか、許可がないか、読めなかったときは空を返す。
 *
 * 生の記録（StepsRecord）は書いたアプリごとに重なっているので、足すと二重に数える。
 * そのため Health Connect に重なりを除いて集計させ、[bucket] ごとの歩数として受け取る。
 */
class StepSource(
  private val context: Context,
) {
  /** 歩数を読む許可。これがあれば足どりごとの歩数を出せる。 */
  val permissions = setOf(HealthPermission.getReadPermission(StepsRecord::class))

  /**
   * 求める許可。Health Connect は、許可した日より 30 日以上前の記録を、過去のデータを読む許可がないと返さない。
   * 取り込んだ過去の日にも歩数を出すため、使える端末ではこの許可も一緒に求める。
   */
  fun requested(): Set<String> = if (historyAvailable()) permissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY else permissions

  fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

  private fun client(): HealthConnectClient? = if (available()) HealthConnectClient.getOrCreate(context) else null

  private fun historyAvailable(): Boolean =
    runCatching {
      client()?.features?.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
        HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    }.getOrDefault(false)

  suspend fun granted(): Boolean = safely(false) { client()?.permissionController?.getGrantedPermissions()?.containsAll(permissions) == true }

  /** 求める許可がすべてそろっているか。歩数の許可だけで過去の許可がないときは、もう一度求める入り口を出す。 */
  suspend fun grantedAll(): Boolean = safely(false) { client()?.permissionController?.getGrantedPermissions()?.containsAll(requested()) == true }

  suspend fun read(
    fromMs: Long,
    toMs: Long,
    bucket: Duration = Duration.ofMinutes(5),
  ): List<StepSample> =
    safely(emptyList()) {
      val client = client() ?: return@safely emptyList()
      if (!granted()) return@safely emptyList()
      client
        .aggregateGroupByDuration(
          AggregateGroupByDurationRequest(
            metrics = setOf(StepsRecord.COUNT_TOTAL),
            timeRangeFilter = TimeRangeFilter.between(Instant.ofEpochMilli(fromMs), Instant.ofEpochMilli(toMs)),
            timeRangeSlicer = bucket,
          ),
        ).mapNotNull { group ->
          val count = group.result[StepsRecord.COUNT_TOTAL] ?: return@mapNotNull null
          StepSample(group.startTime.toEpochMilli(), group.endTime.toEpochMilli(), count)
        }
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
      Log.w("StepSource", "歩数を読めなかった", e)
      fallback
    }
}
