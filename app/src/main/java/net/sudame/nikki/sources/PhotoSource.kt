package net.sudame.nikki.sources

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import net.sudame.nikki.core.Photo

/** 端末の写真を読む。写真はコピーせず、MediaStore の ID だけを使う。 */
class PhotoSource(
  private val context: Context,
) {
  /** 写真を 1 枚でも読める。選んだ写真だけの許可も含む。 */
  fun granted(): Boolean = fullAccess() || has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

  /** すべての写真を読める。 */
  fun fullAccess(): Boolean = has(Manifest.permission.READ_MEDIA_IMAGES)

  private fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

  /** [fromMs] から [toMs] までに撮った写真。位置は写真に残っていて、読む許可があるときだけ入れる。 */
  fun read(
    fromMs: Long,
    toMs: Long,
    withLocation: Boolean = true,
  ): List<Photo> {
    if (!granted()) return emptyList()
    val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN)
    val selection = "${MediaStore.Images.Media.DATE_TAKEN} >= ? AND ${MediaStore.Images.Media.DATE_TAKEN} < ?"
    val args = arrayOf(fromMs.toString(), toMs.toString())
    val photos = mutableListOf<Photo>()
    try {
      context.contentResolver
        .query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, selection, args, "${MediaStore.Images.Media.DATE_TAKEN} ASC")
        ?.use { cursor ->
          while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val location = if (withLocation) location(id) else null
            photos += Photo(id, cursor.getLong(1), location?.first, location?.second)
          }
        }
    } catch (e: SecurityException) {
      // 確かめてから読むまでの間に許可を外されたとき
      return emptyList()
    }
    return photos
  }

  private fun location(id: Long): Pair<Double, Double>? {
    if (!has(Manifest.permission.ACCESS_MEDIA_LOCATION)) return null
    return runCatching {
      val original = MediaStore.setRequireOriginal(uri(id))
      context.contentResolver.openInputStream(original)?.use { stream ->
        ExifInterface(stream).latLong?.let { it[0] to it[1] }
      }
    }.getOrNull()
  }

  fun thumbnail(
    id: Long,
    sizePx: Int,
  ): Bitmap? = runCatching { context.contentResolver.loadThumbnail(uri(id), Size(sizePx, sizePx), null) }.getOrNull()

  companion object {
    fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
  }
}
