// Contributors: Claude
package com.polysocial.model.user

import android.net.Uri

/**
 * [CameraPhotoFile] for tests: [create] gives [uri] (null like a file that can't be made), and the
 * test reads how often each was called.
 */
class FakeCameraPhotoFile(var uri: Uri? = Uri.parse("content://com.polysocial.camera/photo.jpg")) :
    CameraPhotoFile {
  /** How many times [create] was called. */
  var creates = 0
    private set

  /** How many times [delete] was called. */
  var deletes = 0
    private set

  override fun create(): Uri? {
    creates++
    return uri
  }

  override fun delete(): Boolean {
    deletes++
    return true
  }
}
