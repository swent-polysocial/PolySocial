// Contributors: Claude (Opus 5.5, Anthropic) (the album's Firestore and Storage repository, #424,
// from #421's design); Konstantinos Perdikeas (directed, reviewed and owns it).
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
import com.google.firebase.storage.StorageMetadata
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.chat.isOffline
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.eventFromFirestore
import com.polysocial.model.event.isReadableEventId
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

/** The JPEG content type the Storage rules require of both files. */
private const val JPEG = "image/jpeg"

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
   * once each has answered. A malformed document is left out. Any failure (nobody signed in, an
   * invalid ID, a refused read, a listener error) ends the flow with [AlbumPhotos.Error].
   */
  override fun observePhotos(eventId: String): Flow<AlbumPhotos> = callbackFlow {
    var ready: Answer? = null
    var own: Answer? = null
    fun fail() {
      trySend(AlbumPhotos.Error)
      close()
    }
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
            fail()
            emptyList()
          } else {
            val album = photos(eventId)
            listOf(
                album.whereEqualTo(STATUS_FIELD, READY_STATUS).addSnapshotListener(
                    MetadataChanges.INCLUDE
                ) { snapshot, failure ->
                  if (failure != null || snapshot == null) fail()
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
                  if (failure != null || snapshot == null) fail()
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
   * student's own photos for a free slot, then creates the document. A slot another of the
   * student's phones took meanwhile makes the create fail: the photos are read again and the next
   * free slot tried; any other refusal of the create is [UploadPhotoResult.NotAllowed].
   */
  override suspend fun upload(eventId: String, photo: PreparedPhoto): UploadPhotoResult {
    if (!isReadableEventId(eventId)) return UploadPhotoResult.NotAllowed
    val uid = auth.currentUser()?.uid ?: return UploadPhotoResult.NotSignedIn
    if (!photo.fitsLimits) return UploadPhotoResult.InvalidPhoto
    if (!network.isOnline()) return UploadPhotoResult.NetworkError
    return uploading {
      val expiresAt = expiresAtOf(eventId) ?: return@uploading UploadPhotoResult.NotAllowed
      val uploadId = newRandomToken()
      repeat(MAX_PHOTOS_PER_STUDENT) {
        val taken = ownDocumentIds(eventId, uid)
        val slot =
            (0 until MAX_PHOTOS_PER_STUDENT).firstOrNull { photoId(uid, it) !in taken }
                ?: return@uploading UploadPhotoResult.LimitReached
        val id = photoId(uid, slot)
        if (create(eventId, id, uid, uploadId, expiresAt)) {
          return@uploading finish(eventId, id, uploadId, photo)
        }
        if (id !in ownDocumentIds(eventId, uid)) {
          return@uploading UploadPhotoResult.NotAllowed
        }
      }
      // Every attempt lost its slot to another phone: something else is wrong.
      UploadPhotoResult.UnexpectedError
    }
  }

  /** Finds [pending] among the student's own photos on the server, then finishes it. */
  override suspend fun retryUpload(pending: Photo, photo: PreparedPhoto): UploadPhotoResult {
    val uid = auth.currentUser()?.uid ?: return UploadPhotoResult.NotSignedIn
    if (!photo.fitsLimits) return UploadPhotoResult.InvalidPhoto
    if (pending.uploaderId != uid || !isReadableEventId(pending.eventId)) {
      return UploadPhotoResult.NotAllowed
    }
    if (!network.isOnline()) return UploadPhotoResult.NetworkError
    return uploading {
      val stored =
          ownPhotos(pending.eventId, uid).find { it.id == pending.id }
              ?: return@uploading UploadPhotoResult.NotFound
      if (stored.status == PhotoStatus.READY) UploadPhotoResult.Uploaded(stored.id)
      else finish(stored.eventId, stored.id, stored.uploadId, photo)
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
   * Deletes the student's own [photo]'s document, once the server shows it still exists: the rules
   * refuse deleting a missing document, which is already [DeletePhotoResult.Deleted].
   */
  override suspend fun delete(photo: Photo): DeletePhotoResult {
    val uid = auth.currentUser()?.uid ?: return DeletePhotoResult.NotSignedIn
    if (photo.uploaderId != uid || !isReadableEventId(photo.eventId)) {
      return DeletePhotoResult.NotAllowed
    }
    if (!network.isOnline()) return DeletePhotoResult.NetworkError
    return try {
      if (photo.id in ownDocumentIds(photo.eventId, uid)) {
        val document = photos(photo.eventId).document(photo.id)
        db.runTransaction { transaction -> transaction.delete(document) }.await()
      }
      DeletePhotoResult.Deleted
    } catch (e: FirebaseException) {
      if ((e as? FirebaseFirestoreException)?.isOffline() == true) DeletePhotoResult.NetworkError
      else DeletePhotoResult.UnexpectedError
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
   * The IDs of the student [uid]'s photo documents at [eventId], malformed ones included: a slot
   * holding any document is taken (the rules refuse creating over it), and only its uploader can
   * delete it.
   */
  private suspend fun ownDocumentIds(eventId: String, uid: String): Set<String> =
      ownDocuments(eventId, uid).mapTo(mutableSetOf()) { it.id }

  /** The student [uid]'s photos at [eventId], read on the server, malformed ones left out. */
  private suspend fun ownPhotos(eventId: String, uid: String): List<Photo> =
      ownDocuments(eventId, uid).mapNotNull {
        photoFromFirestore(eventId, it.id, it.data.orEmpty())
      }

  /** Creates the photo [id]'s document, or false when the rules refuse it. */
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
      if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false else throw e
    }
  }

  /** Uploads the thumbnail, then the full photo, then marks the photo [id] `ready`. */
  private suspend fun finish(
      eventId: String,
      id: String,
      uploadId: String,
      photo: PreparedPhoto,
  ): UploadPhotoResult {
    val root = files().reference
    val metadata = StorageMetadata.Builder().setContentType(JPEG).build()
    root.child(thumbnailPath(eventId, id, uploadId)).putBytes(photo.thumbnail, metadata).await()
    root.child(fullPhotoPath(eventId, id, uploadId)).putBytes(photo.full, metadata).await()
    val document = photos(eventId).document(id)
    db.runTransaction { transaction -> transaction.update(document, STATUS_FIELD, READY_STATUS) }
        .await()
    return UploadPhotoResult.Uploaded(id)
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
