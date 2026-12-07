// Contributors: Claude
package com.polysocial.model.user

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.polysocial.model.photo.compressWithin
import com.polysocial.model.photo.jpegOf
import com.polysocial.model.photo.prepareDecoded
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * The JPEG qualities a profile photo is tried at, best first, until it fits
 * [PROFILE_PHOTO_MAX_BYTES]. A [PROFILE_PHOTO_MAX_SIDE] px photo fits at the first unless it is
 * mostly noise; the lower ones keep even that one within the rules' limit. Its own list, not the
 * album's, since each follows its own size limits.
 */
val PROFILE_PHOTO_QUALITIES = listOf(80, 70, 60, 50, 40)

/** Outcome of [ProfilePhotoPreparer.prepare]. */
sealed interface PrepareProfilePhotoResult {
  /** The [jpeg], ready for [ProfilePhotoRepository.setPhoto]. */
  class Prepared(val jpeg: ByteArray) : PrepareProfilePhotoResult

  /**
   * The picked file can't be read as an image: not an image, damaged, or no longer readable (its
   * permission ended, or it was deleted).
   */
  data object Unreadable : PrepareProfilePhotoResult

  /** Even at the lowest quality, the photo is larger than [PROFILE_PHOTO_MAX_BYTES]. */
  data object TooLarge : PrepareProfilePhotoResult

  /** Any other failure. */
  data object UnexpectedError : PrepareProfilePhotoResult
}

/**
 * Turns a photo the student picked, from the gallery or the camera, into their profile photo (#453,
 * Architecture Diagram 3.9): decoded upright, resized so its longest side is at most
 * [PROFILE_PHOTO_MAX_SIDE] pixels, and re-encoded as one JPEG of at most [PROFILE_PHOTO_MAX_BYTES].
 * Re-encoding writes no EXIF data, so the location, the camera and the time it was taken never
 * leave the phone.
 */
interface ProfilePhotoPreparer {
  /** Prepares the image at [uri]. Never throws, but for cancellation. */
  suspend fun prepare(uri: Uri): PrepareProfilePhotoResult
}

/**
 * [ProfilePhotoPreparer] with the album's preparation (#424): the same decoding ([prepareDecoded])
 * and JPEG encoding ([jpegOf], or [encode] in tests), at the profile photo's size. The work runs on
 * [dispatcher].
 */
class AndroidProfilePhotoPreparer(
    private val resolver: ContentResolver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val encode: (Bitmap, quality: Int) -> ByteArray = ::jpegOf,
) : ProfilePhotoPreparer {
  @Inject constructor(@ApplicationContext context: Context) : this(context.contentResolver)

  override suspend fun prepare(uri: Uri): PrepareProfilePhotoResult =
      prepareDecoded(
          resolver,
          uri,
          PROFILE_PHOTO_MAX_SIDE,
          dispatcher,
          unreadable = PrepareProfilePhotoResult.Unreadable,
          failed = PrepareProfilePhotoResult.UnexpectedError,
      ) { photo ->
        compressWithin(PROFILE_PHOTO_MAX_BYTES, PROFILE_PHOTO_QUALITIES) { encode(photo, it) }
            ?.let { PrepareProfilePhotoResult.Prepared(it) } ?: PrepareProfilePhotoResult.TooLarge
      }
}
