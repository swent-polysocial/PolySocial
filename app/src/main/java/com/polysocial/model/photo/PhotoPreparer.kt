// Contributors: Claude (Opus 5.5, Anthropic) (the photo preparation, #424, from #421's design);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.graphics.scale
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Outcome of [PhotoPreparer.prepare]. */
sealed interface PreparePhotoResult {
  /** The [photo], ready for [PhotoRepository.upload]. */
  class Prepared(val photo: PreparedPhoto) : PreparePhotoResult

  /**
   * The picked file can't be read as an image: not an image, damaged, or no longer readable (its
   * permission ended, or it was deleted).
   */
  data object Unreadable : PreparePhotoResult

  /** Even at the lowest quality, the photo doesn't fit the Storage rules' limits. */
  data object TooLarge : PreparePhotoResult

  /** Any other failure. */
  data object UnexpectedError : PreparePhotoResult
}

/**
 * Turns a photo the student picked into what the album stores (#421, Architecture Diagram 3.12):
 * decoded upright, resized ([scaledSize]: at most [FULL_PHOTO_MAX_SIDE] and [THUMBNAIL_MAX_SIDE]
 * pixels), and re-encoded as JPEG within the rules' sizes. Re-encoding writes no EXIF data, so the
 * location, the camera and the time it was taken never leave the phone.
 */
interface PhotoPreparer {
  /**
   * Prepares the image at [uri], from Android's photo picker. Never throws, but for cancellation.
   */
  suspend fun prepare(uri: Uri): PreparePhotoResult
}

/**
 * [PhotoPreparer] with [ImageDecoder] ([prepareDecoded]), which applies the EXIF orientation and
 * decodes straight to the full photo's size, so a large photo never fills memory, and
 * `Bitmap.compress`, which writes a JPEG without any EXIF ([jpegOf], or [encode] in tests). The
 * work runs on [dispatcher].
 */
class AndroidPhotoPreparer(
    private val resolver: ContentResolver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val encode: (Bitmap, quality: Int) -> ByteArray = ::jpegOf,
) : PhotoPreparer {
  @Inject constructor(@ApplicationContext context: Context) : this(context.contentResolver)

  override suspend fun prepare(uri: Uri): PreparePhotoResult =
      prepareDecoded(
          resolver,
          uri,
          FULL_PHOTO_MAX_SIDE,
          dispatcher,
          unreadable = PreparePhotoResult.Unreadable,
          failed = PreparePhotoResult.UnexpectedError,
          prepare = ::prepareFull,
      )

  /** The full photo and its thumbnail from [full], decoded at the full photo's size. */
  private fun prepareFull(full: Bitmap): PreparePhotoResult {
    val thumbnailSize =
        scaledSize(full.width, full.height, THUMBNAIL_MAX_SIDE)
            ?: return PreparePhotoResult.Unreadable
    val thumbnail = full.scale(thumbnailSize.width, thumbnailSize.height)
    try {
      val fullBytes =
          compressWithin(FULL_PHOTO_MAX_BYTES, FULL_PHOTO_QUALITIES) { encode(full, it) }
              ?: return PreparePhotoResult.TooLarge
      val thumbnailBytes =
          compressWithin(THUMBNAIL_MAX_BYTES, THUMBNAIL_QUALITIES) { encode(thumbnail, it) }
              ?: return PreparePhotoResult.TooLarge
      return PreparePhotoResult.Prepared(PreparedPhoto(fullBytes, thumbnailBytes))
    } finally {
      if (thumbnail !== full) thumbnail.recycle()
    }
  }
}

/**
 * Decodes the image at [uri] on [dispatcher], upright and scaled so its longest side is at most
 * [maxSide] ([scaledSize]), and returns what [prepare] makes of it; the bitmap is recycled after.
 * Shared by the album's photos ([AndroidPhotoPreparer]) and the profile photo (#453).
 * [ImageDecoder] applies the EXIF orientation and decodes straight to the target size, so a large
 * photo never fills memory.
 *
 * An image that can't be read (not an image, damaged, or its picker permission ended) is
 * [unreadable]; any other failure, or the work cancelled while the caller still runs, is [failed].
 * Never throws, but for the caller's cancellation.
 */
internal suspend fun <T> prepareDecoded(
    resolver: ContentResolver,
    uri: Uri,
    maxSide: Int,
    dispatcher: CoroutineDispatcher,
    unreadable: T,
    failed: T,
    prepare: (Bitmap) -> T,
): T =
    try {
      withContext(dispatcher) {
        val bitmap =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _
              ->
              // A size that can't be scaled (no pixels) keeps the decoder's, which then fails.
              scaledSize(info.size.width, info.size.height, maxSide)?.let {
                decoder.setTargetSize(it.width, it.height)
              }
              // Software pixels, which Bitmap.compress can read.
              decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        try {
          prepare(bitmap)
        } finally {
          bitmap.recycle()
        }
      }
    } catch (e: IOException) {
      // ImageDecoder.DecodeException is an IOException too: not an image, or damaged.
      unreadable
    } catch (e: SecurityException) {
      // The picker's permission for this file ended.
      unreadable
    } catch (e: CancellationException) {
      currentCoroutineContext().ensureActive()
      failed
    } catch (e: Exception) {
      failed
    }

/** [bitmap] as a JPEG at [quality], without any EXIF data, for the album and the profile photo. */
internal fun jpegOf(bitmap: Bitmap, quality: Int): ByteArray =
    ByteArrayOutputStream()
        .also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        .toByteArray()
