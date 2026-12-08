// Contributors: Claude (Opus 5.5, Anthropic) (the album's Firestore and Storage repository, #424,
// from #421's design); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.google.firebase.storage.OnProgressListener
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.google.firebase.storage.UploadTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** The JPEG content type the Storage rules require of every photo file. */
private const val JPEG = "image/jpeg"

/**
 * Uploads [bytes] to this file as a JPEG, through the Storage rules, reporting the bytes sent to
 * [onSent]: the album's files (#424) and the profile photo (#453). Cancelling the caller cancels
 * the transfer itself, not only the wait for it (Lucas's review), and the progress listener is
 * removed however the wait ends. A failure throws the SDK's exception.
 */
internal suspend fun StorageReference.uploadJpeg(bytes: ByteArray, onSent: (Long) -> Unit = {}) {
  val task = putBytes(bytes, StorageMetadata.Builder().setContentType(JPEG).build())
  val listener = OnProgressListener<UploadTask.TaskSnapshot> { onSent(it.bytesTransferred) }
  task.addOnProgressListener(listener)
  try {
    task.await()
  } catch (e: CancellationException) {
    task.cancel()
    throw e
  } finally {
    task.removeOnProgressListener(listener)
  }
}
