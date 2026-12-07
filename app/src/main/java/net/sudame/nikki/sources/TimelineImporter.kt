package net.sudame.nikki.sources

import android.util.JsonReader
import android.util.JsonToken
import net.sudame.nikki.core.FrequentPlace
import net.sudame.nikki.core.Geo
import net.sudame.nikki.core.GoogleTimeline
import net.sudame.nikki.core.TimelineSegment
import net.sudame.nikki.data.Repository
import java.io.InputStream
import java.io.InputStreamReader

/** 取り込んだ結果。 */
data class ImportResult(
  val segments: Int,
  val points: Int,
  val fromMs: Long?,
  val toMs: Long?,
  val addedPlaces: List<String>,
)

/**
 * Google マップのタイムラインを書き出した JSON を取り込む。
 * ファイルは数十 MB になるので、全体を読み込まず、区間ごとに順に読んで少しずつ書き込む。
 */
class TimelineImporter(
  private val repository: Repository,
) {
  fun import(
    stream: InputStream,
    onProgress: (Int) -> Unit = {},
  ): ImportResult {
    val before = repository.firstRecordedTime() ?: Long.MAX_VALUE
    // 自宅と職場を足すのは初めて取り込むときだけにする。取り込み直すたびに足すと、消した場所が戻ってくる
    val firstImport = repository.importedSummary().first == 0
    var segments = 0
    var points = 0
    var places: List<FrequentPlace> = emptyList()
    repository.replaceImported { sink ->
      fun write(
        batch: List<TimelineSegment>,
        otherStartsMs: List<Long>,
      ) {
        val records = GoogleTimeline.convert(batch, before, otherStartsMs)
        sink.points(records.points)
        sink.activities(records.activities)
        sink.visits(records.visits)
        segments += batch.size
        points += records.points.size
        onProgress(segments)
      }
      // 区切りは、次の区切りを読んでから、前後の区切りの区間の始まりを添えて変換する。
      // 区切りをまたいで重なる移動も、まとめて変換したときと同じく、重なった区間を優先して閉じないためである。
      // 閉じるかを決めるには、最後の移動の始まりより後の始まりが要る。それがない区切りは、前の区切りにつないで次を待つ
      var pending: List<TimelineSegment> = emptyList()
      var previousStarts: List<Long> = emptyList()
      places =
        read(stream) { batch ->
          val starts = GoogleTimeline.startsMs(batch)
          val lastMoveStart = pending.filterIsInstance<TimelineSegment.Activity>().maxOfOrNull { it.startMs } ?: Long.MIN_VALUE
          if (pending.isEmpty() || starts.none { it > lastMoveStart }) {
            pending = pending + batch
          } else {
            write(pending, previousStarts + starts)
            previousStarts = GoogleTimeline.startsMs(pending)
            pending = batch
          }
        }
      if (pending.isNotEmpty()) write(pending, previousStarts)
      // 区間が 1 つも読めなければ、違うファイルか形の変わった書き出しである。前に取り込んだ分を消さないよう、取り消す
      if (segments == 0) throw NoSegmentsException()
    }
    val added = if (firstImport) addNamedPlaces(places) else emptyList()
    val (_, from, to) = repository.importedSummary()
    return ImportResult(segments, points, from, to, added)
  }

  /** 自宅と職場を名前付きの場所に足す。すでに近くに名前付きの場所があれば足さない。 */
  private fun addNamedPlaces(places: List<FrequentPlace>): List<String> {
    val existing = repository.places()
    return GoogleTimeline.namedPlaces(places).mapNotNull { (name, lat, lon) ->
      val covered = existing.any { Geo.distanceM(it.latitude, it.longitude, lat, lon) <= it.radiusM }
      if (covered) return@mapNotNull null
      repository.addPlace(name, lat, lon)
      name
    }
  }

  companion object {
    private const val BATCH = 200

    /** JSON を読み、区間を [BATCH] 件ずつ [onSegments] に渡す。よく行く場所の一覧を返す。 */
    fun read(
      stream: InputStream,
      onSegments: (List<TimelineSegment>) -> Unit,
    ): List<FrequentPlace> {
      var places: List<FrequentPlace> = emptyList()
      JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
        reader.beginObject()
        while (reader.hasNext()) {
          when (reader.nextName()) {
            "semanticSegments" -> readSegments(reader, onSegments)
            "userLocationProfile" -> places = frequentPlaces(readValue(reader))
            else -> reader.skipValue()
          }
        }
        reader.endObject()
      }
      return places
    }

    private fun readSegments(
      reader: JsonReader,
      onSegments: (List<TimelineSegment>) -> Unit,
    ) {
      val batch = mutableListOf<TimelineSegment>()
      reader.beginArray()
      while (reader.hasNext()) {
        segmentOf(readValue(reader))?.let(batch::add)
        if (batch.size >= BATCH) {
          onSegments(batch.toList())
          batch.clear()
        }
      }
      reader.endArray()
      if (batch.isNotEmpty()) onSegments(batch)
    }

    /** 区間 1 つ分の JSON を読む。区間は小さいので、Map と List の木にしてから欄を取り出す。 */
    private fun readValue(reader: JsonReader): Any? =
      when (reader.peek()) {
        JsonToken.BEGIN_OBJECT -> {
          val map = mutableMapOf<String, Any?>()
          reader.beginObject()
          while (reader.hasNext()) map[reader.nextName()] = readValue(reader)
          reader.endObject()
          map
        }

        JsonToken.BEGIN_ARRAY -> {
          val list = mutableListOf<Any?>()
          reader.beginArray()
          while (reader.hasNext()) list += readValue(reader)
          reader.endArray()
          list
        }

        JsonToken.NULL -> {
          reader.nextNull()
          null
        }

        JsonToken.BOOLEAN -> {
          reader.nextBoolean()
        }

        // 数も文字列として読む。使うのは時刻と緯度経度の文字列だけである
        else -> {
          reader.nextString()
        }
      }

    private fun segmentOf(value: Any?): TimelineSegment? {
      val segment = value as? Map<*, *> ?: return null
      val visit = segment["visit"] as? Map<*, *>
      val activity = segment["activity"] as? Map<*, *>
      val path = segment["timelinePath"] as? List<*>
      return runCatching {
        when {
          visit != null -> {
            val candidate = visit["topCandidate"] as Map<*, *>
            val (lat, lon) = latLngAt(candidate["placeLocation"]) ?: return null
            TimelineSegment.Visit(
              timeAt(segment["startTime"]),
              timeAt(segment["endTime"]),
              lat,
              lon,
              candidate["semanticType"] as? String,
              candidate["placeId"] as? String,
            )
          }

          activity != null -> {
            val start = latLngAt(activity["start"]) ?: return null
            val end = latLngAt(activity["end"]) ?: return null
            val type = (activity["topCandidate"] as? Map<*, *>)?.get("type") as? String
            TimelineSegment.Activity(timeAt(segment["startTime"]), timeAt(segment["endTime"]), start, end, type)
          }

          path != null -> {
            TimelineSegment.Path(
              path.mapNotNull { entry ->
                val point = entry as? Map<*, *> ?: return@mapNotNull null
                val at = (point["point"] as? String)?.let(GoogleTimeline::parseLatLng) ?: return@mapNotNull null
                timeAt(point["time"]) to at
              },
            )
          }

          // 旅行のまとめ（timelineMemory）などは使わない
          else -> {
            null
          }
        }
      }.getOrNull()
    }

    private fun timeAt(value: Any?): Long = GoogleTimeline.parseTime(value as String)

    /** `{"latLng": "35.7°, 139.8°"}` か、緯度経度の文字列そのものを読む。 */
    private fun latLngAt(value: Any?): Pair<Double, Double>? =
      when (value) {
        is Map<*, *> -> (value["latLng"] as? String)?.let(GoogleTimeline::parseLatLng)
        is String -> GoogleTimeline.parseLatLng(value)
        else -> null
      }

    private fun frequentPlaces(profile: Any?): List<FrequentPlace> {
      val list = (profile as? Map<*, *>)?.get("frequentPlaces") as? List<*> ?: return emptyList()
      return list.mapNotNull { entry ->
        val place = entry as? Map<*, *> ?: return@mapNotNull null
        val (lat, lon) = latLngAt(place["placeLocation"]) ?: return@mapNotNull null
        FrequentPlace(place["label"] as? String, lat, lon)
      }
    }
  }
}

/** 取り込むファイルに区間が 1 つもなかった。前に取り込んだ分はそのまま残る。 */
class NoSegmentsException : IllegalArgumentException("タイムラインの区間がない")
