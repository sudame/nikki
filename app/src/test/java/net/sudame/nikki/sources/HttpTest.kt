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
    // 既定の User-Agent は端末の版と機種名を含む。ほかの場所で接続を開くと、それが送られてしまう
    val sources = File("src/main/java").walk().filter { it.isFile && it.extension == "kt" }.toList()
    check(sources.isNotEmpty()) { "ソースが見つからない" }
    val opening = sources.filter { "openConnection(" in it.readText() }.map { it.name }
    assertEquals(listOf("Http.kt"), opening)
  }
}
