package net.sudame.nikki.sources

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import net.sudame.nikki.core.StepSample
import java.time.Instant

/** Health Connect から歩数を読む。Health Connect がないか、許可がなければ空を返す。 */
class StepSource(
  private val context: Context,
) {
  val permissions = setOf(HealthPermission.getReadPermission(StepsRecord::class))

  fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

  private fun client(): HealthConnectClient? = if (available()) HealthConnectClient.getOrCreate(context) else null

  suspend fun granted(): Boolean = client()?.permissionController?.getGrantedPermissions()?.containsAll(permissions) == true

  suspend fun read(
    fromMs: Long,
    toMs: Long,
  ): List<StepSample> {
    val client = client() ?: return emptyList()
    if (!granted()) return emptyList()
    val samples = mutableListOf<StepSample>()
    var pageToken: String? = null
    do {
      val response =
        client.readRecords(
          ReadRecordsRequest(
            recordType = StepsRecord::class,
            timeRangeFilter = TimeRangeFilter.between(Instant.ofEpochMilli(fromMs), Instant.ofEpochMilli(toMs)),
            pageSize = PAGE_SIZE,
            pageToken = pageToken,
          ),
        )
      response.records.mapTo(samples) { StepSample(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.count) }
      pageToken = response.pageToken
    } while (pageToken != null)
    return samples
  }

  private companion object {
    const val PAGE_SIZE = 5000
  }
}
