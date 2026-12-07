// Contributors: Claude
package com.polysocial.model.user

import android.net.Uri
import kotlinx.coroutines.CompletableDeferred

/**
 * [ProfilePhotoPreparer] for tests: each URI in [results] prepares to its result, and any other URI
 * is [PrepareProfilePhotoResult.Unreadable], like a file that isn't an image. Set [gate] to keep
 * [prepare] suspended until the test completes it, like a large photo being resized.
 */
class FakeProfilePhotoPreparer : ProfilePhotoPreparer {
  val results: MutableMap<Uri, PrepareProfilePhotoResult> = mutableMapOf()

  /** When set, [prepare] waits for it before answering. */
  var gate: CompletableDeferred<Unit>? = null

  /** The URIs passed to [prepare], in call order. */
  val prepared = mutableListOf<Uri>()

  override suspend fun prepare(uri: Uri): PrepareProfilePhotoResult {
    prepared += uri
    gate?.await()
    return results[uri] ?: PrepareProfilePhotoResult.Unreadable
  }
}
