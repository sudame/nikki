package net.sudame.nikki.sources

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CancellationException
import net.sudame.nikki.core.Exercise
import net.sudame.nikki.core.ExerciseKind
import java.time.Instant

/**
 * Health Connect から運動の記録を読む。Health Connect がないか、許可がないか、読めなかったときは空を返す。
 * 読むのは種類・始まりと終わり・題名だけで、経路や区間は使わない。経路の許可も求めない。
 */
class ExerciseSource(
  private val context: Context,
) {
  /** 運動を読む許可。これがあれば運動を出せる。 */
  val permissions = setOf(HealthPermission.getReadPermission(ExerciseSessionRecord::class))

  /**
   * 求める許可。取り込んだ過去の日にも出せるよう、使える端末では過去のデータを読む許可も一緒に求める。
   * 過去のデータを読む許可は歩数・睡眠と共有で、断られても運動は読めるので、許可済みかどうかは [permissions] だけで見る。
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

  /** [fromMs] から [toMs] までの運動の記録。 */
  suspend fun read(
    fromMs: Long,
    toMs: Long,
  ): List<Exercise> =
    safely(emptyList()) {
      val client = client() ?: return@safely emptyList()
      if (!granted()) return@safely emptyList()
      val exercises = mutableListOf<Exercise>()
      var token: String? = null
      do {
        val response =
          client.readRecords(
            ReadRecordsRequest(
              ExerciseSessionRecord::class,
              TimeRangeFilter.between(Instant.ofEpochMilli(fromMs), Instant.ofEpochMilli(toMs)),
              pageToken = token,
            ),
          )
        response.records.mapTo(exercises) { exercise(it.exerciseType, it.title, it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) }
        token = response.pageToken?.takeIf { it.isNotEmpty() }
      } while (token != null)
      exercises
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
      Log.w("ExerciseSource", "運動を読めなかった", e)
      fallback
    }

  companion object {
    /** 記録の値を運動に直す。種類は Health Connect の定数から、よくある種類だけを分ける。 */
    fun exercise(
      type: Int,
      title: String?,
      startMs: Long,
      endMs: Long,
    ): Exercise = Exercise(kindOf(type), title, startMs, endMs, type)

    fun kindOf(type: Int): ExerciseKind =
      when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> ExerciseKind.WALKING

        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL,
        -> ExerciseKind.RUNNING

        ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
        -> ExerciseKind.CYCLING

        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
        -> ExerciseKind.SWIMMING

        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> ExerciseKind.HIKING

        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS,
        -> ExerciseKind.STRENGTH

        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> ExerciseKind.YOGA

        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> ExerciseKind.STRETCHING

        else -> ExerciseKind.OTHER
      }
  }
}
