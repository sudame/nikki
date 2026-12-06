package net.sudame.nikki.sources

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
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
  val permissions = setOf(HealthPermission.getReadPermission(StepsRecord::class))

  fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

  private fun client(): HealthConnectClient? = if (available()) HealthConnectClient.getOrCreate(context) else null

  suspend fun granted(): Boolean = safely(false) { client()?.permissionController?.getGrantedPermissions()?.containsAll(permissions) == true }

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
