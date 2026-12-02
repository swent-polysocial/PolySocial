// Contributors: Claude (Opus 5.5, Anthropic) (wrote this fake for tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.net.Uri

/**
 * [PhotoPreparer] for tests: it returns [result] for every picked image, by default a small
 * prepared photo, and records the images it was asked for in [prepared].
 */
class FakePhotoPreparer(
    var result: PreparePhotoResult =
        PreparePhotoResult.Prepared(PreparedPhoto(byteArrayOf(1, 2, 3), byteArrayOf(4))),
) : PhotoPreparer {
  /** The images [prepare] was called with, in order. */
  val prepared = mutableListOf<Uri>()

  override suspend fun prepare(uri: Uri): PreparePhotoResult {
    prepared += uri
    return result
  }
}
