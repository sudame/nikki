package net.sudame.nikki.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

object Steps {
  private const val HOUR_MS = 3_600_000L

  /**
   * [startMs] から [endMs] までの歩数。
   * 記録が区間からはみ出すときは、重なった時間の割合で数える。
   */
  fun between(
    samples: List<StepSample>,
    startMs: Long,
    endMs: Long,
  ): Long = exact(samples, startMs, endMs).roundToLong()

  /** [between] の丸める前の値。 */
  fun exact(
    samples: List<StepSample>,
    startMs: Long,
    endMs: Long,
  ): Double = samples.sumOf { share(it, startMs, endMs) }

  /**
   * 続けて並んだ区間 [spans] の歩数。和が、区間の全体を 1 つとして数えた歩数と同じになるよう、最大剰余で端数を配る。
   * 区間ごとに丸めると、和が全体の歩数と合わないためである。
   */
  fun split(
    samples: List<StepSample>,
    spans: List<Pair<Long, Long>>,
  ): List<Long> = Apportion.largestRemainder(spans.map { (from, to) -> exact(samples, from, to) })

  /** [startMs] から 1 時間ごとに区切った歩数。最後の区切りは [endMs] で切る。 */
  fun hourly(
    samples: List<StepSample>,
    startMs: Long,
    endMs: Long,
  ): List<Long> {
    val hours = ((endMs - startMs + HOUR_MS - 1) / HOUR_MS).toInt()
    return List(hours) { i ->
      val from = startMs + i * HOUR_MS
      between(samples, from, min(from + HOUR_MS, endMs))
    }
  }

  private fun share(
    sample: StepSample,
    startMs: Long,
    endMs: Long,
  ): Double {
    val length = sample.endMs - sample.startMs
    if (length <= 0) return if (sample.startMs in startMs until endMs) sample.count.toDouble() else 0.0
    val overlap = min(sample.endMs, endMs) - max(sample.startMs, startMs)
    if (overlap <= 0) return 0.0
    return sample.count * overlap.toDouble() / length
  }
}
