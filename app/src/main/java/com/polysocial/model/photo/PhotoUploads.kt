// Contributors: Claude (Opus 5.5, Anthropic) (the queue of photos being added, #388; Retry after a
// lost create answer, after Lucas's review; a cancelled task kept for Retry; each photo bound to
// its account and a finish told apart by event and upload, after Lucas's #637 review);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.net.Uri
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthSessionSource
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A photo this phone is adding to the album of the event [eventId] for [uploaderId] (#388), shown
 * as a tile until the album lists it as ready.
 *
 * @property id this phone's own ID for it, for [PhotoUploads.retry].
 * @property pending its document once written, so a Retry finishes that same photo; null before.
 * @property uploadId the upload ID of its last attempt, from before its create: if the create was
 *   applied but its answer lost, [pending] stays null and a Retry finds that document by this ID
 *   ([PhotoRepository.upload]'s `resumeUploadId`) instead of taking another slot.
 * @property progress the share of its files sent, from 0 to 1.
 * @property failed whether it stopped, with its picture kept on this phone for a Retry.
 */
data class LocalUpload(
    val id: Long,
    val eventId: String,
    val uploaderId: String,
    val pending: Photo?,
    val progress: Float,
    val failed: Boolean,
    val uploadId: String? = null,
)

/** [count] photos picked for the album of [eventId] that couldn't be added, for a notice. */
data class PhotosNotAdded(val eventId: String, val count: Int)

/**
 * The photos being added on this phone (#388), kept for the whole app rather than one screen, so an
 * upload goes on after leaving the album, and a failed one keeps its prepared picture for Retry.
 * Only this process keeps them: once the app is closed, a photo left `uploading` is shown from the
 * album's listing, and [finish] completes it with the photo picked again.
 *
 * Photos are prepared and uploaded one at a time, in the order picked, so they take the student's
 * slots in that order and share the connection. A picked file that can't be read or prepared, or a
 * photo the rules refuse (adding closed, the limit reached on another phone), is dropped and
 * counted in [notAdded]; a lost connection or any other failure keeps it as [LocalUpload.failed].
 *
 * Each photo belongs to the account that picked it ([LocalUpload.uploaderId]): once [sessions]
 * reports another account or a sign-out, that account's photos and pictures are forgotten, and a
 * photo whose turn comes under another account is forgotten instead of sent, without a notice.
 */
@Singleton
class PhotoUploads(
    private val photos: PhotoRepository,
    private val preparer: PhotoPreparer,
    private val auth: AuthRepository,
    sessions: AuthSessionSource,
    private val scope: CoroutineScope,
) {
  @Inject
  constructor(
      photos: PhotoRepository,
      preparer: PhotoPreparer,
      auth: AuthRepository,
      sessions: AuthSessionSource,
  ) : this(photos, preparer, auth, sessions, CoroutineScope(SupervisorJob() + Dispatchers.Default))

  private val current = MutableStateFlow<List<LocalUpload>>(emptyList())
  private val dropped = MutableSharedFlow<PhotosNotAdded>(extraBufferCapacity = DROPPED_BUFFER)
  private val pictures = ConcurrentHashMap<Long, PreparedPhoto>()
  private val ids = AtomicLong()
  private val queue = Mutex()

  /** Every photo being added or failed on this phone, in the order picked. */
  val uploads: StateFlow<List<LocalUpload>> = current.asStateFlow()

  /** Photos that couldn't be added, once per pick or Retry that dropped some. */
  val notAdded: SharedFlow<PhotosNotAdded> = dropped.asSharedFlow()

  init {
    scope.launch { sessions.uidChanges().collect { uid -> forgetAllBut(uid) } }
  }

  /** Adds the photos at [uris] to the album of [eventId], for the signed-in student. */
  fun add(eventId: String, uris: List<Uri>) {
    val uid = auth.currentUser()?.uid ?: return
    val batch = uris.map { it to newUpload(eventId, uid, pending = null) }
    if (batch.isEmpty()) return
    scope.launch {
      queue.withLock {
        val lost = batch.count { (uri, upload) -> !run(upload) { prepareAndUpload(upload, uri) } }
        report(eventId, uid, lost)
      }
    }
  }

  /** Retries the failed upload [id] with the picture this phone kept for it. */
  fun retry(id: Long) {
    val upload = current.value.find { it.id == id && it.failed } ?: return
    if (upload.uploaderId != auth.currentUser()?.uid) return
    val picture = pictures[id] ?: return
    restart(id)
    scope.launch {
      queue.withLock {
        val added = run(upload) { send(upload, picture) }
        report(upload.eventId, upload.uploaderId, if (added) 0 else 1)
      }
    }
  }

  /**
   * Finishes [pending], a photo left `uploading` that this phone no longer has the picture of, with
   * the photo picked again at [uri]: the same slot and upload ID ([PhotoRepository.retryUpload]).
   * Ignored while that same photo is being finished; slot IDs repeat across events and a slot can
   * be used again, so the event, the slot and the upload ID together tell which photo it is.
   */
  fun finish(pending: Photo, uri: Uri) {
    if (pending.uploaderId != auth.currentUser()?.uid) return
    if (current.value.any { it.pending?.isSamePhoto(pending) == true }) return
    val upload = newUpload(pending.eventId, pending.uploaderId, pending)
    scope.launch {
      queue.withLock {
        val added = run(upload) { prepareAndUpload(upload, uri) }
        report(upload.eventId, upload.uploaderId, if (added) 0 else 1)
      }
    }
  }

  private fun newUpload(eventId: String, uid: String, pending: Photo?): LocalUpload {
    val upload = LocalUpload(ids.incrementAndGet(), eventId, uid, pending, 0f, failed = false)
    current.update { it + upload }
    return upload
  }

  /**
   * Runs [attempt] for [upload], and false when its photo is dropped. Any exception the repository
   * or the preparer didn't map keeps it for a Retry, and so does a task cancelled while the queue
   * still runs (a Firebase task cancelled), so the photo is never left sending and the rest of its
   * pick still goes; the queue's own cancellation is let through.
   */
  private suspend fun run(upload: LocalUpload, attempt: suspend () -> Boolean): Boolean =
      try {
        attempt()
      } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        fail(upload.id)
        true
      } catch (e: Exception) {
        fail(upload.id)
        true
      }

  private fun Photo.isSamePhoto(other: Photo) =
      eventId == other.eventId && id == other.id && uploadId == other.uploadId

  private suspend fun prepareAndUpload(upload: LocalUpload, uri: Uri): Boolean {
    if (!isStillQueued(upload)) return true
    val prepared = preparer.prepare(uri)
    if (prepared !is PreparePhotoResult.Prepared) {
      drop(upload.id)
      return false
    }
    pictures[upload.id] = prepared.photo
    return send(upload, prepared.photo)
  }

  /** Uploads [picture] for [upload]: a retry of its pending photo once it has one. */
  private suspend fun send(upload: LocalUpload, picture: PreparedPhoto): Boolean {
    // Checked right before the repository reads the signed-in account, with no suspension between:
    // another account can only sign in after a sign-out, so it can't take this photo.
    if (!isStillQueued(upload)) return true
    val progress = { share: Float -> change(upload.id) { it.copy(progress = share) } }
    val latest = current.value.find { it.id == upload.id }
    val pending = latest?.pending
    val result =
        if (pending != null) photos.retryUpload(pending, picture, progress)
        else
            photos.upload(
                upload.eventId,
                picture,
                resumeUploadId = latest?.uploadId,
                onStart = { id -> change(upload.id) { it.copy(uploadId = id) } },
                onCreated = { photo -> change(upload.id) { it.copy(pending = photo) } },
                onProgress = progress,
            )
    return when (result) {
      is UploadPhotoResult.Uploaded,
      UploadPhotoResult.NotFound -> {
        // Added, or deleted meanwhile: the album's listing shows it as it is.
        remove(upload.id)
        true
      }
      UploadPhotoResult.NetworkError,
      UploadPhotoResult.NotSignedIn,
      UploadPhotoResult.UnexpectedError -> {
        fail(upload.id)
        true
      }
      UploadPhotoResult.InvalidPhoto,
      UploadPhotoResult.LimitReached,
      UploadPhotoResult.NotAllowed -> {
        drop(upload.id)
        false
      }
    }
  }

  /**
   * Whether [upload] still waits for its account: forgotten if another account or nobody is signed
   * in now, or if [forgetAllBut] already forgot it. A forgotten photo isn't counted as not added.
   */
  private fun isStillQueued(upload: LocalUpload): Boolean {
    if (auth.currentUser()?.uid == upload.uploaderId && current.value.any { it.id == upload.id }) {
      return true
    }
    remove(upload.id)
    return false
  }

  /** Forgets every photo and picture of an account other than [uid], the one signed in now. */
  private fun forgetAllBut(uid: String?) =
      current.value.filter { it.uploaderId != uid }.forEach { remove(it.id) }

  private fun restart(id: Long) = change(id) { it.copy(progress = 0f, failed = false) }

  private fun fail(id: Long) = change(id) { it.copy(failed = true) }

  private fun drop(id: Long) = remove(id)

  private fun remove(id: Long) {
    pictures.remove(id)
    current.update { uploads -> uploads.filterNot { it.id == id } }
  }

  private fun change(id: Long, transform: (LocalUpload) -> LocalUpload) =
      current.update { uploads ->
        uploads.map { if (it.id == id) transform(it) else it }
      }

  /** Tells [uid]'s album of [eventId] that [count] photos weren't added, if [uid] is still in. */
  private fun report(eventId: String, uid: String, count: Int) {
    if (count > 0 && auth.currentUser()?.uid == uid) {
      dropped.tryEmit(PhotosNotAdded(eventId, count))
    }
  }

  private companion object {
    const val DROPPED_BUFFER = 8
  }
}
