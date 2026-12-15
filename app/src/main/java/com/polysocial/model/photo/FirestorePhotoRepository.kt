// Contributors: Claude (Opus 5.5, Anthropic) (the album's Firestore and Storage repository, #424,
// from #421's design); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the shared offline check, #527); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (upload reports its pending photo, and resumes an
// unconfirmed create, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read, from
// Lucas Pinto Ricardo's #682 review, #394); Konstantinos Perdikeas (directed, reviewed and owns
// it).
package com.polysocial.model.photo

import com.google.firebase.FirebaseException
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.eventFromFirestore
import com.polysocial.model.event.isReadableEventId
import com.polysocial.model.firebase.isOffline
import com.polysocial.model.firebase.newRandomToken
import com.polysocial.model.network.NetworkMonitor
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.tasks.await

/**
 * [PhotoRepository] on Firestore and Cloud Storage (#421, Architecture Diagram 3.12).
 *
 * Every write runs in a Firestore transaction, which Firestore runs only against the server, so it
 * fails offline instead of being queued, like registrations and chat messages. Before writing, it
 * checks [NetworkMonitor] and reads from the server (`Source.SERVER`): the event, for the
 * `expiresAt` the rules require (the check-in window's end + 30 days, [checkInWindow]), and the
 * student's own photos, for their free slot. The rules let a student read only their own pending
 * photos and nobody a missing one, so a slot is checked through that query, never by reading the
 * slot's document.
 *
 * Files are read and written with the Storage SDK through the Storage rules, never with a download
 * URL. Storage retries an upload for as long as the [FirebaseStorage] instance allows (the app sets
 * it in `FirebaseModule`), so a lost connection ends in [UploadPhotoResult.NetworkError].
 *
 * @param clock the device's time, to hide expired photos ([albumOf]).
 */
class FirestorePhotoRepository(
    private val database: () -> FirebaseFirestore,
    private val files: () -> FirebaseStorage,
    private val auth: AuthRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : PhotoRepository {
  private val db: FirebaseFirestore
    get() = database()

  private fun photos(eventId: String): CollectionReference =
      db.collection(EVENTS_COLLECTION).document(eventId).collection(PHOTOS_COLLECTION)

  /** One of the two album queries' latest answer. */
  private class Answer(val photos: List<Photo>, val fromCache: Boolean)

  /**
   * Listens to the album's two queries, `status == "ready"` and `uploaderId == <UID>`, including
   * metadata changes so the album learns when it shows only the cache, and emits [albumOf] of both
   * once each has answered. A malformed document is left out. Nobody signed in, an invalid ID or a
   * read the rules refuse (`PERMISSION_DENIED`) ends the flow with [AlbumPhotos.NotAllowed]; any
   * other failure (another listener error, a snapshot that can't be read) with [AlbumPhotos.Error].
   */
  override fun observePhotos(eventId: String): Flow<AlbumPhotos> = callbackFlow {
    var ready: Answer? = null
    var own: Answer? = null
    fun fail(result: AlbumPhotos = AlbumPhotos.Error) {
      trySend(result)
      close()
    }
    fun failWith(failure: FirebaseFirestoreException?) =
        fail(
            if (failure?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                AlbumPhotos.NotAllowed
            else AlbumPhotos.Error
        )
    fun publish() {
      val readyAnswer = ready ?: return
      val ownAnswer = own ?: return
      trySend(
          AlbumPhotos.Photos(
              albumOf(readyAnswer.photos, ownAnswer.photos, clock.instant()),
              readyAnswer.fromCache || ownAnswer.fromCache,
          )
      )
    }
    fun answerOf(snapshot: QuerySnapshot) =
        Answer(
            snapshot.documents.mapNotNull { photoFromFirestore(eventId, it.id, it.data.orEmpty()) },
            snapshot.metadata.isFromCache,
        )
    // Nothing in this try suspends, so it can't catch the collector's cancellation.
    val registrations: List<ListenerRegistration> =
        try {
          val uid = auth.currentUser()?.uid
          if (uid == null || !isReadableEventId(eventId)) {
            fail(AlbumPhotos.NotAllowed)
            emptyList()
          } else {
            val album = photos(eventId)
            listOf(
                album.whereEqualTo(STATUS_FIELD, READY_STATUS).addSnapshotListener(
                    MetadataChanges.INCLUDE
                ) { snapshot, failure ->
                  if (failure != null || snapshot == null) failWith(failure)
                  else
                      try {
                        ready = answerOf(snapshot)
                        publish()
                      } catch (e: Exception) {
                        // Thrown here, it would crash the app on Firestore's callback thread.
                        fail()
                      }
                },
                album.whereEqualTo(UPLOADER_ID_FIELD, uid).addSnapshotListener(
                    MetadataChanges.INCLUDE
                ) { snapshot, failure ->
                  if (failure != null || snapshot == null) failWith(failure)
                  else
                      try {
                        own = answerOf(snapshot)
                        publish()
                      } catch (e: Exception) {
                        fail()
                      }
                },
            )
          }
        } catch (e: Exception) {
          fail()
          emptyList()
        }
    awaitClose { registrations.forEach(ListenerRegistration::remove) }
  }
      .buffer(Channel.CONFLATED)
      .catch { failure ->
        if (failure is CancellationException) throw failure
        emit(AlbumPhotos.Error)
      }

  /**
   * Reads the event (a refused or missing one is [UploadPhotoResult.NotAllowed]), then the
   * student's own photo documents for a free slot (a malformed one holds its slot too), then
   * creates the document. When the create is refused, the documents are read again and the slot's
   * upload ID tells why: this upload's own (an attempt whose answer was lost was applied, and the
   * SDK's retry hit it) goes on to the files; another (another of the student's phones took the
   * slot) tries the next free slot; no document means the rules refuse it,
   * [UploadPhotoResult.NotAllowed]. So a lost answer never adds the photo twice. With
   * [resumeUploadId], the student's documents are read first for the one holding it, as
   * [PhotoRepository.upload] says.
   */
  override suspend fun upload(
      eventId: String,
      photo: PreparedPhoto,
      resumeUploadId: String?,
      onStart: (uploadId: String) -> Unit,
      onCreated: (Photo) -> Unit,
      onProgress: (Float) -> Unit,
  ): UploadPhotoResult {
    if (!isReadableEventId(eventId)) return UploadPhotoResult.NotAllowed
    val uid = auth.currentUser()?.uid ?: return UploadPhotoResult.NotSignedIn
    if (!photo.fitsLimits) return UploadPhotoResult.InvalidPhoto
    if (!network.isOnline()) return UploadPhotoResult.NetworkError
    return uploading {
      val expiresAt = expiresAtOf(eventId) ?: return@uploading UploadPhotoResult.NotAllowed
      if (resumeUploadId != null) {
        // A create whose answer was lost may have been applied: finish that document, if it is.
        val resumed = ownDocuments(eventId, uid).find { uploadIdOf(it.data) == resumeUploadId }
        if (resumed?.data?.get(STATUS_FIELD) == READY_STATUS) {
          return@uploading UploadPhotoResult.Uploaded(resumed.id)
        }
        if (resumed != null) {
          val id = resumed.id
          onCreated(Photo(eventId, id, uid, resumeUploadId, PhotoStatus.UPLOADING, null, expiresAt))
          return@uploading finish(eventId, uid, id, resumeUploadId, photo, onProgress)
        }
      }
      val uploadId = newRandomToken()
      onStart(uploadId)
      repeat(MAX_PHOTOS_PER_STUDENT) {
        val taken = ownDocuments(eventId, uid).mapTo(mutableSetOf()) { it.id }
        val slot =
            (0 until MAX_PHOTOS_PER_STUDENT).firstOrNull { photoId(uid, it) !in taken }
                ?: return@uploading UploadPhotoResult.LimitReached
        val id = photoId(uid, slot)
        if (!create(eventId, id, uid, uploadId, expiresAt)) {
          val stored =
              ownDocuments(eventId, uid).find { it.id == id }
                  ?: return@uploading UploadPhotoResult.NotAllowed
          if (uploadIdOf(stored.data) != uploadId) return@repeat
        }
        onCreated(Photo(eventId, id, uid, uploadId, PhotoStatus.UPLOADING, null, expiresAt))
        return@uploading finish(eventId, uid, id, uploadId, photo, onProgress)
      }
      // Every attempt lost its slot to another phone: something else is wrong.
      UploadPhotoResult.UnexpectedError
    }
  }

  /**
   * Finds [pending] among the student's own photos on the server, by its ID **and** upload ID: a
   * photo added since in the same slot is another photo, so [pending] is
   * [UploadPhotoResult.NotFound] and the new one is never overwritten. Then finishes it.
   */
  override suspend fun retryUpload(
      pending: Photo,
      photo: PreparedPhoto,
      onProgress: (Float) -> Unit,
  ): UploadPhotoResult {
    val uid = auth.currentUser()?.uid ?: return UploadPhotoResult.NotSignedIn
    if (!photo.fitsLimits) return UploadPhotoResult.InvalidPhoto
    if (pending.uploaderId != uid || !isReadableEventId(pending.eventId)) {
      return UploadPhotoResult.NotAllowed
    }
    if (!network.isOnline()) return UploadPhotoResult.NetworkError
    return uploading {
      val stored =
          ownPhotos(pending.eventId, uid).find {
            it.id == pending.id && it.uploadId == pending.uploadId
          } ?: return@uploading UploadPhotoResult.NotFound
      if (stored.status == PhotoStatus.READY) UploadPhotoResult.Uploaded(stored.id)
      else finish(stored.eventId, uid, stored.id, stored.uploadId, photo, onProgress)
    }
  }

  override suspend fun readThumbnail(photo: Photo): PhotoBytesResult =
      read(thumbnailPath(photo.eventId, photo.id, photo.uploadId), THUMBNAIL_MAX_BYTES)

  override suspend fun readFullPhoto(photo: Photo): PhotoBytesResult =
      read(fullPhotoPath(photo.eventId, photo.id, photo.uploadId), FULL_PHOTO_MAX_BYTES)

  /**
   * Reads the file at [path], at most [maxBytes] long (the Storage rules' limit, so a larger file
   * is a failure, never a large allocation).
   */
  private suspend fun read(path: String, maxBytes: Int): PhotoBytesResult {
    if (!network.isOnline()) return PhotoBytesResult.NetworkError
    return try {
      PhotoBytesResult.Bytes(files().reference.child(path).getBytes(maxBytes.toLong()).await())
    } catch (e: StorageException) {
      when (storageFailureOf(e)) {
        StorageFailure.NOT_ALLOWED -> PhotoBytesResult.NotAllowed
        StorageFailure.NOT_FOUND -> PhotoBytesResult.NotFound
        StorageFailure.NETWORK -> PhotoBytesResult.NetworkError
        StorageFailure.UNEXPECTED -> PhotoBytesResult.UnexpectedError
      }
    } catch (e: CancellationException) {
      currentCoroutineContext().ensureActive()
      PhotoBytesResult.UnexpectedError
    } catch (e: Exception) {
      PhotoBytesResult.UnexpectedError
    }
  }

  /**
   * Deletes the student's own [photo]'s document if it is still that upload (its upload ID): a
   * photo added since in the same slot is another photo, which stays. A document already gone, or
   * replaced, is [DeletePhotoResult.Deleted] without writing. The transaction reads the document
   * first, so a replacement written meanwhile is never deleted; the rules refuse reading a missing
   * document, so a refusal is checked against the server's documents again, which also makes an
   * attempt whose answer was lost (and the SDK retried) [DeletePhotoResult.Deleted].
   */
  override suspend fun delete(photo: Photo): DeletePhotoResult {
    val uid = auth.currentUser()?.uid ?: return DeletePhotoResult.NotSignedIn
    if (photo.uploaderId != uid || !isReadableEventId(photo.eventId)) {
      return DeletePhotoResult.NotAllowed
    }
    if (!network.isOnline()) return DeletePhotoResult.NetworkError
    return try {
      if (isStored(photo.eventId, uid, photo.id, photo.uploadId)) {
        val document = photos(photo.eventId).document(photo.id)
        try {
          db.runTransaction { transaction ->
                if (uploadIdOf(transaction.get(document).data) == photo.uploadId) {
                  transaction.delete(document)
                }
              }
              .await()
        } catch (e: FirebaseFirestoreException) {
          val gone =
              e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED &&
                  !isStored(photo.eventId, uid, photo.id, photo.uploadId)
          if (!gone) throw e
        }
      }
      DeletePhotoResult.Deleted
    } catch (e: FirebaseException) {
      if (e.isOffline()) DeletePhotoResult.NetworkError else DeletePhotoResult.UnexpectedError
    } catch (e: CancellationException) {
      currentCoroutineContext().ensureActive()
      DeletePhotoResult.UnexpectedError
    } catch (e: Exception) {
      DeletePhotoResult.UnexpectedError
    }
  }

  /**
   * The `expiresAt` the rules require of a new photo of [eventId]: its check-in window's end + 30
   * days, from the event read on the server. Null when the event is missing or malformed; a read
   * the rules refuse throws, which [uploading] maps to [UploadPhotoResult.NotAllowed] too.
   */
  private suspend fun expiresAtOf(eventId: String): Instant? {
    val snapshot = db.collection(EVENTS_COLLECTION).document(eventId).get(Source.SERVER).await()
    if (!snapshot.exists()) return null
    val event = eventFromFirestore(eventId, snapshot.data.orEmpty()) ?: return null
    return checkInWindow(event).expiresAt
  }

  /** The student [uid]'s photo documents at [eventId], read on the server. */
  private suspend fun ownDocuments(eventId: String, uid: String): List<DocumentSnapshot> =
      photos(eventId).whereEqualTo(UPLOADER_ID_FIELD, uid).get(Source.SERVER).await().documents

  /**
   * The data of the student [uid]'s document [id] at [eventId] on the server if it holds the upload
   * ID [uploadId], malformed or not, or null.
   */
  private suspend fun storedData(eventId: String, uid: String, id: String, uploadId: String) =
      ownDocuments(eventId, uid)
          .find { it.id == id && uploadIdOf(it.data) == uploadId }
          ?.let { it.data.orEmpty() }

  /** Whether [storedData] finds the document. */
  private suspend fun isStored(eventId: String, uid: String, id: String, uploadId: String) =
      storedData(eventId, uid, id, uploadId) != null

  /**
   * Whether a commit that failed may still have been applied: its answer timed out, or the
   * connection dropped after sending it (Lucas's review). The server's documents then tell, by the
   * upload's own ID.
   */
  private fun FirebaseFirestoreException.mayHaveCommitted() =
      code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
          code == FirebaseFirestoreException.Code.UNAVAILABLE

  /** The upload ID in a photo document's [data], or null when it has none. */
  private fun uploadIdOf(data: Map<String, Any?>?): String? = data?.get(UPLOAD_ID_FIELD) as? String

  /** The student [uid]'s photos at [eventId], read on the server, malformed ones left out. */
  private suspend fun ownPhotos(eventId: String, uid: String): List<Photo> =
      ownDocuments(eventId, uid).mapNotNull {
        photoFromFirestore(eventId, it.id, it.data.orEmpty())
      }

  /**
   * Creates the photo [id]'s document, or false when the rules refuse it. A commit whose answer is
   * lost counts as created when the server holds the document with this [uploadId], so Add never
   * takes a second slot for it.
   */
  private suspend fun create(
      eventId: String,
      id: String,
      uid: String,
      uploadId: String,
      expiresAt: Instant,
  ): Boolean {
    val document = photos(eventId).document(id)
    return try {
      db.runTransaction { transaction ->
            transaction.set(document, newPhotoFirestoreMap(uid, uploadId, expiresAt))
          }
          .await()
      true
    } catch (e: FirebaseFirestoreException) {
      when {
        e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> false
        e.mayHaveCommitted() && isStored(eventId, uid, id, uploadId) -> true
        else -> throw e
      }
    }
  }

  /**
   * Uploads the thumbnail, then the full photo, then marks the photo [id] `ready` in a transaction
   * that reads it first: only while it is still this upload (its [uploadId]), and only once, so an
   * attempt whose answer was lost and that the SDK retries finds it `ready` and succeeds. A photo
   * deleted or replaced meanwhile is [UploadPhotoResult.NotFound]; the rules refuse reading a
   * missing document, so a refusal is checked against the server's documents again.
   *
   * [onProgress] hears 0 first, then the share of both files' bytes sent, from the Storage SDK's
   * progress listener, each only when it grows.
   */
  private suspend fun finish(
      eventId: String,
      uid: String,
      id: String,
      uploadId: String,
      photo: PreparedPhoto,
      onProgress: (Float) -> Unit,
  ): UploadPhotoResult {
    val root = files().reference
    val progress = UploadProgress(photo.thumbnail.size + photo.full.size, onProgress)
    root.child(thumbnailPath(eventId, id, uploadId)).uploadJpeg(photo.thumbnail) {
      progress.sent(it)
    }
    root.child(fullPhotoPath(eventId, id, uploadId)).uploadJpeg(photo.full) {
      progress.sent(photo.thumbnail.size + it)
    }
    val document = photos(eventId).document(id)
    return try {
      db.runTransaction { transaction ->
            val data = transaction.get(document).data
            when {
              uploadIdOf(data) != uploadId -> UploadPhotoResult.NotFound
              data?.get(STATUS_FIELD) == READY_STATUS -> UploadPhotoResult.Uploaded(id)
              else -> {
                transaction.update(document, STATUS_FIELD, READY_STATUS)
                UploadPhotoResult.Uploaded(id)
              }
            }
          }
          .await()
    } catch (e: FirebaseFirestoreException) {
      when {
        e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED &&
            !isStored(eventId, uid, id, uploadId) -> UploadPhotoResult.NotFound
        // The answer was lost: `ready` on the server, for this upload, means it was applied.
        e.mayHaveCommitted() &&
            storedData(eventId, uid, id, uploadId)?.get(STATUS_FIELD) == READY_STATUS ->
            UploadPhotoResult.Uploaded(id)
        else -> throw e
      }
    }
  }

  /**
   * Runs an upload's [block] and maps what it throws: a refusal by either set of rules is
   * [UploadPhotoResult.NotAllowed], a connection failure [UploadPhotoResult.NetworkError], anything
   * else [UploadPhotoResult.UnexpectedError]. A document already written stays `uploading`, for a
   * Retry.
   */
  private suspend fun uploading(block: suspend () -> UploadPhotoResult): UploadPhotoResult =
      try {
        block()
      } catch (e: StorageException) {
        when (storageFailureOf(e)) {
          StorageFailure.NOT_ALLOWED -> UploadPhotoResult.NotAllowed
          StorageFailure.NETWORK -> UploadPhotoResult.NetworkError
          StorageFailure.NOT_FOUND,
          StorageFailure.UNEXPECTED -> UploadPhotoResult.UnexpectedError
        }
      } catch (e: FirebaseFirestoreException) {
        when {
          e.isOffline() -> UploadPhotoResult.NetworkError
          e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
              UploadPhotoResult.NotAllowed
          else -> UploadPhotoResult.UnexpectedError
        }
      } catch (e: FirebaseException) {
        UploadPhotoResult.UnexpectedError
      } catch (e: CancellationException) {
        // A task cancelled while the caller still runs is a failure; a cancelled caller rethrows.
        currentCoroutineContext().ensureActive()
        UploadPhotoResult.UnexpectedError
      } catch (e: Exception) {
        UploadPhotoResult.UnexpectedError
      }
}

/**
 * Reports an upload of [total] bytes to [onProgress] as a share from 0 to 1, starting at 0, and
 * then only when it grows: the SDK's listener may repeat a value, and runs on the main thread while
 * the upload's coroutine may not, hence the lock.
 */
private class UploadProgress(private val total: Int, private val onProgress: (Float) -> Unit) {
  private var reported = 0f

  init {
    onProgress(0f)
  }

  /** [bytes] of the [total] are sent. */
  @Synchronized
  fun sent(bytes: Long) {
    val share = (bytes.toFloat() / total).coerceIn(0f, 1f)
    if (share > reported) {
      reported = share
      onProgress(share)
    }
  }
}
