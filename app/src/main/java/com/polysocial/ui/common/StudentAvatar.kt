// Contributors: Claude
package com.polysocial.ui.common

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.polysocial.R
import com.polysocial.model.user.PROFILE_PHOTO_MAX_SIDE
import com.polysocial.resources.C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A student's profile photo to draw (#453), as the JPEG [jpeg] its repository read or the student
 * just uploaded. Compared by identity, on purpose: each read or upload is a new photo.
 */
class ShownPhoto(val jpeg: ByteArray)

/**
 * A round avatar (#453): [photo], cropped to fill the circle, once it decodes; otherwise, while it
 * decodes, without a photo, or when its bytes aren't an image, [initials]. [modifier] gives the
 * circle's size and the initials' background. The photo is decoded off the main thread, once per
 * [photo] and circle size, at about the circle's size ([decodePhoto]): a list's avatar doesn't hold
 * a 512 px photo (#666), and a file that claims a huge size can't fill the memory, since the
 * Storage rules can't check what an image holds. TalkBack reads the photo as [contentDescription];
 * a list row passes null (#666), since the student's name next to it already says who it is.
 */
@Composable
fun StudentAvatar(
    photo: ShownPhoto?,
    modifier: Modifier = Modifier,
    contentDescription: String? = stringResource(R.string.profile_photo_description),
    initials: @Composable () -> Unit,
) {
  BoxWithConstraints(modifier.clip(CircleShape), contentAlignment = Alignment.Center) {
    // The circle's side in pixels; a photo is never decoded larger than a profile photo.
    val side =
        maxOf(constraints.maxWidth, constraints.maxHeight).coerceIn(1, PROFILE_PHOTO_MAX_SIDE)
    val image by
        produceState<ImageBitmap?>(null, photo, side) {
          value = photo?.let { withContext(Dispatchers.Default) { decodePhoto(it.jpeg, side) } }
        }
    val decoded = image
    if (decoded == null) initials()
    else
        Image(
            decoded,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().testTag(C.Tag.profile_photo),
        )
  }
}

/**
 * [jpeg] as an image for a circle [side] pixels wide, or null if it isn't one. It is sampled down
 * while its shorter side stays at least [side], since the circle crops the rest, and always until
 * its longer side is below twice [PROFILE_PHOTO_MAX_SIDE].
 */
internal fun decodePhoto(jpeg: ByteArray, side: Int = PROFILE_PHOTO_MAX_SIDE): ImageBitmap? {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
  if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
  val longest = maxOf(bounds.outWidth, bounds.outHeight)
  val shortest = minOf(bounds.outWidth, bounds.outHeight)
  val options =
      BitmapFactory.Options().apply {
        inSampleSize =
            maxOf(
                photoSampleSize(longest, PROFILE_PHOTO_MAX_SIDE),
                photoSampleSize(shortest, side),
            )
      }
  return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)?.asImageBitmap()
}

/**
 * The power of two a side of [length] pixels is divided by when decoded, so that it ends below
 * twice [maxSide], yet at least [maxSide] once divided: 1 when [length] is below twice [maxSide].
 */
internal fun photoSampleSize(length: Int, maxSide: Int): Int {
  var sample = 1
  while (length / sample >= 2 * maxSide) sample *= 2
  return sample
}
