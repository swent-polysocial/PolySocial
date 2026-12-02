// Contributors: Claude (Opus 5.5, Anthropic) (the album photo model's tests, written test-first,
// #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoTest {
  private val now = Instant.parse("2026-12-02T18:00:00Z")

  private fun photo(
      id: String,
      uploaderId: String = id.substringBeforeLast('_'),
      status: PhotoStatus = PhotoStatus.READY,
      createdAt: Instant? = now - Duration.ofHours(1),
      expiresAt: Instant = now + Duration.ofDays(30),
  ) = Photo("e1", id, uploaderId, "AbCdEfGhIjKlMnOpQr_-09", status, createdAt, expiresAt)

  // -- slots --

  @Test
  fun aStudentHasTenSlots_fromZeroToNine() {
    assertEquals(10, MAX_PHOTOS_PER_STUDENT)
    assertEquals("u1_0", photoId("u1", 0))
    assertEquals("u1_9", photoId("u1", 9))
  }

  @Test
  fun slotOf_readsTheSlotOfTheStudentsOwnPhotoOnly() {
    assertEquals(0, slotOf("u1_0", "u1"))
    assertEquals(9, slotOf("u1_9", "u1"))
    for (id in listOf("u2_0", "u1_10", "u1_a", "u1_", "u1", "u1-0", "xu1_0", "u1_0x", "u1_-1")) {
      assertNull(id, slotOf(id, "u1"))
    }
    // A UID that ends like another's slot: "u1_1" is u1's slot 1, never a UID "u1" + "_1".
    assertNull(slotOf("u1_1_0", "u1"))
    assertEquals(0, slotOf("u1_1_0", "u1_1"))
  }

  @Test
  fun freeSlot_isTheFirstSlotNoneOfTheStudentsPhotosUses() {
    assertEquals(0, freeSlot("u1", emptyList()))
    assertEquals(1, freeSlot("u1", listOf(photo("u1_0"), photo("u2_1"))))
    // A pending upload holds its slot too.
    assertEquals(
        2,
        freeSlot("u1", listOf(photo("u1_0"), photo("u1_1", status = PhotoStatus.UPLOADING))),
    )
    // A deleted photo frees its slot.
    assertEquals(3, freeSlot("u1", (0..9).filter { it != 3 }.map { photo("u1_$it") }))
  }

  @Test
  fun freeSlot_isNull_andNoSlotsAreLeft_whenAllTenAreUsed() {
    val all = (0..9).map { photo("u1_$it") }

    assertNull(freeSlot("u1", all))
    assertEquals(0, slotsLeft("u1", all))
    assertEquals(10, slotsLeft("u2", all))
    assertEquals(7, slotsLeft("u1", all.take(3)))
  }

  @Test
  fun aPhotoWhoseUploaderIsSomeoneElse_holdsNoSlot() {
    // A document in u1's slot that names another uploader can't exist (the rules refuse it), but a
    // malformed one never takes a slot either.
    assertEquals(0, freeSlot("u1", listOf(photo("u1_0", uploaderId = "u2"))))
    assertEquals(10, slotsLeft("u1", listOf(photo("u1_0", uploaderId = "u2"))))
  }

  // -- the album as shown --

  @Test
  fun albumOf_mergesReadyAndOwnPhotos_once() {
    val readyOwn = photo("u1_0")
    val pendingOwn = photo("u1_1", status = PhotoStatus.UPLOADING)
    val othersReady = photo("u2_0")

    val album =
        albumOf(ready = listOf(readyOwn, othersReady), own = listOf(readyOwn, pendingOwn), now)

    assertEquals(setOf("u1_0", "u1_1", "u2_0"), album.map { it.id }.toSet())
    assertEquals(3, album.size)
  }

  @Test
  fun albumOf_takesTheOwnQuerysCopy_whenBothHaveThePhoto() {
    // Marked ready on this phone: the own query has it first, the ready query a moment later.
    val pending = photo("u1_0", status = PhotoStatus.UPLOADING)
    val ready = pending.copy(status = PhotoStatus.READY)

    assertEquals(listOf(ready), albumOf(ready = listOf(pending), own = listOf(ready), now))
  }

  @Test
  fun albumOf_hidesExpiredPhotos_whichTtlCanTakeADayToDelete() {
    val expired = photo("u2_0", expiresAt = now)
    val justBefore = photo("u2_1", expiresAt = now + Duration.ofMillis(1))

    assertEquals(listOf(justBefore), albumOf(listOf(expired, justBefore), emptyList(), now))
    assertTrue(
        albumOf(emptyList(), listOf(photo("u1_0", expiresAt = now - Duration.ofDays(1))), now)
            .isEmpty()
    )
  }

  @Test
  fun albumOf_showsTheNewestFirst_andAPhotoStillWaitingForTheServersTimeOnTop() {
    val old = photo("u2_0", createdAt = now - Duration.ofDays(2))
    val recent = photo("u3_0", createdAt = now - Duration.ofMinutes(5))
    val sameTimeA = photo("a_0", createdAt = now - Duration.ofHours(1))
    val sameTimeB = photo("b_0", createdAt = now - Duration.ofHours(1))
    val justAdded = photo("u1_0", status = PhotoStatus.UPLOADING, createdAt = null)

    val album = albumOf(listOf(old, sameTimeB, recent, sameTimeA), listOf(justAdded), now)

    assertEquals(listOf("u1_0", "u3_0", "a_0", "b_0", "u2_0"), album.map { it.id })
  }

  // -- the prepared files --

  @Test
  fun aPreparedPhoto_fitsTheStorageRulesLimits_upToExactlyTheMaximum() {
    assertEquals(1024 * 1024, FULL_PHOTO_MAX_BYTES)
    assertEquals(100 * 1024, THUMBNAIL_MAX_BYTES)
    assertTrue(
        PreparedPhoto(ByteArray(FULL_PHOTO_MAX_BYTES), ByteArray(THUMBNAIL_MAX_BYTES)).fitsLimits
    )
    assertTrue(PreparedPhoto(ByteArray(1), ByteArray(1)).fitsLimits)
  }

  @Test
  fun aPreparedPhoto_thatIsEmptyOrTooLarge_doesntFit() {
    assertFalse(PreparedPhoto(ByteArray(FULL_PHOTO_MAX_BYTES + 1), ByteArray(1)).fitsLimits)
    assertFalse(PreparedPhoto(ByteArray(1), ByteArray(THUMBNAIL_MAX_BYTES + 1)).fitsLimits)
    assertFalse(PreparedPhoto(ByteArray(0), ByteArray(1)).fitsLimits)
    assertFalse(PreparedPhoto(ByteArray(1), ByteArray(0)).fitsLimits)
  }

  @Test
  fun aPhotosSides_followDecision421() {
    assertEquals(1600, FULL_PHOTO_MAX_SIDE)
    assertEquals(400, THUMBNAIL_MAX_SIDE)
  }
}
