// Contributors: Claude
package com.polysocial.ui.common

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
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
 * [photo], at most about [PROFILE_PHOTO_MAX_SIDE] pixels wide ([photoSampleSize]), so a file that
 * claims a huge size can't fill the memory: the Storage rules can't check what an image holds.
 * TalkBack reads the photo as [contentDescription]; a list row passes null (#666), since the
 * student's name next to it already says who it is.
 */
@Composable
fun StudentAvatar(
    photo: ShownPhoto?,
    modifier: Modifier = Modifier,
    contentDescription: String? = stringResource(R.string.profile_photo_description),
    initials: @Composable () -> Unit,
) {
  val image by
      produceState<ImageBitmap?>(null, photo) {
        value = photo?.let { withContext(Dispatchers.Default) { decodePhoto(it.jpeg) } }
      }
  Box(modifier.clip(CircleShape), contentAlignment = Alignment.Center) {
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
 * [jpeg] as an image, sampled down when it is larger than a profile photo; null if it isn't one.
 */
internal fun decodePhoto(jpeg: ByteArray): ImageBitmap? {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
  if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
  val options =
      BitmapFactory.Options().apply {
        inSampleSize =
            photoSampleSize(maxOf(bounds.outWidth, bounds.outHeight), PROFILE_PHOTO_MAX_SIDE)
      }
  return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)?.asImageBitmap()
}

/**
 * The power of two an image whose longest side is [longestSide] pixels is divided by when decoded,
 * so that side ends below twice [maxSide]: 1 for any photo the app prepared (at most [maxSide]).
 */
internal fun photoSampleSize(longestSide: Int, maxSide: Int): Int {
  var sample = 1
  while (longestSide / sample >= 2 * maxSide) sample *= 2
  return sample
}
