// Contributors: Claude (Opus 5.5, Anthropic) (the tests of the Add photos bar's state and the
// upload
// tiles, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import com.polysocial.model.checkin.CheckInWindow
import com.polysocial.model.photo.LocalUpload
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * An event from Fri 4 Dec 2026 19:00 to 21:00 UTC: adding opens at 18:30, closes Fri 11 Dec 21:00.
 */
class AlbumAddingTest {
  private val start = Instant.parse("2026-12-04T19:00:00Z")
  private val window =
      CheckInWindow(start.minusSeconds(3_600), Instant.parse("2026-12-04T21:00:00Z"))
  private val utc: ZoneId = ZoneOffset.UTC
  private val during = Instant.parse("2026-12-04T20:00:00Z")
  private val lastDay = LocalDate.of(2026, 12, 11)

  private fun photo(slot: Int, uploader: String = "u1", status: PhotoStatus = PhotoStatus.READY) =
      Photo("e1", "${uploader}_$slot", uploader, "up$slot", status, during, Instant.MAX)

  private fun local(
      id: Long,
      pending: Photo? = null,
      failed: Boolean = false,
      progress: Float = 0f,
  ) = LocalUpload(id, "e1", "u1", pending, progress, failed)

  private fun adding(
      now: Instant = during,
      canAdd: Boolean = true,
      uid: String? = "u1",
      photos: List<Photo> = emptyList(),
      local: List<LocalUpload> = emptyList(),
  ) = addPhotosOf(canAdd, uid, start, window, photos, local, now, utc)

  @Test
  fun onlyThoseWhoCanAdd_seeTheBar_whichOpens30MinutesBeforeTheStart() {
    assertEquals(AddPhotos.Hidden, adding(canAdd = false))
    assertEquals(AddPhotos.Hidden, adding(uid = null))
    // Before it opens, those who can add see when it opens (Figma frame 25).
    assertEquals(
        AddPhotos.NotYet(LocalDateTime.of(2026, 12, 4, 18, 30)),
        adding(now = Instant.parse("2026-12-04T18:29:59Z")),
    )
    assertEquals(
        AddPhotos.Hidden,
        adding(now = Instant.parse("2026-12-04T18:29:59Z"), canAdd = false),
    )
    assertEquals(
        AddPhotos.Open(10, lastDay, 0),
        adding(now = Instant.parse("2026-12-04T18:30:00Z")),
    )
  }

  @Test
  fun addingCloses7DaysAfterTheCheckInWindow_andTheAlbumIsDeleted30DaysAfterIt() {
    assertEquals(
        AddPhotos.Open(10, lastDay, 0),
        adding(now = Instant.parse("2026-12-11T20:59:59Z")),
    )
    assertEquals(
        AddPhotos.Closed(lastDay, LocalDate.of(2027, 1, 3)),
        adding(now = Instant.parse("2026-12-11T21:00:00Z")),
    )
  }

  @Test
  fun theDaysAreTheUsersOwn() {
    // 21:00 UTC on 11 December is already 12 December in Tokyo.
    val tokyo =
        addPhotosOf(
            true,
            "u1",
            start,
            window,
            emptyList(),
            emptyList(),
            during,
            ZoneId.of("Asia/Tokyo"),
        )
    assertEquals(AddPhotos.Open(10, LocalDate.of(2026, 12, 12), 0), tokyo)
  }

  @Test
  fun theUsersPhotosInAnyStatus_andThoseStillWithoutADocument_takeSlots_butNotOthers() {
    val photos =
        listOf(photo(0), photo(1, status = PhotoStatus.UPLOADING), photo(2, uploader = "u2"))
    val sending = listOf(local(1, pending = photos[1]), local(2), local(3, failed = true))

    // 10 - 2 listed - 2 local without a document = 6; three are local, two of them still sending.
    assertEquals(AddPhotos.Open(6, lastDay, 2), adding(photos = photos, local = sending))
  }

  @Test
  fun photosLeft_neverGoBelowZero() {
    val full = (0 until 10).map { photo(it) }
    assertEquals(AddPhotos.Open(0, lastDay, 1), adding(photos = full, local = listOf(local(1))))
  }

  @Test
  fun uploadTiles_showLocalUploadsInOrder_thenPhotosLeftUploading_thatNoneFinishes() {
    val left = photo(4, status = PhotoStatus.UPLOADING)
    val finishing = photo(5, status = PhotoStatus.UPLOADING)
    val photos =
        listOf(photo(0), left, finishing, photo(6, uploader = "u2", status = PhotoStatus.UPLOADING))
    val local = listOf(local(7, pending = finishing, progress = 0.5f), local(8, failed = true))

    assertEquals(
        listOf(UploadTile.Sending(7, 0.5f), UploadTile.Failed(8), UploadTile.Lost(left)),
        uploadTilesOf("u1", photos, local),
    )
  }

  @Test
  fun noPhotoIsShownAsLeft_whileAnUploadHasntWrittenItsDocument() {
    val written = photo(0, status = PhotoStatus.UPLOADING)

    assertEquals(
        listOf(UploadTile.Sending(1, 0f)),
        uploadTilesOf("u1", listOf(written), listOf(local(1))),
    )
    // Once it failed before its document, a photo left uploading shows again.
    assertEquals(
        listOf(UploadTile.Failed(1), UploadTile.Lost(written)),
        uploadTilesOf("u1", listOf(written), listOf(local(1, failed = true))),
    )
  }

  @Test
  fun signedOut_onlyLocalUploadsShow() {
    val written = photo(0, status = PhotoStatus.UPLOADING)
    assertEquals(emptyList<UploadTile>(), uploadTilesOf(null, listOf(written), emptyList()))
  }
}
