package net.sudame.nikki.sources

import android.app.Application
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.sudame.nikki.core.Exercise
import net.sudame.nikki.core.ExerciseKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ExerciseSourceTest {
  private val source = ExerciseSource(ApplicationProvider.getApplicationContext())

  @Test
  fun `Health Connect がなければ落ちずに何も読まない`() {
    assertFalse(source.available())
    runBlocking {
      assertFalse(source.granted())
      assertEquals(emptyList<Exercise>(), source.read(0, 86_400_000L))
    }
  }

  @Test
  fun `求める許可は運動を読む許可と過去のデータを読む許可だけで、経路の許可は求めない`() {
    assertEquals(setOf("android.permission.health.READ_EXERCISE"), source.permissions)
    val allowed = source.permissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    assertTrue(allowed.containsAll(source.requested()))
    assertTrue(source.requested().containsAll(source.permissions))
  }

  @Test
  fun `よくある種類は日本語の種類に直し、ほかは運動にする`() {
    assertEquals(ExerciseKind.RUNNING, ExerciseSource.kindOf(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL))
    assertEquals(ExerciseKind.CYCLING, ExerciseSource.kindOf(ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY))
    assertEquals(ExerciseKind.SWIMMING, ExerciseSource.kindOf(ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER))
    assertEquals(ExerciseKind.STRENGTH, ExerciseSource.kindOf(ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING))
    assertEquals(ExerciseKind.OTHER, ExerciseSource.kindOf(ExerciseSessionRecord.EXERCISE_TYPE_FENCING))
    assertEquals(ExerciseKind.OTHER, ExerciseSource.kindOf(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT))
  }

  @Test
  fun `記録の値を運動に直す`() {
    assertEquals(
      Exercise(ExerciseKind.WALKING, "夕方の散歩", 1_000L, 2_000L, ExerciseSessionRecord.EXERCISE_TYPE_WALKING),
      ExerciseSource.exercise(ExerciseSessionRecord.EXERCISE_TYPE_WALKING, "夕方の散歩", 1_000L, 2_000L),
    )
  }
}
