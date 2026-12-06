package net.sudame.nikki.sources

import android.util.Log
import net.sudame.nikki.core.AutoPlace
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Jev に問うた結果。 */
sealed interface JudgeAnswer {
  /** 答えが返った。[probabilities] は候補の番号ごとの確率で、形が崩れていれば null。 */
  data class Answered(
    val probabilities: Map<String, Double>?,
  ) : JudgeAnswer

  /** 通信の失敗、時間切れ、サーバーの混雑など。 */
  data object Failed : JudgeAnswer

  /** キーが使えない（401 か 403）。アプリを開いている間は Jev を使わない。 */
  data object Denied : JudgeAnswer
}

/** 滞在に当てる施設を選ばせる相手。テストでは偽物に差し替える。 */
interface PlaceJudge {
  fun available(): Boolean

  /** [body]（AutoPlace.request で組み立てた問い）を送り、答えを返す。 */
  fun ask(body: String): JudgeAnswer
}

/** キーがないときの相手。問わない。 */
object NoJudge : PlaceJudge {
  override fun available() = false

  override fun ask(body: String): JudgeAnswer = JudgeAnswer.Failed
}

/**
 * TypeSafe AI の判断モデル Jev の System One API。送るのは AutoPlace が組み立てた問いだけで、施設名・場所 ID・座標は入らない。
 * 答えの中身はここで返すだけにし、保存もログ出力もしない。
 */
class JevClient(
  private val apiKey: String,
) : PlaceJudge {
  override fun available(): Boolean = apiKey.isNotBlank()

  override fun ask(body: String): JudgeAnswer {
    val connection =
      try {
        URL(ENDPOINT).openConnection() as HttpURLConnection
      } catch (e: IOException) {
        Log.w(TAG, "Jev に問い合わせられなかった", e)
        return JudgeAnswer.Failed
      }
    return try {
      connection.connectTimeout = CONNECT_TIMEOUT_MS
      connection.readTimeout = READ_TIMEOUT_MS
      connection.requestMethod = "POST"
      connection.doOutput = true
      connection.setRequestProperty("Authorization", "Bearer $apiKey")
      connection.setRequestProperty("Content-Type", "application/json")
      connection.outputStream.use { it.write(body.toByteArray()) }
      val code = connection.responseCode
      if (code != HttpURLConnection.HTTP_OK) {
        // 本文には問いの中身が入りうるので、ログには番号だけを出す
        Log.w(TAG, "Jev が $code を返した")
        return answerOf(code, null)
      }
      answerOf(code, connection.inputStream.bufferedReader().use { it.readText() })
    } catch (e: IOException) {
      Log.w(TAG, "Jev に問い合わせられなかった", e)
      JudgeAnswer.Failed
    } finally {
      connection.disconnect()
    }
  }

  companion object {
    private const val TAG = "JevClient"
    private const val ENDPOINT = "https://api.typesafe.ai/v1/systemone"

    // 試しに呼んだときは 1 秒もかからなかった。日を開いたときに名前を出すのを長く待たせないよう、短めにとる
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000

    /** 応答の番号と本文を、答えに振り分ける。通信に失敗したときの番号は 0。 */
    fun answerOf(
      code: Int,
      body: String?,
    ): JudgeAnswer =
      when {
        code == HttpURLConnection.HTTP_OK && body != null -> JudgeAnswer.Answered(probabilitiesOf(body))
        code == HttpURLConnection.HTTP_UNAUTHORIZED || code == HttpURLConnection.HTTP_FORBIDDEN -> JudgeAnswer.Denied
        else -> JudgeAnswer.Failed
      }

    /** 応答から、施設を選ぶ問いの確率を取り出す。形が違えば null。 */
    fun probabilitiesOf(json: String): Map<String, Double>? =
      runCatching {
        val answer = JSONObject(json).getJSONObject("answers").getJSONObject(AutoPlace.QUESTION_ID)
        if (answer.optString("type") != "choice") return@runCatching null
        val probabilities = answer.getJSONObject("probabilities")
        probabilities.keys().asSequence().associateWith { probabilities.getDouble(it) }
      }.getOrNull()
  }
}
