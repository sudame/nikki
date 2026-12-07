package net.sudame.nikki.ui

import net.sudame.nikki.core.MoveMode
import net.sudame.nikki.core.ShownOnly
import net.sudame.nikki.sources.PlaceName
import net.sudame.nikki.ui.FakeDays.at
import net.sudame.nikki.ui.FakeDays.known
import net.sudame.nikki.ui.FakeDays.move
import net.sudame.nikki.ui.FakeDays.stay

/** 名前やまとめの行の折り返しを見るための、架空の日。名前はどれも作りもの。 */
object WrapDays {
  /**
   * 漢字の続く長い名前・絵文字を含む名前・はじめて来た場所があり、見出しのまとめも長い日。
   * 名前が語の途中で割れないか、「はじめて」が名前の最後の行に続くか、まとめが項目の途中で切れないかを見る。
   */
  val wrapDay: DayState by lazy {
    val home = stay(at(4), at(7), place = known("自宅"))
    val train = move(at(7), at(17, 30), MoveMode.TRAIN, 1.0)
    val office = stay(at(17, 30), at(19), dLat = 1.0, dLon = 1.0, place = known("みどり台総合運動公園管理事務所第二受付"))
    val cafe = stay(at(19, 20), at(21), dLat = 1.01, dLon = 1.01)
    val library = stay(at(21, 20), at(23), dLat = 1.02, dLon = 1.02)
    val hourly = List(24) { h -> mapOf(3 to 12_000L, 16 to 6_432L)[h] ?: 0L }
    DayState(
      date = FakeDays.date,
      timeline = FakeDays.timeline(listOf(home, train, office, cafe, library), hourly),
      names =
        mapOf(
          // 異体字セレクタ付きのコーヒーと、ZWJ でつないだ黒い猫
          cafe.startMs to PlaceName(ShownOnly("喫茶 ☕️ ひだまりと🐈‍⬛のいる部屋"), fromGoogle = false),
          library.startMs to PlaceName(ShownOnly("架空県立中央図書館北口分館臨時閲覧室"), fromGoogle = false),
        ),
      firstVisits = setOf(office.startMs, cafe.startMs, library.startMs),
      dayNoteLoaded = true,
    )
  }

  /**
   * カタカナの続く名前とラテン文字の名前のある日。カタカナの連なりが語の途中で割れないかを見る。
   * 1 行に入らないほど長い連なりは、ICU の切れ目で割れてよい。
   */
  val katakanaDay: DayState by lazy {
    val home = stay(at(4), at(9), place = known("自宅"))
    val walk = move(at(9), at(9, 30), MoveMode.WALK, 0.01)
    val hall = stay(at(9, 30), at(12), dLat = 0.01, place = known("架空ソラリエ・ノクタン館"))
    val shop = stay(at(12, 20), at(15), dLat = 0.02)
    val cafe = stay(at(15, 20), at(18), dLat = 0.03)
    DayState(
      date = FakeDays.date,
      timeline = FakeDays.timeline(listOf(home, walk, hall, shop, cafe)),
      names =
        mapOf(
          shop.startMs to PlaceName(ShownOnly("みなと台ノクタンミルフォレスタソラリエ"), fromGoogle = false),
          cafe.startMs to PlaceName(ShownOnly("喫茶 Lumo24 ソラリエ店"), fromGoogle = false),
        ),
      dayNoteLoaded = true,
    )
  }

  /** [katakanaDay] の最後の滞在が、いまも続いている日。名前の右に「いまここ」が並び、名前の欄が狭くなる。 */
  val katakanaNowDay: DayState by lazy {
    val home = stay(at(4), at(9), place = known("自宅"))
    val walk = move(at(9), at(9, 30), MoveMode.WALK, 0.01)
    val hall = stay(at(9, 30), at(10), dLat = 0.01, place = known("架空ソラリエ・ノクタン館"))
    DayState(
      date = FakeDays.date,
      timeline = FakeDays.timeline(listOf(home, walk, hall)),
      dayNoteLoaded = true,
    )
  }
}
