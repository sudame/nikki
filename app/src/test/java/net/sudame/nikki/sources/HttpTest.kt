package net.sudame.nikki.sources

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress

class HttpTest {
  @Test
  fun `問い合わせには固定の User-Agent だけを送る`() {
    val received = mutableListOf<List<String>>()
    val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    server.createContext("/") { exchange ->
      synchronized(received) { received += exchange.requestHeaders["User-Agent"].orEmpty() }
      exchange.sendResponseHeaders(200, -1)
      exchange.close()
    }
    server.start()
    try {
      val connection = openHttp("http://127.0.0.1:${server.address.port}/")
      try {
        assertEquals(200, connection.responseCode)
      } finally {
        connection.disconnect()
      }
    } finally {
      server.stop(0)
    }
    assertEquals(listOf(listOf("nikki")), received)
  }

  @Test
  fun `外への接続は openHttp だけが開く`() {
    // 既定の User-Agent は端末の版と機種名を含む。ほかの場所で URL から接続を開くと、それが送られてしまう
    // openConnection のほか、openStream や Kotlin の URL.readText も使えないよう、URL を作ったり使ったりするソースを探す
    // import java.net.* で読み込んだ URL(…) や、URI の toURL() も拾う
    val roots = listOf(File("src/main/java"), File("../core/src/main/kotlin"))
    val sources = roots.flatMap { root -> root.walk().filter { it.isFile && it.extension == "kt" }.toList() }
    check(sources.any { it.name == "Http.kt" } && sources.any { it.name == "Weather.kt" }) { "ソースが見つからない" }
    val opening =
      sources
        .filter { file ->
          val text = file.readText()
          URL_USE.containsMatchIn(text) || URL_CALL.containsMatchIn(text) || listOf("openConnection(", "openStream(", "toURL(").any { it in text }
        }.map { it.name }
    assertEquals(listOf("Http.kt"), opening)
  }

  private companion object {
    /** java.net.URL を使うところ。URLEncoder などは含めない。 */
    val URL_USE = Regex("""java\.net\.URL(?![A-Za-z])""")

    /** URL を作る呼び出し。HttpURLConnection などの名前の一部は含めない。 */
    val URL_CALL = Regex("""(?<![A-Za-z0-9_])URL\s*\(""")
  }
}
