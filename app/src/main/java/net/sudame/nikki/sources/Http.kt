package net.sudame.nikki.sources

import java.net.HttpURLConnection
import java.net.URL

/** 外への問い合わせで送る User-Agent。既定のものは Android の版と機種名を含むので、アプリの名前だけにする。 */
const val USER_AGENT = "nikki"

/** [url] への接続を開き、User-Agent を [USER_AGENT] にする。外への問い合わせは、すべてここで接続を開く。 */
fun openHttp(url: String): HttpURLConnection =
  (URL(url).openConnection() as HttpURLConnection).apply {
    setRequestProperty("User-Agent", USER_AGENT)
  }
