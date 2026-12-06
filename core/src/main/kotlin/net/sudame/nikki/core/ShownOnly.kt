package net.sudame.nikki.core

/**
 * 画面に出すだけで、保存してはいけない文字列。Google の施設名（Places API の規約）と、カレンダーの予定の中身に使う。
 * 保存する処理（`Repository`）は String しか受け取らないので、この型のままでは渡せない。画面に出すときだけ [forScreen] で取り出す。
 * ログや例外の文に紛れ込まないよう、toString は中身を出さない。
 */
@JvmInline
value class ShownOnly(
  val forScreen: String,
) {
  override fun toString(): String = "ShownOnly(…)"
}
