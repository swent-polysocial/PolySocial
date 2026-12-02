// Contributors: Claude (Opus 5.5, Anthropic) (the photo mapping's tests, written test-first, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.storage.StorageException
import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/** Reading and writing a photo document, and classifying Storage's failures. */
@RunWith(AndroidJUnit4::class)
class FirestorePhotoMappingTest {
  private val created = Instant.parse("2026-12-02T18:00:00.123456Z")
  private val expires = Instant.parse("2027-01-01T21:00:00.654321Z")
  private val uploadId = "AbCdEfGhIjKlMnOpQr_-09"

  private val stored: Map<String, Any?> =
      mapOf(
          "uploaderId" to "u1",
          "uploadId" to uploadId,
          "createdAt" to Timestamp(created.epochSecond, created.nano),
          "status" to "ready",
          "expiresAt" to Timestamp(expires.epochSecond, expires.nano),
      )

  @Test
  fun aStoredPhoto_isReadWithItsFullPrecision() {
    assertEquals(
        Photo("e1", "u1_0", "u1", uploadId, PhotoStatus.READY, created, expires),
        photoFromFirestore("e1", "u1_0", stored),
    )
    assertEquals(
        PhotoStatus.UPLOADING,
        photoFromFirestore("e1", "u1_0", stored + ("status" to "uploading"))!!.status,
    )
  }

  @Test
  fun aPhotoWaitingForTheServersTime_hasNoCreatedAt() {
    assertNull(photoFromFirestore("e1", "u1_0", stored + ("createdAt" to null))!!.createdAt)
    assertNull(photoFromFirestore("e1", "u1_0", stored - "createdAt")!!.createdAt)
  }

  @Test
  fun aMalformedDocument_isSkipped() {
    for (broken in
        listOf(
            stored - "uploaderId",
            stored + ("uploaderId" to 7),
            stored + ("uploaderId" to ""),
            stored - "uploadId",
            stored + ("uploadId" to "short"),
            stored + ("uploadId" to uploadId.drop(1)),
            stored + ("uploadId" to "${uploadId}A"),
            stored + ("uploadId" to "$uploadId/"),
            stored + ("uploadId" to "AbCdEfGhIjKlMnOpQr_/09"),
            stored - "status",
            stored + ("status" to "hidden"),
            stored + ("status" to "READY"),
            stored - "expiresAt",
            stored + ("expiresAt" to "2027-01-01"),
            stored + ("createdAt" to "yesterday"),
        )) {
      assertNull(broken.toString(), photoFromFirestore("e1", "u1_0", broken))
    }
  }

  @Test
  fun aNewPhoto_hasExactlyTheFieldsTheRulesAccept() {
    val written = newPhotoFirestoreMap("u1", uploadId, expires)

    assertEquals(setOf("uploaderId", "uploadId", "createdAt", "status", "expiresAt"), written.keys)
    assertEquals("u1", written["uploaderId"])
    assertEquals(uploadId, written["uploadId"])
    assertSame(FieldValue.serverTimestamp()::class, written["createdAt"]!!::class)
    assertEquals("uploading", written["status"])
    assertEquals(Timestamp(expires.epochSecond, expires.nano), written["expiresAt"])
  }

  @Test
  fun aPhotosFiles_followItsUploadId() {
    assertEquals("albums/e1/u1_0/$uploadId/thumb.jpg", thumbnailPath("e1", "u1_0", uploadId))
    assertEquals("albums/e1/u1_0/$uploadId/full.jpg", fullPhotoPath("e1", "u1_0", uploadId))
  }

  /** The exception Storage throws after an HTTP [code] answer, or a failure [cause] (code 0). */
  private fun storageError(code: Int, cause: Throwable? = null) =
      StorageException.fromExceptionAndHttpCode(cause, code)!!

  @Test
  fun storageFailures_areClassified() {
    assertEquals(StorageFailure.NOT_ALLOWED, storageFailureOf(storageError(403)))
    assertEquals(StorageFailure.NOT_ALLOWED, storageFailureOf(storageError(401)))
    assertEquals(StorageFailure.NOT_FOUND, storageFailureOf(storageError(404)))
    // -2 is what Storage reports once its retries have run out.
    assertEquals(StorageFailure.NETWORK, storageFailureOf(storageError(-2)))
    assertEquals(StorageFailure.NETWORK, storageFailureOf(storageError(0, IOException("offline"))))
    assertEquals(
        StorageFailure.UNEXPECTED,
        storageFailureOf(storageError(0, IllegalStateException())),
    )
    assertEquals(StorageFailure.UNEXPECTED, storageFailureOf(storageError(400)))
    assertEquals(StorageFailure.UNEXPECTED, storageFailureOf(storageError(500)))
  }
}
