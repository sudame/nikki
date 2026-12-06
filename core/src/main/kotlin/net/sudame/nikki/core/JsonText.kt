package net.sudame.nikki.core

/**
 * 値を JSON の文字列に書く。:core は Android の org.json を使えないので、問いを組み立てるのに要る分だけを持つ。
 * 書けるのは Map（鍵は文字列）、List、String、Int・Long・Double、Boolean、null。順序は Map の順のまま書く。
 */
object JsonText {
  fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

  private fun append(
    out: StringBuilder,
    value: Any?,
  ) {
    when (value) {
      null -> {
        out.append("null")
      }

      is String -> {
        appendString(out, value)
      }

      is Boolean, is Int, is Long -> {
        out.append(value.toString())
      }

      is Double -> {
        require(value.isFinite()) { "JSON に書けない数" }
        out.append(value.toString())
      }

      is Map<*, *> -> {
        out.append('{')
        value.entries.forEachIndexed { i, (k, v) ->
          if (i > 0) out.append(',')
          appendString(out, k as? String ?: throw IllegalArgumentException("JSON の鍵は文字列にする"))
          out.append(':')
          append(out, v)
        }
        out.append('}')
      }

      is List<*> -> {
        out.append('[')
        value.forEachIndexed { i, v ->
          if (i > 0) out.append(',')
          append(out, v)
        }
        out.append(']')
      }

      else -> {
        throw IllegalArgumentException("JSON に書けない型: ${value::class.simpleName}")
      }
    }
  }

  private fun appendString(
    out: StringBuilder,
    text: String,
  ) {
    out.append('"')
    for (c in text) {
      when {
        c == '"' -> out.append("\\\"")
        c == '\\' -> out.append("\\\\")
        c == '\n' -> out.append("\\n")
        c == '\r' -> out.append("\\r")
        c == '\t' -> out.append("\\t")
        c < ' ' -> out.append("\\u%04x".format(c.code))
        else -> out.append(c)
      }
    }
    out.append('"')
  }
}
